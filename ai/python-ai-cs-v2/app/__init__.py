"""python-ai-cs-v2 — Python-native RAG assistant.

Greenfield rewrite of the langchain4j RAG app:
  * sqlite-vec (dense) + SQLite FTS5 (BM25) — single file, zero external services
  * async-first (httpx / aiosqlite / FastAPI)
  * no agent framework — thin hand-rolled async tool loop
  * SQLModel for business data (pydantic + SQLAlchemy in one)
"""
