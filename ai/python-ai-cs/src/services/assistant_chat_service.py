"""助手对话服务（Phase 3）。

**职责边界：只做编排与结果聚合，不做业务判断。**
问答交给 Agent（模型 + 检索 + 工具），副作用通过 ToolCallRecorder 回捞。

之所以要把工具副作用单独回捞：工具返回的预约单号会进入模型上下文，
模型转述时可能改写格式甚至漏掉；**结构化结果必须以服务端的记录为准**。
"""

from __future__ import annotations

import time
import uuid
from dataclasses import dataclass, field
from typing import Any

from src.agents.assistant import ConsultantAssistant, ConversationMemoryRegistry
from src.core.logging import get_logger
from src.tools.recorder import ToolCallRecorder, ToolInvocationTracker

logger = get_logger("service.assistantchat")


@dataclass
class AssistantChatResult:
    """助手对话结果。

    比纯 RAG 的 ChatResult 多两个字段：

    - ``side_effects``：本轮工具产生的结构化副作用（预约单号等），前端必须原样展示
    - ``tools_invoked``：本轮实际触发的工具名，便于排查「该调工具却没调」的问题
    """

    answer: str
    conversation_id: str
    side_effects: list[dict[str, Any]] = field(default_factory=list)
    tools_invoked: list[str] = field(default_factory=list)
    total_ms: int = 0


class AssistantChatService:
    """AI 助手对话服务。"""

    def __init__(
        self,
        assistant: ConsultantAssistant,
        recorder: ToolCallRecorder,
        tool_tracker: ToolInvocationTracker,
        memory_registry: ConversationMemoryRegistry,
    ) -> None:
        self.assistant = assistant
        self.recorder = recorder
        self.tool_tracker = tool_tracker
        self.memory_registry = memory_registry

    def chat(self, question: str, conversation_id: str | None = None) -> AssistantChatResult:
        """一轮对话。"""
        if not question or not question.strip():
            from src.core.response import InvalidArgumentError

            raise InvalidArgumentError("问题不能为空")

        conversation = (
            conversation_id.strip()
            if conversation_id and conversation_id.strip()
            else str(uuid.uuid4())
        )

        start = time.time()
        self.tool_tracker.begin()
        tools_invoked: list[str] = []
        try:
            answer = self.assistant.chat(conversation, question.strip())
            tools_invoked = self.tool_tracker.drain()
        finally:
            # 无论成功失败都要清理本轮记录，避免并发请求串数据
            self.tool_tracker.drain()

        result = AssistantChatResult(
            answer=answer,
            conversation_id=conversation,
            tools_invoked=tools_invoked,
            side_effects=self.recorder.drain(conversation),
            total_ms=int((time.time() - start) * 1000),
        )
        logger.info(
            "对话完成: conversationId=%s, sideEffects=%d, %d ms",
            conversation,
            len(result.side_effects),
            result.total_ms,
        )
        return result

    def reset(self, conversation_id: str) -> None:
        """清空会话记忆（「重新开始对话」）。"""
        from src.core.response import InvalidArgumentError

        if not conversation_id or not conversation_id.strip():
            raise InvalidArgumentError("会话 ID 不能为空")
        self.memory_registry.clear(conversation_id)
        self.recorder.clear(conversation_id)


__all__ = ["AssistantChatResult", "AssistantChatService"]
