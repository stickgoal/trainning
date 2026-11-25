"""Application configuration via pydantic-settings.

All keys are prefixed with ``RAG_`` and can be overridden by environment
variables or a ``.env`` file. The previous project split config/container/
schemas across three files; here a single typed ``Settings`` absorbs that role.
"""
from __future__ import annotations

from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent


class Settings(BaseSettings):
    model_config = {
        "env_prefix": "RAG_",
        "extra": "ignore",
        "env_file": ".env",
        "env_file_encoding": "utf-8",
    }

    # --- storage ---------------------------------------------------------
    data_dir: Path = BASE_DIR / "data"
    db_filename: str = "app.db"
    kb_filename: str = "kb.db"  # 知识库（向量 + FTS5），与业务库分离但同为单文件
    storage_dir: Path = BASE_DIR / "data" / "documents"

    # --- LLM (DeepSeek, OpenAI-compatible) -------------------------------
    deepseek_api_key: str = ""
    deepseek_base_url: str = "https://api.deepseek.com/v1"
    chat_model: str = "deepseek-chat"
    temperature: float = 0.3

    # --- embeddings (DashScope, OpenAI-compatible) -----------------------
    dashscope_api_key: str = ""
    dashscope_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    embedding_model: str = "text-embedding-v3"
    embed_dim: int = 1024

    # --- rerank (ONNX cross-encoder, torch-free) -------------------------
    reranker_model_path: Path | None = None
    reranker_tokenizer_path: Path | None = None

    # --- RAG pipeline ----------------------------------------------------
    chunk_size: int = 400
    chunk_overlap: int = 60
    max_segment_length: int = 510
    vector_top_k: int = 10
    bm25_top_k: int = 10
    rerank_candidate_limit: int = 10
    final_top_k: int = 5
    hybrid_enabled: bool = True
    no_answer_threshold: float = -4.5
    query_expansion_count: int = 1

    # --- dev / server ----------------------------------------------------
    seed_demo: bool = False
    host: str = "127.0.0.1"
    port: int = 8082

    @property
    def db_path(self) -> Path:
        return self.data_dir / self.db_filename

    @property
    def kb_path(self) -> Path:
        return self.data_dir / self.kb_filename


settings = Settings()
