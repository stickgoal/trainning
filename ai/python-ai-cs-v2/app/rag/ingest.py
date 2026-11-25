"""入库编排：front-matter 解析 → 语义分块 → 批量嵌入 → 写入存储。

这是 RAG 管线的「写」端；检索端在 :mod:`app.rag.hybrid` (phase 3)。
"""
from __future__ import annotations

from app.config import settings
from app.rag.chunk import ChunkConfig, PolicyChunkingService, RawDocument
from app.rag.embed import EmbeddingClient
from app.rag.front_matter import parse as parse_front_matter
from app.rag.store import KnowledgeStore


def make_embedder() -> EmbeddingClient:
    return EmbeddingClient(
        api_key=settings.dashscope_api_key,
        base_url=settings.dashscope_base_url,
        model=settings.embedding_model,
        dimensions=settings.embed_dim,
    )


def make_store() -> KnowledgeStore:
    return KnowledgeStore(settings.kb_path, dim=settings.embed_dim)


def build_document(
    doc_key: str,
    content: str,
    *,
    title: str | None = None,
    category: str = "",
    version: str = "",
    effective_date: str = "",
    file_name: str | None = None,
) -> RawDocument:
    """把原始 Markdown 解析为带元信息的 :class:`RawDocument`。

    元信息优先取入参；缺省时回退到 front-matter 里的字段。
    """
    fm = parse_front_matter(content)
    attrs = fm.attributes
    return RawDocument(
        doc_key=doc_key,
        title=title or attrs.get("title") or doc_key,
        category=category or attrs.get("category") or "",
        version=version or attrs.get("version") or "",
        effective_date=effective_date or attrs.get("effectiveDate") or "",
        file_name=file_name or attrs.get("fileName") or "",
        content=fm.body,
    )


async def ingest_markdown(
    store: KnowledgeStore,
    embedder: EmbeddingClient,
    doc_key: str,
    content: str,
    **meta,
) -> int:
    """端到端入库：返回写入的分块数。"""
    doc = build_document(doc_key, content, **meta)
    service = PolicyChunkingService(chunk_size=settings.chunk_size, config=ChunkConfig())
    chunks = service.split(doc)
    if not chunks:
        return 0
    embeddings = await embedder.embed_all([c.text for c in chunks])
    return await store.aupsert(doc_key, chunks, embeddings)


__all__ = [
    "build_document",
    "ingest_markdown",
    "make_embedder",
    "make_store",
]
