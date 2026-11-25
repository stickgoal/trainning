"""FastAPI 应用入口与路由。

接口清单（与 Java 版契约一致，前端静态资源可直接复用）：

==========================================  ==========================================
方法                                          路径
==========================================  ==========================================
GET                                           /api/health
POST                                          /api/chat
POST                                          /api/assistant/chat
DELETE                                        /api/assistant/conversation
GET                                           /api/assistant/conversation/status
GET                                           /api/admin/knowledge/documents
POST                                          /api/admin/knowledge/documents
DELETE                                        /api/admin/knowledge/documents/{docKey}
POST                                          /api/admin/knowledge/documents/import
POST                                          /api/admin/knowledge/reload
POST                                          /api/admin/eval/retrieval
==========================================  ==========================================

**两条问答链路并存**是刻意的：

- ``/api/chat`` —— 纯政策问答，返回引用来源；是测评体系的**无干扰基线**
- ``/api/assistant/chat`` —— 全能力助手（政策 + 工具 + 多轮记忆），用于「办事」场景
"""

from __future__ import annotations

from fastapi import Depends, File, Query, Request, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy.orm import Session

from src.api.schemas import (
    AssistantChatRequest,
    AssistantChatResponse,
    ChatRequest,
    ChatResponse,
    DocumentImportResult,
    DocumentUploadResult,
    IngestResultModel,
    KnowledgeDocumentModel,
    RetrievalEvalCase,
    RetrievalEvalReport,
    SourceRefModel,
)
from src.core.config import ROOT, settings
from src.core.container import get_container, get_session
from src.core.logging import get_logger
from src.core.response import (
    ApiResponse,
    InvalidArgumentError,
    ServiceUnavailableError,
    register_exception_handlers,
)
from src.services.assistant_chat_service import AssistantChatService
from src.services.knowledge_document_service import KnowledgeDocumentService
from src.services.rag_chat_service import RagChatService
from src.services.retrieval_eval_service import MODE_HYBRID, RetrievalEvalService

logger = get_logger("api")

STATIC_DIR = ROOT / "static"

from fastapi import FastAPI  # noqa: E402  (放在常量之后便于阅读)

app = FastAPI(
    title="蜗牛学苑 AI 咨询助手（Python 版）",
    version=settings.app_version,
    description="LangChain 生态 + Redis Stack 混合检索的生产级 RAG 系统",
)

register_exception_handlers(app)


@app.on_event("startup")
def _startup() -> None:
    """进程启动时初始化业务库、灌入演示数据与索引（幂等）。"""
    from src.db.engine import SessionLocal, init_db
    from src.db.seed import seed_all

    init_db()
    # 演示数据：仅 dev 环境灌入（生产环境由 DBA 自行准备数据）
    if settings.environment.lower() != "prod":
        session = SessionLocal()
        try:
            students, appointments = seed_all(session)
            if students or appointments:
                logger.info(
                    "演示数据已灌入: 学生档案 %d 条 / 预约单 %d 条", students, appointments
                )
        finally:
            session.close()

    get_container().start()
    logger.info("应用已启动: %s v%s", settings.app_name, settings.app_version)


# ---------- 健康检查 ----------

@app.get("/api/health")
def health() -> ApiResponse[dict]:
    """健康检查 / 配置自检。

    用于快速确认：应用正常启动、对话/嵌入模型是否已配置、向量库位置。
    """
    container = get_container()
    info = {
        "application": settings.app_name,
        "version": settings.app_version,
        "chatModel": settings.models.chat_model if settings.chat_ready else "not-configured",
        "embeddingModel": (
            settings.models.embedding_model if settings.embedding_ready else "not-configured"
        ),
        "storageDir": container.storage.root(),
        "chunkSize": settings.chunk_size,
        "maxResults": settings.max_results,
        "vectorStore": (
            f"{settings.redis.host}:{settings.redis.port} "
            f"(index={settings.redis.index_name}, vectors={container.vector_store.count()})"
        ),
        "hybridEnabled": settings.hybrid.enabled,
        "activeSessions": container.memory_registry.active_sessions(),
    }
    return ApiResponse.ok(info)


# ---------- 政策问答（纯 RAG，无工具无记忆） ----------

@app.post("/api/chat")
def chat(
    request: ChatRequest,
    session: Session = Depends(get_session),
) -> ApiResponse[ChatResponse]:
    """政策咨询问答（单轮，附引用来源）。"""
    if not settings.chat_ready:
        raise ServiceUnavailableError("对话模型未配置（DEEPSEEK_API_KEY 缺失）")

    container = get_container()
    service = RagChatService(container.retriever, settings.models)
    result = service.chat(request.question, request.conversation_id)

    return ApiResponse.ok(
        ChatResponse(
            answer=result.answer,
            sources=[
                SourceRefModel(
                    index=s.index,
                    docKey=s.doc_key,
                    title=s.title,
                    category=s.category,
                    version=s.version,
                    score=s.score,
                    snippet=s.snippet,
                )
                for s in result.sources
            ],
            retrieveMs=result.retrieve_ms,
            generateMs=result.generate_ms,
            totalMs=result.total_ms,
            conversationId=result.conversation_id,
        )
    )


# ---------- 智能助手（政策 + 工具 + 多轮记忆） ----------

@app.post("/api/assistant/chat")
def assistant_chat(
    request: AssistantChatRequest,
    session: Session = Depends(get_session),
) -> ApiResponse[AssistantChatResponse]:
    """AI 助手对话（全能力）。"""
    if not settings.chat_ready:
        raise ServiceUnavailableError("对话模型未配置（DEEPSEEK_API_KEY 缺失）")

    container = get_container()
    assistant = container.build_assistant(session)
    service = AssistantChatService(
        assistant=assistant,
        recorder=container.tool_recorder,
        tool_tracker=container.tool_tracker,
        memory_registry=container.memory_registry,
    )
    result = service.chat(request.question, request.conversationId)

    return ApiResponse.ok(
        AssistantChatResponse(
            answer=result.answer,
            conversationId=result.conversation_id,
            sideEffects=result.side_effects,
            toolsInvoked=result.tools_invoked,
            totalMs=result.total_ms,
        )
    )


@app.delete("/api/assistant/conversation")
def reset_conversation(
    conversationId: str = Query(..., description="会话 ID"),
    session: Session = Depends(get_session),
) -> ApiResponse[None]:
    """重置会话（「重新开始对话」）。"""
    container = get_container()
    service = AssistantChatService(
        assistant=container.build_assistant(session),
        recorder=container.tool_recorder,
        tool_tracker=container.tool_tracker,
        memory_registry=container.memory_registry,
    )
    service.reset(conversationId)
    return ApiResponse.ok(None)


@app.get("/api/assistant/conversation/status")
def conversation_status() -> ApiResponse[dict]:
    """会话状态（活跃会话数，用于运维观察）。"""
    container = get_container()
    return ApiResponse.ok({"activeSessions": container.memory_registry.active_sessions()})


# ---------- 知识库管理 ----------

@app.get("/api/admin/knowledge/documents")
def list_documents(
    session: Session = Depends(get_session),
) -> ApiResponse[list[KnowledgeDocumentModel]]:
    """查看已登记的知识文档。"""
    container = get_container()
    service = KnowledgeDocumentService(
        storage=container.storage,
        session=session,
        ingest_service=container.build_ingest_service(session),
    )
    records = service.list_documents()
    return ApiResponse.ok(
        [
            KnowledgeDocumentModel(
                id=r.id,
                docKey=r.doc_key,
                title=r.title,
                category=r.category,
                version=r.version,
                sourcePath=r.source_path,
                fileHash=r.file_hash,
                chunkCount=r.chunk_count,
                ingestedAt=r.ingested_at.isoformat() if r.ingested_at else None,
                status=r.status,
                createdAt=r.created_at.isoformat() if r.created_at else None,
                updatedAt=r.updated_at.isoformat() if r.updated_at else None,
            )
            for r in records
        ]
    )


@app.post("/api/admin/knowledge/documents")
async def upload_document(
    file: UploadFile = File(..., description="Markdown 文档（字段名 file）"),
    session: Session = Depends(get_session),
) -> ApiResponse[DocumentUploadResult]:
    """上传知识文档：落存储并登记（PENDING，需再调 reload 生效）。"""
    if not file.filename:
        raise InvalidArgumentError("未提供文件名")
    content = await file.read()
    if not content:
        raise InvalidArgumentError("空文件")
    max_bytes = settings.storage.max_file_size_mb * 1024 * 1024
    if len(content) > max_bytes:
        raise InvalidArgumentError(
            f"文件超过大小上限（{settings.storage.max_file_size_mb} MB）"
        )

    container = get_container()
    service = KnowledgeDocumentService(
        storage=container.storage,
        session=session,
        ingest_service=container.build_ingest_service(session),
    )
    try:
        result = service.upload(file.filename, content)
    except ValueError as exc:
        raise InvalidArgumentError(str(exc)) from exc
    return ApiResponse.ok(DocumentUploadResult(**result))


@app.delete("/api/admin/knowledge/documents/{docKey}")
def delete_document(
    docKey: str,
    session: Session = Depends(get_session),
) -> ApiResponse[None]:
    """删除知识文档：删存储文件 + 删向量 + 删登记记录。"""
    container = get_container()
    service = KnowledgeDocumentService(
        storage=container.storage,
        session=session,
        ingest_service=container.build_ingest_service(session),
    )
    try:
        service.delete(docKey)
    except ValueError as exc:
        raise InvalidArgumentError(str(exc)) from exc
    return ApiResponse.ok(None)


@app.post("/api/admin/knowledge/documents/import")
def import_documents(
    sourceDir: str = Query(..., description="服务器目录路径"),
    session: Session = Depends(get_session),
) -> ApiResponse[DocumentImportResult]:
    """从服务器目录批量导入（一次性迁移 / OCR 产物入库）。"""
    container = get_container()
    service = KnowledgeDocumentService(
        storage=container.storage,
        session=session,
        ingest_service=container.build_ingest_service(session),
    )
    try:
        result = service.import_from_directory(sourceDir)
    except ValueError as exc:
        raise InvalidArgumentError(str(exc)) from exc
    return ApiResponse.ok(DocumentImportResult(**result))


@app.post("/api/admin/knowledge/reload")
def reload_knowledge(session: Session = Depends(get_session)) -> ApiResponse[IngestResultModel]:
    """重建知识库：清空向量库 → 重新加载文档 → 切分 → 嵌入 → 入库。"""
    if not settings.embedding_ready:
        raise ServiceUnavailableError("嵌入模型未配置（DASHSCOPE_API_KEY 缺失）")

    container = get_container()
    service = container.build_ingest_service(session)
    result = service.reload()
    return ApiResponse.ok(
        IngestResultModel(
            documentCount=result.document_count,
            chunkCount=result.chunk_count,
            skippedCount=result.skipped_count,
            durationMs=result.duration_ms,
            items=[
                {
                    "docKey": i.doc_key,
                    "title": i.title,
                    "category": i.category,
                    "chunkCount": i.chunk_count,
                    "success": i.success,
                    "message": i.message,
                }
                for i in result.items
            ],
        )
    )


# ---------- 检索评测 ----------

@app.post("/api/admin/eval/retrieval")
def eval_retrieval(
    cases: list[RetrievalEvalCase] | None = None,
    mode: str = Query(MODE_HYBRID, description="hybrid（混合检索）或 vector（单一向量召回基线）"),
) -> ApiResponse[RetrievalEvalReport]:
    """执行检索评测（只跑检索不跑生成，无 LLM 生成费用）。"""
    container = get_container()
    service = RetrievalEvalService(container.retriever)
    try:
        report = service.run(mode, cases)
    except ValueError as exc:
        raise InvalidArgumentError(str(exc)) from exc
    return ApiResponse.ok(report)


# ---------- 静态前端 ----------

if STATIC_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")


@app.get("/")
def index():
    """静态对话界面。"""
    index_file = STATIC_DIR / "index.html"
    if index_file.exists():
        return FileResponse(index_file)
    return JSONResponse({"message": "静态资源未部署"}, status_code=404)


__all__ = ["app"]
