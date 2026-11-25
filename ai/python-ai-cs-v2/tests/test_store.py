"""知识库存储单测（numpy 兜底路径，不需 sqlite-vec / 网络）。"""
import tempfile
from pathlib import Path

import numpy as np

from app.rag.chunk import Chunk
from app.rag.store import KnowledgeStore, SearchHit

DIM = 8


def _tmp_store() -> KnowledgeStore:
    fd = tempfile.NamedTemporaryFile(suffix=".db", delete=False)
    fd.close()
    return KnowledgeStore(Path(fd.name), dim=DIM)


def _chunks(n: int) -> list[Chunk]:
    return [
        Chunk(text=f"文档块 {i} 关于退费政策与退款流程", metadata={"docKey": "d", "chunkIndex": str(i)})
        for i in range(n)
    ]


def _embeddings(n: int) -> list[list[float]]:
    rng = np.random.default_rng(0)
    return rng.standard_normal((n, DIM)).tolist()


def test_upsert_and_vector_search():
    store = _tmp_store()
    chunks = _chunks(5)
    embs = _embeddings(5)
    store.upsert("d", chunks, embs)

    q = embs[0]  # 与第 0 块最相似
    hits = store.search_vector(q, k=3)
    assert len(hits) == 3
    assert isinstance(hits[0], SearchHit)
    assert hits[0].metadata["docKey"] == "d"


def test_bm25_search():
    store = _tmp_store()
    store.upsert("d", _chunks(3), _embeddings(3))
    hits = store.search_bm25("退费政策", k=2)
    assert len(hits) >= 1
    assert any("退费政策" in h.text for h in hits)


def test_delete_removes_chunks():
    store = _tmp_store()
    store.upsert("d", _chunks(3), _embeddings(3))
    store.delete("d")
    hits = store.search_vector(_embeddings(1)[0], k=5)
    assert hits == []
