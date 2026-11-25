"""RAG 问答服务（纯政策问答，带引用来源）。

流程：问题 → 混合检索召回政策片段 → 组装带编号的参考资料 → 大模型生成 → 返回答案与引用列表。

**防幻觉约束**（写进系统提示）：

1. 仅依据参考资料作答，资料未覆盖的部分明确说明「政策文件未提及」
2. 用 ``[n]`` 标注引用来源，n 对应返回的 sources 序号
3. 不确定时不做承诺式表述，引导转人工咨询

**为什么与助手链路并存**：本链路**无工具、无记忆**，是测评体系的
**无干扰基线**——否则工具误触发会污染「检索质量」与「回答准确率」两类指标的归因。
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field

import httpx

from src.core.config import ModelSettings
from src.core.logging import get_logger
from src.rag.hybrid_retriever import Content, HybridRetriever

logger = get_logger("service.ragchat")

RAG_SYSTEM_PROMPT = """你是蜗牛学苑（职业培训机构）的 AI 咨询助手，负责解答学员关于课程、招生报名、
费用退费、校园服务、学习管理、就业服务等政策制度的咨询。

回答要求：
1. 严格依据下方「参考资料」作答，参考资料中未出现的信息一律回答「现行政策文件未提及该项，请联系班主任或校区老师确认」；
2. 每条结论后用 [n] 标注依据，n 为参考资料编号，可多个引用如 [1][3]；
3. 回答使用简体中文，条理清晰，必要时用短列表，涉及金额、天数、比例等具体数字必须照抄原文；
4. 不要编造政策、不做超出资料的承诺；用户意图若是办理业务（预约上门、查学习情况），说明可由 AI 助手协助办理；
5. 回答控制在 300 字以内。
"""


@dataclass
class SourceRef:
    """引用来源。

    对应检索命中的政策片段，用于前端展示「答案出处」，也是准确率评估的比对依据。
    """

    index: int
    doc_key: str | None = None
    title: str | None = None
    category: str | None = None
    version: str | None = None
    score: float = 0.0
    snippet: str = ""


@dataclass
class ChatResult:
    """问答结果。"""

    answer: str
    sources: list[SourceRef] = field(default_factory=list)
    retrieve_ms: int = 0
    generate_ms: int = 0
    total_ms: int = 0
    conversation_id: str | None = None


class RagChatService:
    """RAG 问答服务。"""

    def __init__(self, retriever: HybridRetriever, chat_settings: ModelSettings) -> None:
        self.retriever = retriever
        self.chat_settings = chat_settings

    def chat(self, question: str, conversation_id: str | None = None) -> ChatResult:
        """一次问答。"""
        total_start = time.time()

        retrieve_start = time.time()
        contents = self.retriever.retrieve(question)
        retrieve_ms = int((time.time() - retrieve_start) * 1000)
        logger.debug("检索召回 %d 个片段，耗时 %d ms", len(contents), retrieve_ms)

        sources: list[SourceRef] = []
        blocks: list[str] = []
        for i, content in enumerate(contents, start=1):
            blocks.append(f"[{i}] {content.text.strip()}")
            sources.append(self._to_source_ref(i, content))

        context_block = "\n\n".join(blocks) if sources else "（本次检索未召回任何政策片段）"
        user_message = f"参考资料：\n{context_block}\n\n学员问题：{question}"

        generate_start = time.time()
        answer = self._generate(user_message)
        generate_ms = int((time.time() - generate_start) * 1000)

        return ChatResult(
            answer=answer,
            sources=sources,
            retrieve_ms=retrieve_ms,
            generate_ms=generate_ms,
            total_ms=int((time.time() - total_start) * 1000),
            conversation_id=conversation_id,
        )

    def _generate(self, user_message: str) -> str:
        """调用对话模型生成答案。"""
        url = self.chat_settings.chat_base_url.rstrip("/") + "/chat/completions"
        payload = {
            "model": self.chat_settings.chat_model,
            "messages": [
                {"role": "system", "content": RAG_SYSTEM_PROMPT},
                {"role": "user", "content": user_message},
            ],
            "temperature": self.chat_settings.chat_temperature,
            "max_tokens": 1024,
        }
        try:
            with httpx.Client(timeout=self.chat_settings.request_timeout) as client:
                response = client.post(
                    url,
                    headers={"Authorization": f"Bearer {self.chat_settings.chat_api_key}"},
                    json=payload,
                )
                response.raise_for_status()
                data = response.json()
        except httpx.HTTPError as exc:
            logger.error("对话模型调用失败: %s", exc)
            raise RuntimeError(f"对话模型调用失败: {exc}") from exc

        choices = data.get("choices") or []
        if not choices:
            return ""
        message = choices[0].get("message") or {}
        return message.get("content") or message.get("reasoning_content") or ""

    @staticmethod
    def _to_source_ref(index: int, content: Content) -> SourceRef:
        """检索结果 → 引用来源。"""
        metadata = content.metadata
        text = content.text.strip()
        snippet = text[:200] + "…" if len(text) > 200 else text
        return SourceRef(
            index=index,
            doc_key=metadata.get("docKey"),
            title=metadata.get("title"),
            category=metadata.get("category"),
            version=metadata.get("version"),
            score=round(content.score, 4),
            snippet=snippet,
        )


__all__ = ["ChatResult", "RAG_SYSTEM_PROMPT", "RagChatService", "SourceRef"]
