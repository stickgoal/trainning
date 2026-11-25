"""请求 / 响应模型（Pydantic v2）。

字段命名与 Java 侧 DTO 对齐（前端契约不变，前端静态资源可直接复用）。
"""

from __future__ import annotations

from typing import Any

from pydantic import BaseModel, Field


# ---------- 问答 ----------

class ChatRequest(BaseModel):
    """问答请求。"""

    question: str = Field(..., min_length=1, max_length=1000, description="用户问题")
    conversation_id: str | None = Field(default=None, description="会话 ID（当前仅透传回显）")


class SourceRefModel(BaseModel):
    """引用来源。"""

    index: int
    docKey: str | None = None
    title: str | None = None
    category: str | None = None
    version: str | None = None
    score: float = 0.0
    snippet: str = ""


class ChatResponse(BaseModel):
    """问答响应。"""

    answer: str
    sources: list[SourceRefModel] = Field(default_factory=list)
    retrieveMs: int = 0
    generateMs: int = 0
    totalMs: int = 0
    conversationId: str | None = None


# ---------- 助手 ----------

class AssistantChatRequest(BaseModel):
    """助手对话请求。"""

    question: str = Field(..., min_length=1, max_length=1000, description="学员提问")
    conversationId: str | None = Field(
        default=None, description="会话 ID（可选，为空则新建会话；后续轮次需回传以保持上下文）"
    )


class AssistantChatResponse(BaseModel):
    """助手对话响应。"""

    answer: str
    conversationId: str
    sideEffects: list[dict[str, Any]] = Field(default_factory=list)
    toolsInvoked: list[str] = Field(default_factory=list)
    totalMs: int = 0


# ---------- 知识库管理 ----------

class DocumentUploadResult(BaseModel):
    """文档上传结果。"""

    docKey: str
    fileName: str
    storageKey: str
    size: int
    fileHash: str
    action: str = Field(description="CREATED-新增登记 / UPDATED-更新已登记文档")


class DocumentImportItem(BaseModel):
    """批量导入的单文件明细。"""

    fileName: str
    docKey: str | None = None
    action: str = Field(description="IMPORTED / UPDATED / SKIPPED / FAILED")
    message: str = ""


class DocumentImportResult(BaseModel):
    """目录批量导入结果。"""

    imported: int = 0
    updated: int = 0
    skipped: int = 0
    failed: int = 0
    items: list[DocumentImportItem] = Field(default_factory=list)


class DocumentIngestItem(BaseModel):
    """单份文档的入库明细。"""

    docKey: str | None = None
    title: str | None = None
    category: str | None = None
    chunkCount: int = 0
    success: bool = False
    message: str = ""


class IngestResultModel(BaseModel):
    """知识入库结果。"""

    documentCount: int = 0
    chunkCount: int = 0
    skippedCount: int = 0
    durationMs: int = 0
    items: list[DocumentIngestItem] = Field(default_factory=list)


class KnowledgeDocumentModel(BaseModel):
    """已登记的知识文档。"""

    id: int
    docKey: str
    title: str
    category: str | None = None
    version: str | None = None
    sourcePath: str
    fileHash: str
    chunkCount: int = 0
    ingestedAt: str | None = None
    status: str
    createdAt: str | None = None
    updatedAt: str | None = None


# ---------- 评测 ----------

class RetrievalEvalCase(BaseModel):
    """检索评测用例。

    既用于从评测集 JSON 反序列化，也允许调用接口时 inline 传入。
    """

    id: str | None = None
    question: str
    expectedDocKey: str | None = None
    acceptableDocKeys: list[str] | None = None
    tags: list[str] | None = None

    def accepted_doc_keys(self) -> list[str]:
        """实际可接受的 docKey 集合（期望值 + 可接受值）。"""
        keys: list[str] = []
        if self.expectedDocKey and self.expectedDocKey.strip():
            keys.append(self.expectedDocKey)
        for key in self.acceptableDocKeys or []:
            if key and key.strip():
                keys.append(key)
        return keys


class RetrievalEvalCaseResult(BaseModel):
    """单条评测用例的执行结果。"""

    id: str | None = None
    question: str
    expectedDocKey: str | None = None
    rank: int | None = None
    hitAt1: bool = False
    hitAt5: bool = False
    reciprocalRank: float = 0.0
    latencyMs: int = 0
    topDocKeys: list[str] = Field(default_factory=list)


class RetrievalEvalReport(BaseModel):
    """检索评测报告。"""

    mode: str
    total: int = 0
    hitAt1Count: int = 0
    hitAt5Count: int = 0
    hitAt1Rate: float = 0.0
    hitAt5Rate: float = 0.0
    mrr: float = 0.0
    avgLatencyMs: int = 0
    results: list[RetrievalEvalCaseResult] = Field(default_factory=list)


__all__ = [
    "AssistantChatRequest",
    "AssistantChatResponse",
    "ChatRequest",
    "ChatResponse",
    "DocumentImportItem",
    "DocumentImportResult",
    "DocumentIngestItem",
    "DocumentUploadResult",
    "IngestResultModel",
    "KnowledgeDocumentModel",
    "RetrievalEvalCase",
    "RetrievalEvalCaseResult",
    "RetrievalEvalReport",
    "SourceRefModel",
]
