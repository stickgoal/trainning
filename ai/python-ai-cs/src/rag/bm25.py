"""BM25 全文召回组件（RediSearch 全文索引）。

**为什么要第二个索引**：向量索引的 schema 固定且**未指定中文分词**——
RediSearch 的分词发生在建索引期，事后无法补。所以 BM25 路必须另建一个索引，
两者指向**同一批 JSON key**（同一份分块数据，不做二次存储），互不干扰。

**中文分词**：``FT.CREATE ... LANGUAGE chinese`` 启用 RediSearch 内置的
Friso 中文分词器。若不指定，中文会被按空格/标点切分，导致「退费」这类词根本匹配不上。

**评分器**：BM25 是信息检索领域验证过的经典词频-逆文档频率打分，
对「学费」「退费」这类关键词精确命中特别有效，正好补足向量召回的短板。

**降级**：索引创建或检索失败时返回空结果，不影响向量路召回。

---

## 两个必须记住的坑

### 坑 1：查询期分词是 AND 语义 → 必须用 OR 查询 + 宽松兜底

查询串同样会走 Friso 分词，但分词后的多个词之间默认是 **AND 语义**——
「重庆校区有哪几个方向」会被拆成 ``[重庆, 校区, 有, 哪, 几个, 方向]``
并要求**全部命中**，而「有」「哪」「几个」这类虚词文档里根本没有 → 实测 total=0。

``|`` 是 OR 语义，正是多词问题想要的宽松匹配；显式写成 OR 后同一查询 total 从 0 变为 38。

进一步地，中文口语化提问几乎总带虚词（「有哪几个」「多少钱」「怎么」），
AND 语义下整条查询直接归零。因此这里做两级兜底：

1. **主查询**：整段 + 标点切分，词间用 ``|``（OR）连接；
2. **兜底查询**（仅当主查询召回 0 条时触发）：连续中文额外展开成**相邻二字组**
   （「退费政策」→「退费 | 费政 | 政策」），任一命中即可，召回高。

兜底只在主查询**召回 0 条**时才触发，对已有生效场景零影响。

### 坑 2：RETURN 字段必须显式声明 JSONPath

``ON JSON`` 索引下 RediSearch 默认把整个 JSON 文档挂在 ``"$"`` 根节点返回，
而按顶层属性名取值 → 恒为 null → **BM25 路静默召回 0 条**
（日志与「索引没建」完全一样，极难定位）。

必须显式 ``RETURN`` ``$.text`` 等路径（⚠️ 不带 AS，带 AS 会报
``RETURN path AS name - must be accompanied with NAME``），
并保留 ``"$"`` 根 JSON 兜底解析。

---

## 查询串构造

查询串**不要自己分词**（索引期已切分）；空格是 AND、``|`` 是 OR。
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass

import redis

from src.core.config import RedisSettings, Bm25Settings
from src.core.logging import get_logger

logger = get_logger("rag.bm25")

# 切分用的分隔符：空白 + 中英文标点
_TOKEN_SPLIT_RE = re.compile(r"[\s,，。？！、；：\"'“”‘’()（）【】\[\]{}/\\]+")

# RediSearch 查询语法特殊字符（需转义，否则被当作操作符）
_ESCAPE_RE = re.compile(r"([+\-~*?@$:\"'()])")

# 返回字段：JSONPath（不带 AS）
_RETURN_PATHS = ["$.text", "$.docKey", "$.title", "$.category", "$.version"]


@dataclass(frozen=True)
class Bm25Hit:
    """一条 BM25 召回命中。"""

    text: str
    metadata: dict[str, str]


class Bm25Retriever:
    """BM25 全文召回组件。"""

    def __init__(self, redis_config: RedisSettings, bm25_config: Bm25Settings) -> None:
        self.redis_config = redis_config
        self.config = bm25_config
        self.client = redis.Redis(
            host=redis_config.host,
            port=redis_config.port,
            username=redis_config.user or None,
            password=redis_config.password or None,
            decode_responses=False,
        )

    # ---------- 索引管理 ----------

    def ensure_index(self) -> None:
        """确保全文索引存在（幂等）。

        RediSearch 的分词发生在建索引期，中文分词一旦建错无法补救
        （只能删索引重建），故必须在应用启动时就把索引建好。
        """
        if not self.config.enabled:
            logger.info("BM25 全文召回已关闭，跳过索引创建")
            return
        try:
            if self.index_exists():
                logger.info("全文索引已存在: %s", self.config.index_name)
                return
            self._create_index()
            logger.info(
                "已创建全文索引: %s（language=%s, scorer=%s）",
                self.config.index_name,
                self.config.language,
                self.config.scorer,
            )
        except Exception as exc:
            # 索引创建失败不应阻断启动：BM25 路降级为不参与召回
            logger.warning("全文索引创建失败，BM25 路将降级为不召回: %s", exc)

    def _create_index(self) -> None:
        """创建全文索引。

        schema 与向量索引保持同一套 JSONPath 字段名（``$.text`` / ``$.docKey`` 等），
        因为两者指向同一批 JSON 文档。
        """
        parts = [
            "FT.CREATE",
            self.config.index_name,
            "ON",
            "JSON",
            "PREFIX", "1",
            self.redis_config.prefix,
            "LANGUAGE", self.config.language,
            "SCHEMA",
            "$.text", "AS", "text", "TEXT",
            "$.title", "AS", "title", "TEXT", "WEIGHT", str(self.config.title_weight),
            "$.docKey", "AS", "docKey", "TAG",
            "$.category", "AS", "category", "TAG",
            "$.version", "AS", "version", "TAG",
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
        """删除全文索引（重建知识库时按需调用）。"""
        try:
            self.client.execute_command("FT.DROPINDEX", self.config.index_name)
            logger.info("已删除全文索引: %s", self.config.index_name)
        except Exception as exc:
            logger.debug("全文索引不存在或删除失败（可忽略）: %s", exc)

    # ---------- 检索 ----------

    def retrieve(self, query: str, top_k: int) -> list[Bm25Hit]:
        """BM25 召回（按 BM25 分数降序）。"""
        if not self.config.enabled or not query or not query.strip():
            return []
        try:
            main_query = self.build_redis_query(query)
            hits = self._search(top_k, main_query)
            if hits:
                logger.debug("BM25 召回 %d 条: query=%s", len(hits), query)
                return hits

            # 主查询召回 0 条：多半是中文虚词导致的 AND 语义归零。
            # 用「整段 + 相邻二字组」的宽松查询重试一次，捞回被虚词拖垮的召回。
            fallback_query = self.build_fallback_redis_query(query)
            if fallback_query != main_query:
                hits = self._search(top_k, fallback_query)
                if hits:
                    logger.debug(
                        "BM25 主查询无结果，兜底查询召回 %d 条: query=%s", len(hits), query
                    )
                    return hits

            logger.debug("BM25 召回 0 条: query=%s", query)
            return []
        except Exception as exc:
            logger.warning("BM25 检索失败，本路降级为不召回: %s", exc)
            return []

    def _search(self, top_k: int, redis_query: str) -> list[Bm25Hit]:
        """执行一次检索并还原为分块列表。"""
        # ⚠️ 必须显式声明 RETURN 字段：JSON 类型索引下 RediSearch 默认返回
        # 整个 JSON 文档（藏在 "$" 根节点下），按顶层属性名取值恒为 null。
        raw = self.client.execute_command(
            "FT.SEARCH",
            self.config.index_name,
            redis_query,
            "LIMIT", "0", str(top_k),
            "DIALECT", "2",
            "SCORER", self.config.scorer,
            "RETURN", str(len(_RETURN_PATHS)), *_RETURN_PATHS,
        )
        hits: list[Bm25Hit] = []
        for doc in self._iter_results(raw):
            # ⚠️ 字段可能来自两种形态：显式 RETURN 的 JSONPath，或 ``$`` 根 JSON。
            # 两种都要支持，否则会「静默召回 0 条」。
            root = self._parse_root_json(doc)
            text = doc.get("$.text")
            if text is None:
                text = root.get("text")
            if not text:
                continue
            hits.append(Bm25Hit(text=text, metadata=self._extract_metadata(doc, root)))
        return hits

    # ---------- 查询串构造 ----------

    def build_redis_query(self, query: str) -> str:
        """构造 RediSearch 查询串（主查询）。

        **实测得出的三条规则**（Redis Stack 7.4 + LANGUAGE chinese 索引）：

        1. 查询串同样会走 Friso 分词，但分词后的多个词之间默认是
           **AND 语义**——「重庆校区有哪几个方向」会被拆成
           ``[重庆, 校区, 有, 哪, 几个, 方向]`` 并要求**全部命中**，
           而「有」「哪」「几个」这类虚词文档里根本没有 → 实测 total=0。
        2. **``|`` 是 OR 语义**，正是多词问题想要的宽松匹配；
           显式写成 OR 后同一查询 total 从 0 变为 38。
        3. 查询语法特殊字符需转义，否则会被当作操作符。

        因此这里把问题按空白/标点切分成多个词，用 ``|`` 连接成 OR 查询。

        ⚠️ **中文连续串必须展开**：中文口语化提问几乎不含空格，
        「重庆校区有哪几个方向」按空白切分只有**一个** token，
        此时 ``|`` 形同虚设，整串仍走 AND 语义 → 召回 0 条。
        故对每个 CJK 片段额外产出**相邻二字组**并用 OR 连接，
        使任一二字组命中即可召回（这正是虚词型问题的唯一出路）。

        注意词**内部**的 AND 语义无法直接干预——
        这一层缺陷由 :meth:`build_fallback_redis_query` 的宽松重试进一步兜住。
        """
        terms: list[str] = []
        for token in self._tokenize(query):
            # 整段形态（交给分词器，各词 AND 命中，精度高）
            terms.append(token)
            # 相邻二字组形态（任一命中即可，召回高）
            terms.extend(self._bigrams(token))
        if not terms:
            return "*"
        return " | ".join(self._escape(t) for t in dict.fromkeys(terms))

    def build_fallback_redis_query(self, query: str) -> str:
        """构造**兜底**查询串：把连续中文额外展开成相邻二字组。

        **要解决什么**：主查询里词与词之间是 OR，但**词内部**的分词结果是 AND。
        中文口语化提问几乎总带虚词（「有哪几个」「多少钱」「怎么」），
        这些词文档里不存在，AND 语义下整条查询直接归零——
        实测「学费多少钱」「7天内能退钱吗」召回 0 条，
        而同一索引用「学费」查有 17 条、「退费」查有 9 条。

        **展开策略**：连续中文片段同时给出两种形态

        1. **整段**：「退费政策」作为一个词交给分词器，
           命中条件是各词同时出现——精度高；
        2. **相邻二字组**：「退费 | 费政 | 政策」——任一命中即可，召回高。

        二者取并集：文档同时命中整段时两个形态都计分，排序依然靠前。

        **为什么做成兜底而不是主查询**：主查询对「政策术语型」检索式
        （如「退费政策」）本来就命中良好，二字组展开只会引入噪声并拖慢查询；
        而虚词型问题主查询恒为 0 条，此时宽松重试是唯一出路。
        兜底只在主查询**召回 0 条**时才触发，对已有生效场景零影响。

        纯英文/数字片段不做切分：它们的分词结果稳定，整词交给分词器即可。
        """
        terms: list[str] = []
        for token in self._tokenize(query):
            for term in self._expand_segment(token):
                terms.append(self._escape(term))
        if not terms:
            return "*"
        return " | ".join(terms)

    def _tokenize(self, query: str) -> list[str]:
        """剥离标点与空白后按分隔符切分。"""
        tokens: list[str] = []
        for raw in _TOKEN_SPLIT_RE.split(query):
            trimmed = raw.strip()
            if trimmed:
                tokens.append(trimmed)
        return tokens

    def _expand_segment(self, segment: str) -> list[str]:
        """把一个片段展开成若干检索词（整段 + 相邻二字组）。"""
        terms: list[str] = []
        i = 0
        while i < len(segment):
            start = i
            cjk = self._is_cjk(segment[i])
            while i < len(segment) and self._is_cjk(segment[i]) == cjk:
                i += 1
            run = segment[start:i]
            if not cjk:
                terms.append(run)
                continue
            if len(run) == 1:
                terms.append(run)
                continue
            # 整段形态：交给 Friso 分词，各词 AND 命中，精度高
            terms.append(run)
            # 相邻二字组：任一命中即可，召回高
            for gram in self._bigrams(run):
                if gram not in terms:
                    terms.append(gram)
        return terms

    def _bigrams(self, segment: str) -> list[str]:
        """把 CJK 片段切成相邻二字组（非 CJK 片段原样返回）。

        例：「退费政策」→「退费 | 费政 | 政策」。
        """
        grams: list[str] = []
        i = 0
        while i < len(segment):
            start = i
            cjk = self._is_cjk(segment[i])
            while i < len(segment) and self._is_cjk(segment[i]) == cjk:
                i += 1
            run = segment[start:i]
            if not cjk or len(run) == 1:
                # 非 CJK 片段不做切分：其分词结果稳定，整词交给分词器即可
                grams.append(run)
                continue
            for j in range(len(run) - 1):
                grams.append(run[j : j + 2])
        return grams

    @staticmethod
    def _is_cjk(ch: str) -> bool:
        """是否为中日韩表意文字（需要做二字组切分的中文）。"""
        return "一" <= ch <= "鿿"

    @staticmethod
    def _escape(term: str) -> str:
        """转义 RediSearch 查询语法特殊字符。"""
        return _ESCAPE_RE.sub(r"\\\1", term)

    # ---------- 内部方法 ----------

    @staticmethod
    def _iter_results(raw) -> list[dict]:
        """解析 FT.SEARCH 返回结果（字段以 JSONPath 为键）。"""
        if isinstance(raw, dict):
            results = raw.get(b"results", raw.get("results", []))
        elif isinstance(raw, list) and raw:
            results = []
            for item in raw[1:]:
                if isinstance(item, list) and len(item) == 2 and isinstance(item[1], dict):
                    results.append(item[1])
        else:
            results = []

        docs: list[dict] = []
        for entry in results:
            if not isinstance(entry, dict):
                continue
            extra = entry.get(b"extra_attributes", entry.get("extra_attributes", {}))
            docs.append({Bm25Retriever._decode(k): Bm25Retriever._decode(v) for k, v in dict(extra).items()})
        return docs

    @staticmethod
    def _decode(value):
        """bytes → str（递归）。"""
        if isinstance(value, bytes):
            return value.decode("utf-8", errors="ignore")
        if isinstance(value, dict):
            return {Bm25Retriever._decode(k): Bm25Retriever._decode(v) for k, v in value.items()}
        if isinstance(value, list):
            return [Bm25Retriever._decode(v) for v in value]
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
        """提取来源元数据（兼容显式 RETURN 与 ``$`` 根 JSON 两种形态）。"""
        if root is None:
            root = self._parse_root_json(doc)
        metadata: dict[str, str] = {}
        for key in ("docKey", "title", "category", "version"):
            value = doc.get(f"$.{key}")
            if value is None:
                value = root.get(key)
            if value is not None:
                metadata[key] = str(value)
        return metadata


__all__ = ["Bm25Hit", "Bm25Retriever"]
