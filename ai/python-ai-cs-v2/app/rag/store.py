"""知识库存储（sqlite-vec 稠密向量 + SQLite FTS5 全文，单文件、零外部服务）。

设计取舍：
- **稠密向量**：优先用 sqlite-vec 的 ``vec0`` 做 KNN；若扩展不可用（或环境无法
  ``load_extension``），自动降级为 **numpy 暴力余弦**——功能等价且对中小语料足够快。
- **全文/BM25**：用 SQLite 内置 FTS5（无需扩展），``bm25()`` 排序。
- 向量、全文、元数据三者用同一 ``rowid`` 关联，删除文档时一并清理。
- 同步内核 + 异步门面（``asyncio.to_thread``），适配 async 应用。
"""
from __future__ import annotations

import asyncio
import sqlite3
import threading
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

import numpy as np

try:  # sqlite-vec 是可选加速；缺失时走 numpy 兜底
    import sqlite_vec  # type: ignore

    _HAS_SQLITE_VEC = True
except Exception:  # noqa: BLE001
    _HAS_SQLITE_VEC = False


@dataclass(frozen=True)
class SearchHit:
    text: str
    metadata: dict[str, str]
    score: float
    source: str  # "vector" | "bm25"


_META_COLUMNS = (
    "doc_key",
    "chunk_index",
    "title",
    "category",
    "version",
    "effective_date",
    "file_name",
)


class KnowledgeStore:
    def __init__(self, db_path: Path, dim: int = 1024) -> None:
        self.db_path = Path(db_path)
        self.dim = dim
        self._vec = _HAS_SQLITE_VEC
        self._lock = threading.Lock()

    # ------------------------------------------------------------------ schema
    @contextmanager
    def _connect(self):
        conn = sqlite3.connect(str(self.db_path))
        conn.row_factory = sqlite3.Row
        try:
            if self._vec:
                conn.enable_load_extension(True)
                try:
                    sqlite_vec.load(conn)
                except Exception:  # noqa: BLE001
                    self._vec = False  # 扩展不可用 → 走 numpy 兜底
            self._ensure_schema(conn)
            yield conn
            conn.commit()
        finally:
            conn.close()

    def _ensure_schema(self, conn: sqlite3.Connection) -> None:
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS chunks (
                id INTEGER PRIMARY KEY,
                doc_key TEXT NOT NULL,
                chunk_index INTEGER NOT NULL,
                title TEXT,
                category TEXT,
                version TEXT,
                effective_date TEXT,
                file_name TEXT,
                text TEXT NOT NULL,
                embedding BLOB
            );
            CREATE INDEX IF NOT EXISTS idx_chunks_doc ON chunks(doc_key);
            CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts5(
                text,
                doc_key UNINDEXED,
                chunk_index UNINDEXED
            );
            """
        )
        if self._vec:
            try:
                conn.execute(
                    f"CREATE VIRTUAL TABLE IF NOT EXISTS vec_chunks "
                    f"USING vec0(embedding float[{self.dim}])"
                )
            except Exception:  # noqa: BLE001
                self._vec = False

    # ------------------------------------------------------------------ write
    def upsert(self, doc_key: str, chunks, embeddings: list[list[float]]) -> int:
        """写入（先删后插，稳定 ID 覆盖旧版本）。返回分块数。"""
        with self._lock, self._connect() as conn:
            self._delete_doc(conn, doc_key)
            for chunk, vec in zip(chunks, embeddings):
                blob = np.asarray(vec, dtype=np.float32).tobytes()
                cur = conn.execute(
                    """
                    INSERT INTO chunks
                        (doc_key, chunk_index, title, category, version,
                         effective_date, file_name, text, embedding)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """,
                    (
                        doc_key,
                        int(chunk.metadata.get("chunkIndex", 0)),
                        chunk.metadata.get("title"),
                        chunk.metadata.get("category"),
                        chunk.metadata.get("version"),
                        chunk.metadata.get("effectiveDate"),
                        chunk.metadata.get("fileName"),
                        chunk.text,
                        blob,
                    ),
                )
                rowid = cur.lastrowid
                if self._vec:
                    conn.execute(
                        "INSERT INTO vec_chunks(rowid, embedding) VALUES (?, ?)",
                        (rowid, blob),
                    )
                conn.execute(
                    "INSERT INTO chunks_fts(rowid, text, doc_key, chunk_index) "
                    "VALUES (?,?,?,?)",
                    (rowid, chunk.text, doc_key, int(chunk.metadata.get("chunkIndex", 0))),
                )
            return len(chunks)

    def delete(self, doc_key: str) -> None:
        with self._lock, self._connect() as conn:
            self._delete_doc(conn, doc_key)

    def _delete_doc(self, conn: sqlite3.Connection, doc_key: str) -> None:
        ids = [r["id"] for r in conn.execute(
            "SELECT id FROM chunks WHERE doc_key=?", (doc_key,)
        )]
        if ids:
            placeholders = ",".join("?" * len(ids))
            if self._vec:
                conn.execute(
                    f"DELETE FROM vec_chunks WHERE rowid IN ({placeholders})", ids
                )
            conn.execute(
                f"DELETE FROM chunks_fts WHERE rowid IN ({placeholders})", ids
            )
        conn.execute("DELETE FROM chunks WHERE doc_key=?", (doc_key,))

    # ------------------------------------------------------------------ read
    def search_vector(self, query_vec: list[float], k: int) -> list[SearchHit]:
        q = np.asarray(query_vec, dtype=np.float32)
        with self._lock, self._connect() as conn:
            if self._vec:
                blob = q.tobytes()
                rows = conn.execute(
                    "SELECT rowid, distance FROM vec_chunks "
                    "WHERE embedding MATCH ? AND k = ? ORDER BY distance",
                    (blob, k),
                ).fetchall()
                rowids = [r["rowid"] for r in rows]
                dist_map = {r["rowid"]: r["distance"] for r in rows}
                hits = self._fetch(conn, rowids)
                return [
                    SearchHit(h.text, h.metadata, float(dist_map[r]),
                              "vector")
                    for r, h in zip(rowids, hits)
                ]
            # numpy 兜底：全量余弦
            rows = conn.execute(
                "SELECT id, embedding FROM chunks WHERE embedding IS NOT NULL"
            ).fetchall()
            if not rows:
                return []
            ids = [r["id"] for r in rows]
            matrix = np.stack(
                [np.frombuffer(r["embedding"], dtype=np.float32) for r in rows]
            )
            sims = matrix @ q
            sims = sims / (np.linalg.norm(matrix, axis=1) * np.linalg.norm(q) + 1e-9)
            top = np.argsort(-sims)[:k]
            chosen = [ids[i] for i in top]
            hits = self._fetch(conn, chosen)
            return [
                SearchHit(h.text, h.metadata, float(sims[i]), "vector")
                for i, h in zip(top, hits)
            ]

    def search_bm25(self, query: str, k: int) -> list[SearchHit]:
        with self._lock, self._connect() as conn:
            rowids = self._bm25_rowids(conn, query, k)
            if not rowids:
                # 宽松重试：把查询拆成单字 AND，提升中文召回
                rowids = self._bm25_rowids(conn, _loose_query(query), k)
            hits = self._fetch(conn, rowids)
            return [
                SearchHit(h.text, h.metadata, float(i), "bm25")
                for i, h in zip(rowids, hits)
            ]

    def _bm25_rowids(self, conn, query: str, k: int) -> list[int]:
        fts = '"' + query.replace('"', " ") + '"'
        try:
            rows = conn.execute(
                "SELECT rowid, bm25(chunks_fts) AS score "
                "FROM chunks_fts WHERE chunks_fts MATCH ? "
                "ORDER BY score LIMIT ?",
                (fts, k),
            ).fetchall()
        except sqlite3.OperationalError:
            return []
        return [r["rowid"] for r in rows]

    def _fetch(self, conn, rowids: Iterable[int]) -> list[SearchHit]:
        rowids = list(rowids)
        if not rowids:
            return []
        placeholders = ",".join("?" * len(rowids))
        cols = ", ".join(_META_COLUMNS)
        rows = conn.execute(
            f"SELECT id, text, {cols} FROM chunks WHERE id IN ({placeholders})",
            rowids,
        ).fetchall()
        by_id = {r["id"]: r for r in rows}
        hits: list[SearchHit] = []
        for rid in rowids:
            r = by_id.get(rid)
            if r is None:
                continue
            meta = {c: (r[c] if r[c] is not None else "") for c in _META_COLUMNS}
            hits.append(SearchHit(r["text"], meta, 0.0, "vector"))
        return hits

    @property
    def using_sqlite_vec(self) -> bool:
        return self._vec

    # ------------------------------------------------------------------ async
    async def aupsert(self, doc_key, chunks, embeddings) -> int:
        return await asyncio.to_thread(self.upsert, doc_key, chunks, embeddings)

    async def adelete(self, doc_key: str) -> None:
        await asyncio.to_thread(self.delete, doc_key)

    async def asearch_vector(self, query_vec, k) -> list[SearchHit]:
        return await asyncio.to_thread(self.search_vector, query_vec, k)

    async def asearch_bm25(self, query, k) -> list[SearchHit]:
        return await asyncio.to_thread(self.search_bm25, query, k)


def _loose_query(query: str) -> str:
    """把查询拆成单字/词 AND，提升中文召回（FTS5 默认 AND 多 token）。"""
    tokens = [t for t in _CJK_OR_WORD.findall(query)]
    if not tokens:
        return query
    return " ".join(f'"{t}"' for t in tokens)


import re  # noqa: E402

_CJK_OR_WORD = re.compile(r"[\u4e00-\u9fff]|[A-Za-z0-9]+")


__all__ = ["KnowledgeStore", "SearchHit"]
