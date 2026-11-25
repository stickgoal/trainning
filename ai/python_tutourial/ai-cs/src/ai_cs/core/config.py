import os
from pathlib import Path

class Config:
    # ---------- 路径 ----------
    ROOT = Path(__file__).resolve().parents[3]          # ai-cs/，相对自身定位
    KNOWLEDGE_DIR = ROOT / "knowledge_docs"
    CHROMA_DIR = ROOT / "chroma_db"                     # 持久化向量库
    LOG_DIR = ROOT / "logs"

    

    # ---------- 模型（环境变量优先，默认与课程一致）----------
    LLM_MODEL = os.getenv("DEEPSEEK_MODEL", "deepseek-chat")
    EMBED_MODEL = os.getenv("EMBED_MODEL", "BAAI/bge-small-zh-v1.5")
    RERANK_MODEL = os.getenv("RERANK_MODEL", "BAAI/bge-reranker-base")
    LLM_TEMPERATURE= float(os.getenv("LLM_TEMPERATURE", 0.2))  # 问答要稳定

    # ---------- 检索参数（三个数字决定检索质量，集中才好调）----------
    BASIC_K = 3          # 纯向量模式保留几条
    RECALL_K = 20         # 多路召回每路几条（给精排留空间）
    RERANK_TOP_N = 4      # 精排后留几条进 LLM

    # ---------- 切分参数（中文友好）----------
    CHUNK_SIZE = 400
    CHUNK_OVERLAP = 60
    SEPARATORS = ["\n\n", "\n", "。", "；", " ", ""]

    # ---------- 运行开关 ----------
    RETRIEVER_MODE = os.getenv("RETRIEVER_MODE", "hybrid")  # hybrid（默认）| basic