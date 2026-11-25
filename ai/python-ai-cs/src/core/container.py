"""依赖装配（轻量容器）。

FastAPI 没有 Spring 的 IoC 容器，本模块用一个显式的 ``AppContainer``
把各层组件装配起来。装配集中在**一处**，避免「在路由函数里 new 对象」造成的
实例不一致（每请求重建模型会导致 embedding/LLM 客户端反复初始化）。

**关键约束**：embedding 客户端与精排模型都很「重」（后者要加载 266MB ONNX），
必须**进程内单例复用**，禁止每请求重建。
"""

from __future__ import annotations

from dataclasses import dataclass

from src.agents.assistant import ConsultantAssistant, ConversationMemoryRegistry
from src.core.config import settings
from src.core.logging import get_logger
from src.db.engine import SessionLocal
from src.rag.bm25 import Bm25Retriever
from src.rag.chunking import PolicyChunkingService
from src.rag.embedding import EmbeddingClient
from src.rag.hybrid_retriever import HybridRetriever
from src.rag.ingest import KnowledgeIngestService, PolicyDocumentLoader
from src.rag.query_expander import QueryExpander
from src.rag.rerank import ScoringModelProvider
from src.rag.storage import DocumentStorage, LocalFileSystemDocumentStorage
from src.rag.vector_store import RedisVectorStore
from src.tools.appointment_tool import AppointmentTool
from src.tools.recorder import ToolCallRecorder, ToolInvocationTracker
from src.tools.student_tool import StudentQueryTool

logger = get_logger("core.container")


class AppContainer:
    """应用组件容器（进程内单例）。"""

    def __init__(self) -> None:
        # ---------- 存储与向量库 ----------
        self.storage: DocumentStorage = LocalFileSystemDocumentStorage(
            settings.storage.dir
        )
        self.vector_store = RedisVectorStore(settings.redis)

        # ---------- 模型 ----------
        self.embedding_client = EmbeddingClient(settings.models)
        self.scoring_provider = ScoringModelProvider(settings.hybrid.rerank)

        # ---------- RAG ----------
        self.chunking_service = PolicyChunkingService(
            chunk_size=settings.chunk_size,
            chunk_config=settings.chunk,
        )
        self.document_loader = PolicyDocumentLoader(self.storage)
        self.bm25_retriever = Bm25Retriever(settings.redis, settings.hybrid.bm25)
        self.query_expander = QueryExpander(settings.models, settings.hybrid)
        self.retriever = HybridRetriever(
            vector_store=self.vector_store,
            embedding_client=self.embedding_client,
            bm25_retriever=self.bm25_retriever,
            query_expander=self.query_expander,
            scoring_provider=self.scoring_provider,
            hybrid_config=settings.hybrid,
            vector_top_k=settings.hybrid.vector_top_k,
            vector_min_score=settings.hybrid.vector_min_score,
        )

        # ---------- 工具与助手 ----------
        self.tool_recorder = ToolCallRecorder()
        self.tool_tracker = ToolInvocationTracker()
        self.memory_registry = ConversationMemoryRegistry(
            max_messages_per_session=settings.max_conversation_turns
        )
        # 助手需要数据库会话（工具要读写业务库），故按请求构建（见 build_assistant）；
        # 但**重组件**（向量库、embedding 客户端、精排模型）仍复用容器单例。

    def start(self) -> None:
        """启动期初始化：确保索引存在 + 后台预热精排模型。"""
        try:
            self.vector_store.ensure_index()
            self.bm25_retriever.ensure_index()
        except Exception as exc:
            logger.warning("索引初始化异常（不阻断启动）: %s", exc)
        # 精排模型后台预热：ONNX 加载约需 2-3s，不应拖慢应用启动
        self.scoring_provider.warm_up()

    def build_assistant(self, session) -> ConsultantAssistant:
        """构建带 session 的助手实例。

        工具需要数据库会话，故按请求构建助手；
        但**重组件**（向量库、embedding 客户端、精排模型）仍复用容器单例。
        """
        from src.services.appointment_service import AppointmentService
        from src.services.student_profile_service import StudentProfileService

        return ConsultantAssistant(
            retriever=self.retriever,
            appointment_tool=AppointmentTool(
                AppointmentService(session), self.tool_recorder
            ),
            student_tool=StudentQueryTool(StudentProfileService(session)),
            tool_tracker=self.tool_tracker,
            memory_registry=self.memory_registry,
            chat_settings=settings.models,
        )

    def build_ingest_service(self, session) -> KnowledgeIngestService:
        """构建入库服务。"""
        return KnowledgeIngestService(
            loader=self.document_loader,
            chunking_service=self.chunking_service,
            embedding_client=self.embedding_client,
            vector_store=self.vector_store,
            session=session,
        )


_container: AppContainer | None = None


def get_container() -> AppContainer:
    """取应用容器单例。"""
    global _container
    if _container is None:
        _container = AppContainer()
    return _container


def get_session():
    """FastAPI 依赖：数据库会话。"""
    session = SessionLocal()
    try:
        yield session
    finally:
        session.close()


__all__ = ["AppContainer", "get_container", "get_session"]
