"""知识入库服务。

完整流程：加载政策文档 → 切分 → 批量嵌入 → 写入 Redis Stack 向量库 → 登记知识文档表。

重载（reload）会先清空当前业务前缀下的向量，再全量重建：
政策文档数量有限，全量重建比增量 diff 更简单可靠，也避免脏数据残留。

**索引默认保留**：向量索引与全文索引都由本服务在首次使用时创建，
若重建时删除索引而不重建，后续写入将没有索引可用（检索报 No such index）。
只有当 metadata schema 变化时，才需要通过配置 ``drop_index_on_reload=true`` 触发重建。
"""

from __future__ import annotations

import re
import time
from dataclasses import dataclass, field, replace

from sqlalchemy import select
from sqlalchemy.orm import Session

from src.core.config import settings
from src.core.logging import get_logger
from src.db.engine import KnowledgeDocument
from src.rag.chunking import Chunk, PolicyChunkingService
from src.rag.document_formats import doc_key_of, sha256, title_of
from src.rag.embedding import EmbeddingClient
from src.rag.front_matter import parse as parse_front_matter
from src.rag.storage import DocumentStorage, PolicyDocument
from src.rag.vector_store import RedisVectorStore

logger = get_logger("rag.ingest")


@dataclass
class DocumentIngestItem:
    """单份文档的入库明细。"""

    doc_key: str | None = None
    title: str | None = None
    category: str | None = None
    chunk_count: int = 0
    success: bool = False
    message: str = ""


@dataclass
class IngestResult:
    """知识入库结果。"""

    document_count: int = 0
    chunk_count: int = 0
    skipped_count: int = 0
    duration_ms: int = 0
    items: list[DocumentIngestItem] = field(default_factory=list)


class PolicyDocumentLoader:
    """政策文档加载器（仅 Markdown）。

    职责：把 :class:`DocumentStorage` 中存储的政策文档读成 :class:`PolicyDocument`——
    剥离 front-matter 并计算内容 SHA-256，供入库阶段做变更检测。

    **为什么保留原始 Markdown 而不在此转纯文本**：Markdown 的标题标记
    （``##`` / ``###``）是分块的**边界依据**，也是给每个分块补「标题面包屑」的原料。
    若在加载阶段就转成纯文本，标题标记会丢失，
    「按标题分块」就退化回按字符数硬切——那正是枚举型问题答不全的根因。
    """

    def __init__(self, storage: DocumentStorage) -> None:
        self.storage = storage

    def load_all(self) -> list[PolicyDocument]:
        """加载存储中全部政策文档（跳过解析失败的文档）。"""
        return [r.document for r in self.load_all_with_results() if r.document is not None]

    def load_all_with_results(self) -> list[tuple[str, PolicyDocument | None, str | None]]:
        """加载政策文档并保留每份文档的诊断信息。

        单份文档解析失败不会中断整体入库，而是给出可执行的诊断信息。
        """
        stored = self.storage.list()
        logger.info("文档存储中发现 %d 份政策文档待加载", len(stored))
        results: list[tuple[str, PolicyDocument | None, str | None]] = []
        for item in stored:
            results.append(self._load_one(item.file_name))
        ok = sum(1 for _, doc, _ in results if doc is not None)
        logger.info("政策文档加载完成: 成功 %d 份 / 失败 %d 份", ok, len(results) - ok)
        return results

    def _load_one(self, file_name: str) -> tuple[str, PolicyDocument | None, str | None]:
        """加载单份文档，解析失败时返回诊断信息（不阻断整体入库）。"""
        try:
            data = self.storage.read(file_name)
            raw = data.decode("utf-8", errors="replace")
            front_matter = parse_front_matter(raw)
            document = PolicyDocument(
                doc_key=doc_key_of(front_matter, file_name),
                title=title_of(front_matter, file_name),
                category=front_matter.get("category"),
                version=front_matter.get("version"),
                effective_date=front_matter.get("effectiveDate"),
                file_name=file_name,
                # 语义为存储标识：本地文件系统是相对存储根的文件名
                source_path=file_name,
                # 保留原始 Markdown（仅剥离 front-matter）
                content=front_matter.body,
                file_hash=sha256(data),
            )
            return (file_name, document, None)
        except Exception as exc:
            logger.error("政策文档加载失败，已跳过: %s", file_name, exc_info=True)
            return (file_name, None, f"{type(exc).__name__}: {exc}")


class KnowledgeIngestService:
    """知识入库服务。"""

    def __init__(
        self,
        loader: PolicyDocumentLoader,
        chunking_service: PolicyChunkingService,
        embedding_client: EmbeddingClient,
        vector_store: RedisVectorStore,
        session: Session,
    ) -> None:
        self.loader = loader
        self.chunking_service = chunking_service
        self.embedding_client = embedding_client
        self.vector_store = vector_store
        self.session = session

    def reload(self) -> IngestResult:
        """全量重建知识库：清空 → 加载 → 切分 → 嵌入 → 入库 → 登记。"""
        start = time.time()
        result = IngestResult()

        self._clear_vector_store()

        for file_name, document, error in self.loader.load_all_with_results():
            item = DocumentIngestItem(title=file_name)
            if document is None:
                # 加载阶段失败：记录诊断信息，不计入已入库文档
                item.doc_key = file_name
                item.success = False
                item.message = error or "加载失败"
                result.skipped_count += 1
                result.items.append(item)
                continue

            item.doc_key = document.doc_key
            item.title = document.title
            item.category = document.category
            try:
                chunks = self.chunking_service.split(document)
                ids = [
                    self.chunking_service.chunk_id(document, i) for i in range(len(chunks))
                ]
                vectors = self.embedding_client.embed_all([c.text for c in chunks])
                self.vector_store.add_all(
                    ids,
                    vectors,
                    [c.text for c in chunks],
                    [c.metadata for c in chunks],
                )

                # ⚠️ PolicyDocument 是 frozen dataclass，不能直接赋值，
                # 用 dataclasses.replace 生成带分块数的新实例
                document = replace(document, chunk_count=len(chunks))
                self._register_document(document)

                item.chunk_count = len(chunks)
                item.success = True
                item.message = "已入库"
                result.chunk_count += len(chunks)
                result.document_count += 1
            except Exception as exc:
                logger.error("文档入库失败: %s", document.doc_key, exc_info=True)
                item.success = False
                item.message = str(exc)
                result.skipped_count += 1
            result.items.append(item)

        result.duration_ms = int((time.time() - start) * 1000)
        logger.info(
            "知识库重建完成: %d 份文档 / %d 个向量 / 跳过 %d 份 / 耗时 %d ms",
            result.document_count,
            result.chunk_count,
            result.skipped_count,
            result.duration_ms,
        )
        return result

    def remove_document_vectors(self, doc_key: str) -> int:
        """删除指定文档的全部向量（文档被删除时立即生效，无需等待下次全量重建）。

        分块 ID 为 ``docKey#序号``，Redis key 为 ``prefix + 分块 ID``，
        故按 ``prefix + docKey#*`` 模式扫描删除。
        用扫描而非按 chunk_count 逐条删：文档内容更新后分块数会变，
        按模式扫描可清掉旧版本残留的「多余分块」。
        """
        pattern = settings.redis.prefix + _escape_glob(doc_key) + "#*"
        deleted = self.vector_store.delete_by_prefix_pattern(pattern)
        logger.info("已删除文档 %s 的向量 key %d 个", doc_key, deleted)
        return deleted

    # ---------- 内部方法 ----------

    def _clear_vector_store(self) -> None:
        """清空业务前缀下的向量。"""
        self.vector_store.clear()
        if settings.redis.drop_index_on_reload:
            self.vector_store.drop_index()

    def _register_document(self, document: PolicyDocument) -> None:
        """登记 / 更新知识文档记录。"""
        stmt = select(KnowledgeDocument).where(
            KnowledgeDocument.doc_key == document.doc_key
        ).limit(1)
        record = self.session.scalars(stmt).first()
        if record is None:
            record = KnowledgeDocument(doc_key=document.doc_key)
            self.session.add(record)

        record.title = document.title
        record.category = document.category
        record.version = document.version
        record.source_path = document.source_path or ""
        record.file_hash = document.file_hash or ""
        record.chunk_count = document.chunk_count
        record.ingested_at = func_now()
        record.status = "ACTIVE"
        self.session.commit()


def func_now():
    """当前时间（避免在模块顶层直接依赖 SQLAlchemy 函数）。"""
    from datetime import datetime

    return datetime.now()


def _escape_glob(value: str) -> str:
    """转义 Redis SCAN 匹配模式中的通配符。

    docKey 来自 front-matter / 文件名，可能含 ``[ * ? \\`` 等 glob 元字符
    （如上传名为 ``a[1].md`` 的文件），不转义会匹配到错误 key。
    """
    return re.sub(r"([*?\[\]])", r"\\\1", value)


__all__ = [
    "DocumentIngestItem",
    "IngestResult",
    "KnowledgeIngestService",
    "PolicyDocumentLoader",
]
