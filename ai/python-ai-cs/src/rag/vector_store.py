"""Redis Stack 向量存储（RediSearch 向量索引）。

Redis Stack = Redis + RediSearch + RedisJSON，提供向量索引（HNSW）与 KNN 检索。
相比本地内存向量库，Redis 方案可以：

- 多实例共享同一份知识库，无需各自重新嵌入计费
- 重启应用不丢向量
- 支持按 metadata 过滤检索

**数据格式与 Java 版完全兼容**（同为 RedisJSON 文档）：

    {
      "text": "分块正文",
      "vector": [0.1, ...],          # 1024 维
      "docKey": "...", "title": "...",
      "category": "...", "version": "...",
      "effectiveDate": "...", "fileName": "...",
      "chunkIndex": "0", "chunkTotal": "18"
    }

因此 Python 版与 Java 版可以**共享同一份知识库**（同一 Redis 实例、同一索引）。

**三个必须记住的坑**：

1. **KNN 查询语法必须带空格**：``*=>[ KNN 10 @vector $BLOB AS score ]``。
   方括号内**有空格**才被解析；写成 ``(*=>[KNN ...])`` 会报
   ``Syntax error at offset 2 near >[``（这是本项目实测踩过的坑）。
2. **RETURN 字段用 JSONPath 且不带 AS**：``RETURN 2 $.text $.docKey``。
   写成 ``RETURN 2 $.text AS text`` 会报
   ``RETURN path AS name - must be accompanied with NAME``。
   返回结果中字段以 JSONPath 为键（如 ``$.text``）。
3. **索引只创建一次**：重建知识库只清 key 不删索引；schema 变更需
   ``drop_index_on_reload=true``。
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass

import numpy as np
import redis

from src.core.config import RedisSettings
from src.core.logging import get_logger

logger = get_logger("rag.vectorstore")

# KNN 查询模板：filter 表达式 =>[ KNN k @vector $BLOB AS score ]
# ⚠️ 方括号内的空格不可省略，否则报 Syntax error near >[
_KNN_TEMPLATE = "%s=>[ KNN %d @vector $BLOB AS score ]"

# 返回字段（JSONPath → 顶层属性名的映射表，见模块说明的坑 2）
_TEXT_PATH = "$.text"


@dataclass(frozen=True)
class VectorHit:
    """一条向量召回命中。"""

    embedding_id: str
    """向量在 Redis 中的 key（去掉前缀）。"""

    text: str
    """分块正文。"""

    score: float
    """余弦相似度（1.0 = 完全相同）。"""

    metadata: dict[str, str]
    """来源元数据（docKey / title / category / version ...）。"""


class RedisVectorStore:
    """Redis Stack 向量库（RediSearch + RedisJSON）。"""

    def __init__(self, config: RedisSettings) -> None:
        self.config = config
        self.client = redis.Redis(
            host=config.host,
            port=config.port,
            username=config.user or None,
            password=config.password or None,
            decode_responses=False,
        )
        self._index_ready = False

    # ---------- 索引管理 ----------

    def ensure_index(self) -> None:
        """确保向量索引存在（幂等）。

        索引在首次写入时创建；已存在则跳过。
        """
        if self._index_ready:
            return
        try:
            if self.index_exists():
                logger.info("向量索引已存在: %s", self.config.index_name)
                self._index_ready = True
                return
            self._create_index()
            logger.info(
                "已创建向量索引: %s (dimension=%d, prefix=%s)",
                self.config.index_name,
                self.config.dimension,
                self.config.prefix,
            )
            self._index_ready = True
        except Exception as exc:  # 索引创建失败不应阻断启动
            logger.warning("向量索引创建失败，向量路将降级为不召回: %s", exc)

    def _create_index(self) -> None:
        """创建向量索引。

        schema 字段名必须是 **JSONPath**（``$.xxx``）——因为走的是 RedisJSON 存储，
        整体 metadata 被序列化为一个 JSON 文档。
        """
        parts = [
            "FT.CREATE",
            self.config.index_name,
            "ON",
            "JSON",
            "PREFIX",
            "1",
            self.config.prefix,
            "SCHEMA",
        ]
        for key in self.config.metadata_keys:
            parts += [f"$.{key}", "AS", key]
        parts += [
            "$.text",
            "AS",
            "text",
            "TEXT",
            "$.vector",
            "AS",
            "vector",
            "VECTOR",
            "HNSW",
            "6",
            "TYPE",
            "FLOAT32",
            "DIM",
            str(self.config.dimension),
            "DISTANCE_METRIC",
            "COSINE",
        ]
        self.client.execute_command(*parts)

    def index_exists(self) -> bool:
        """索引是否存在。"""
        try:
            self.client.execute_command("FT.INFO", self.config.index_name)
            return True
        except Exception:
            return False

    def drop_index(self) -> None:
        """删除索引（schema 变更时使用）。"""
        try:
            self.client.execute_command("FT.DROPINDEX", self.config.index_name)
            logger.info("已删除向量索引: %s", self.config.index_name)
        except Exception as exc:
            logger.debug("向量索引不存在或删除失败（可忽略）: %s", exc)
        self._index_ready = False

    # ---------- 写入 ----------

    def add_all(self, ids: list[str], vectors: list[list[float]], texts: list[str],
                metadatas: list[dict[str, str]]) -> None:
        """批量写入分块。

        ids：分块 ID（``docKey#序号``）
        vectors：向量列表
        texts：分块正文列表
        metadatas：每块��元数据
        """
        if not (len(ids) == len(vectors) == len(texts) == len(metadatas)):
            raise ValueError(
                f"写入参数长度不一致: ids={len(ids)}, vectors={len(vectors)}, "
                f"texts={len(texts)}, metadatas={len(metadatas)}"
            )
        self.ensure_index()
        for chunk_id, vector, text, metadata in zip(ids, vectors, texts, metadatas):
            doc = dict(metadata)
            doc["text"] = text
            doc["vector"] = list(vector)
            key = self.config.prefix + chunk_id
            self.client.execute_command(
                "JSON.SET", key, "$", json.dumps(doc, ensure_ascii=False)
            )

    def delete_by_prefix_pattern(self, pattern: str) -> int:
        """按 SCAN 模式删除 key（删除某文档的全部向量）。"""
        deleted = 0
        cursor = 0
        while True:
            cursor, keys = self.client.scan(cursor=cursor, match=pattern, count=500)
            if keys:
                deleted += self.client.delete(*keys)
            if cursor == 0:
                break
        return deleted

    def clear(self) -> int:
        """清空业务前缀下的全部 key（保留索引）。

        索引默认保留：若此处删除索引而不重建，后续写入将没有索引可用
        （检索报 No such index）。
        """
        deleted = 0
        cursor = 0
        pattern = self.config.prefix + "*"
        while True:
            cursor, keys = self.client.scan(cursor=cursor, match=pattern, count=500)
            if keys:
                deleted += self.client.delete(*keys)
            if cursor == 0:
                break
        logger.info("已清理向量库 key %d 个", deleted)
        return deleted

    def count(self) -> int:
        """统计业务前缀下的向量数量。"""
        total = 0
        cursor = 0
        pattern = self.config.prefix + "*"
        while True:
            cursor, keys = self.client.scan(cursor=cursor, match=pattern, count=500)
            total += len(keys)
            if cursor == 0:
                break
        return total

    # ---------- 检索 ----------

    def search(self, vector: list[float], top_k: int, min_score: float = 0.0) -> list[VectorHit]:
        """单个向量的 KNN 检索。

        返回按相似度降序的结果，score 低于 ``min_score`` 的被过滤。
        """
        if not vector or top_k <= 0:
            return []
        try:
            raw = self.client.execute_command(
                "FT.SEARCH",
                self.config.index_name,
                _KNN_TEMPLATE % ("*", top_k),
                "PARAMS", "2", "BLOB", self._to_blob(vector),
                "SORTBY", "score", "ASC",
                "LIMIT", "0", str(top_k),
                "DIALECT", "2",
            )
        except Exception as exc:
            logger.warning("向量 KNN 检索失败，本路降级为不召回: %s", exc)
            return []

        hits: list[VectorHit] = []
        for doc in self._iter_results(raw):
            # ⚠️ 字段可能来自两种形态：
            #   ① 显式 RETURN 时以 JSONPath 为键（``$.text``）
            #   ② 未 RETURN 时整个 JSON 文档挂在 ``$`` 根节点下
            # 两种都要支持，否则会「静默召回 0 条」。
            root = self._parse_root_json(doc)
            text = doc.get(_TEXT_PATH)
            if text is None:
                text = root.get("text")
            if not text:
                continue
            score = self._to_float(doc.get("score"))
            if score < min_score:
                continue
            embedding_id = doc.get("id")
            if isinstance(embedding_id, bytes):
                embedding_id = embedding_id.decode("utf-8", errors="ignore")
            if embedding_id and embedding_id.startswith(self.config.prefix):
                embedding_id = embedding_id[len(self.config.prefix) :]
            hits.append(
                VectorHit(
                    embedding_id=embedding_id or "",
                    text=text if isinstance(text, str) else str(text),
                    score=score,
                    metadata=self._extract_metadata(doc, root),
                )
            )
        # RediSearch 按 score 升序返回（距离），转为降序（相似度）
        hits.sort(key=lambda h: h.score, reverse=True)
        return hits

    # ---------- 内部方法 ----------

    @staticmethod
    def _to_blob(vector: list[float]) -> bytes:
        """向量 → float32 二进制（RediSearch KNN 的 BLOB 参数格式）。"""
        return np.asarray(vector, dtype=np.float32).tobytes()

    @staticmethod
    def _iter_results(raw) -> list[dict]:
        """解析 FT.SEARCH 返回结果。

        redis-py 在 RESP3 下返回 dict，字段名以 JSONPath 为键（如 ``$.text``）；
        未显式 RETURN 时整个 JSON 文档挂在 ``$`` 根节点下。
        """
        if isinstance(raw, dict):
            results = raw.get(b"results", raw.get("results", []))
        elif isinstance(raw, list) and raw:
            # RESP2：第一个元素是总数，其后是 [id, fields] 对
            results = []
            for item in raw[1:]:
                if isinstance(item, list) and len(item) == 2:
                    fields = item[1]
                    if isinstance(fields, dict):
                        results.append(fields)
        else:
            results = []

        docs: list[dict] = []
        for entry in results:
            if isinstance(entry, dict):
                extra = entry.get(b"extra_attributes", entry.get("extra_attributes", {}))
                doc = {
                    RedisVectorStore._decode(k): RedisVectorStore._decode(v)
                    for k, v in dict(extra).items()
                }
                doc["id"] = RedisVectorStore._decode(entry.get(b"id", entry.get("id", b"")))
                docs.append(doc)
        return docs

    @staticmethod
    def _decode(value):
        """bytes → str（递归处理 dict / list）。"""
        if isinstance(value, bytes):
            return value.decode("utf-8", errors="ignore")
        if isinstance(value, dict):
            return {RedisVectorStore._decode(k): RedisVectorStore._decode(v) for k, v in value.items()}
        if isinstance(value, list):
            return [RedisVectorStore._decode(v) for v in value]
        return value

    @staticmethod
    def _parse_root_json(doc: dict) -> dict:
        """解析 ``$`` 根节点下的 JSON 文档（未显式 RETURN 时的形态）。"""
        root = doc.get("$")
        if isinstance(root, str) and root.strip():
            try:
                parsed = json.loads(root)
            except (ValueError, TypeError):
                return {}
            if isinstance(parsed, dict):
                return parsed
        return {}

    def _extract_metadata(self, doc: dict, root: dict | None = None) -> dict[str, str]:
        """从检索结果中提取来源元数据。

        两种形态都要兼容：
        - 显式 RETURN 时字段以 ``$.docKey`` 为键；
        - 未 RETURN 时整个文档 JSON 挂在 ``$`` 根节点下。
        """
        if root is None:
            root = self._parse_root_json(doc)
        metadata: dict[str, str] = {}
        for key in self.config.metadata_keys:
            value = doc.get(f"$.{key}")
            if value is None:
                value = root.get(key)
            if value is None:
                continue
            if isinstance(value, bytes):
                value = value.decode("utf-8", errors="ignore")
            metadata[key] = str(value)
        return metadata

    @staticmethod
    def _to_float(value) -> float:
        """安全转 float。"""
        if value is None:
            return 0.0
        if isinstance(value, bytes):
            value = value.decode("utf-8", errors="ignore")
        try:
            return float(value)
        except (TypeError, ValueError):
            return 0.0


def cosine_similarity(a: list[float], b: list[float]) -> float:
    """余弦相似度（供本地测试与降级路径使用）。"""
    num = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    if na == 0 or nb == 0:
        return 0.0
    return num / (na * nb)


__all__ = ["RedisVectorStore", "VectorHit", "cosine_similarity"]
