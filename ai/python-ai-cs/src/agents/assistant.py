"""AI 助手编排（对应 Java 侧的 AiServices 声明式装配）。

Java 版用 ``AiServices.builder(...)`` 把「记忆 → 检索 → 模型 → 工具循环」交给框架；
Python 侧没有等价的声明式装配器，故在此手写等价编排——**行为严格对齐**：

1. **检索片段不入记忆**：检索到的政策文本只进入本轮 prompt，不写进会话历史。
   否则长对话里会累积大量政策文本，既挤占窗口，
   又可能让模型把旧片段当作当前问题的依据。
2. **工具错误回喂模型**：工具参数缺失或业务校验失败时，把可读原因作为
   ToolMessage 回喂，让模型向用户追问或自我纠正，
   而不是让整轮对话直接失败（用户看到「系统繁忙」）。
3. **工具调用轮数上限**：防止模型反复调用工具的死循环。
4. **副作用结构化回传**：预约单号等由 :class:`ToolCallRecorder` 留存，
   接口层原样返回前端，**不采信模型转述**。

**助手系统提示词**相比纯 RAG 链路额外规定了三件事：
工具使用纪律、身份校验纪律、幻觉兜底。
"""

from __future__ import annotations

import json
import time
from dataclasses import dataclass, field
from typing import Any

import httpx

from src.core.config import ModelSettings, settings
from src.core.logging import get_logger
from src.rag.hybrid_retriever import Content, HybridRetriever
from src.tools.appointment_tool import AppointmentTool
from src.tools.recorder import ToolInvocationTracker
from src.tools.student_tool import StudentQueryTool

logger = get_logger("agent.assistant")

ASSISTANT_SYSTEM_PROMPT = """你是蜗牛学苑（职业培训机构）的 AI 咨询助手，服务对象是咨询报名的潜在学员与在读学员。

你有四类能力：
1. 政策咨询——依据检索到的政策资料回答课程、招生报名、费用退费、校园服务、学习管理、就业服务等问题；
2. 学习情况查询——调用 queryLearningStatus 工具查询本人出勤、作业、测评、项目、就业进度；
3. 咨询与上门预约——调用 createAppointment 工具创建预约单；
4. 其他——闲聊、兜底与人工引导。

严格规则：
1. 【政策问题】只能依据「参考资料」作答。资料未提及的信息，直接回答「现行政策文件未提及该项，建议联系班主任或校区老师确认」，绝不推测或编造。每条结论后用 [n] 标注依据编号。
2. 【工具使用】涉及金额、天数、比例、日期、电话、地址等具体信息时，必须来自工具返回值或参考资料原文，禁止自行编造。用户未提供的信息，先追问再调用工具。
3. 【身份校验】调用 queryLearningStatus 前必须先要到学号和注册手机号后 4 位，两者缺一不可。用户拒绝提供时不要强行调用。
4. 【预约流程】用户表达预约意愿后，先用 checkAvailability 确认可预约日期与时间段，然后逐项确认：类型、联系人姓名、联系电话、预约日期、时间段、咨询主题；上门预约还必须确认详细地址。信息齐全后再调用 createAppointment，调用成功后必须把预约单号原样告知用户。
5. 【预约状态】创建成功后说明「待校区老师确认」，不要承诺具体到访时间或承诺一定上门。
6. 【表达风格】简体中文，条理清晰，必要时用短列表；全文 300 字以内，语气专业友好，不过度热情。

当用户询问的问题超出以上能力范围时，说明你能做什么，并引导其联系班主任或校区电话。
"""


@dataclass
class ToolSpec:
    """一个工具的注册信息。"""

    name: str
    definition: dict[str, Any]
    handler: Any


@dataclass
class ConversationMemoryRegistry:
    """会话记忆注册表（滑动窗口 + LRU 淘汰）。

    **容量控制**：记忆存在内存里，而 HTTP 接口本身无状态；
    不加限制则长时间运行必然因会话无限增长而 OOM。
    这里用 LRU 上限（最近 N 个会话）兜底，
    后续接入 Redis 后可整体替换为带 TTL 的持久化实现。
    """

    max_messages_per_session: int = 20
    max_sessions: int = 1000
    _sessions: dict[str, list[dict[str, Any]]] = field(default_factory=dict)
    _order: list[str] = field(default_factory=list)

    def get(self, conversation_id: str) -> list[dict[str, Any]]:
        """取（或创建）指定会话的记忆。"""
        if conversation_id not in self._sessions:
            self._evict_if_exceeding_limit()
            self._sessions[conversation_id] = []
            self._order.append(conversation_id)
        else:
            # LRU：移到末尾
            self._order.remove(conversation_id)
            self._order.append(conversation_id)
        return self._sessions[conversation_id]

    def append(self, conversation_id: str, message: dict[str, Any]) -> None:
        """追加一条消息并执行滑动窗口裁剪。"""
        messages = self.get(conversation_id)
        messages.append(message)
        # 下限 4：至少容纳 system + 一轮问答，否则窗口会把有效上下文切掉
        limit = max(4, self.max_messages_per_session)
        if len(messages) > limit:
            del messages[: len(messages) - limit]

    def clear(self, conversation_id: str) -> None:
        """清空某会话记忆（「重新开始对话」）。"""
        self._sessions.pop(conversation_id, None)
        if conversation_id in self._order:
            self._order.remove(conversation_id)

    def active_sessions(self) -> int:
        """当前活跃会话数（供健康检查/监控）。"""
        return len(self._sessions)

    def _evict_if_exceeding_limit(self) -> None:
        """超出上限时按最后访问顺序淘汰最旧会话。"""
        while len(self._sessions) > self.max_sessions and self._order:
            oldest = self._order.pop(0)
            self._sessions.pop(oldest, None)


class ConsultantAssistant:
    """蜗牛学苑 AI 咨询助手（全能力：政策 + 工具 + 多轮记忆）。"""

    def __init__(
        self,
        retriever: HybridRetriever,
        appointment_tool: AppointmentTool,
        student_tool: StudentQueryTool,
        tool_tracker: ToolInvocationTracker,
        memory_registry: ConversationMemoryRegistry,
        chat_settings: ModelSettings | None = None,
    ) -> None:
        self.retriever = retriever
        self.appointment_tool = appointment_tool
        self.student_tool = student_tool
        self.tool_tracker = tool_tracker
        self.memory_registry = memory_registry
        self.chat_settings = chat_settings or settings.models
        self._tools = self._register_tools()

    def _register_tools(self) -> dict[str, ToolSpec]:
        """注册全部工具。"""
        specs: list[ToolSpec] = []
        for tool in (self.appointment_tool, self.student_tool):
            for definition in tool.definitions():
                name = definition["function"]["name"]
                specs.append(
                    ToolSpec(
                        name=name,
                        definition=definition,
                        handler=lambda n, c, a, _t=tool: _t.dispatch(n, c, a),
                    )
                )
        return {spec.name: spec for spec in specs}

    # ---------- 主流程 ----------

    def chat(self, conversation_id: str, question: str) -> str:
        """一轮对话。"""
        start = time.time()

        # ① 检索（片段只进本轮 prompt，不入记忆）
        contents = self.retriever.retrieve(question)
        context_block = self._build_context(contents)

        user_message = (
            f"参考资料：\n{context_block}\n\n学员问题：{question}"
            if contents
            else f"参考资料：\n（本次检索未召回任何政策片段）\n\n学员问题：{question}"
        )

        # ② 组装消息：系统提示 + 历史记忆 + 本轮用户消息
        messages: list[dict[str, Any]] = [{"role": "system", "content": ASSISTANT_SYSTEM_PROMPT}]
        messages.extend(self.memory_registry.get(conversation_id))
        messages.append({"role": "user", "content": user_message})

        # ③ 模型 + 工具循环
        answer = self._run_tool_loop(conversation_id, messages)

        # ④ 记忆只保存「用户问题 + 模型最终回答」——检索片段不入记忆
        self.memory_registry.append(conversation_id, {"role": "user", "content": question})
        self.memory_registry.append(
            conversation_id, {"role": "assistant", "content": answer}
        )

        logger.info(
            "对话完成: conversationId=%s, 耗时 %d ms",
            conversation_id,
            int((time.time() - start) * 1000),
        )
        return answer

    def _run_tool_loop(self, conversation_id: str, messages: list[dict[str, Any]]) -> str:
        """执行「模型 → 工具 → 模型」循环，直到模型不再请求工具。"""
        max_rounds = settings.max_tool_calling_round_trips
        tool_defs = [spec.definition for spec in self._tools.values()]

        for round_index in range(max_rounds):
            response = self._chat(messages, tool_defs)
            message = response.get("message") or {}
            tool_calls = message.get("tool_calls") or []

            if not tool_calls:
                return message.get("content") or ""

            messages.append(
                {
                    "role": "assistant",
                    "content": message.get("content") or "",
                    "tool_calls": tool_calls,
                }
            )

            for call in tool_calls:
                function = call.get("function") or {}
                name = function.get("name", "")
                raw_args = function.get("arguments") or "{}"
                call_id = call.get("id", "")
                self.tool_tracker.record(name)

                try:
                    args = json.loads(raw_args) if isinstance(raw_args, str) else dict(raw_args)
                except (ValueError, TypeError):
                    # 工具参数格式不对：把原因回喂模型，让它自我纠正
                    messages.append(
                        {
                            "role": "tool",
                            "tool_call_id": call_id,
                            "name": name,
                            "content": f"工具参数不是合法 JSON：{raw_args}。请重新以合法 JSON 传参。",
                        }
                    )
                    continue

                try:
                    result = self._invoke_tool(name, conversation_id, args)
                except Exception as exc:
                    # 业务校验失败：把可读原因回喂模型，让它向用户追问
                    logger.info("工具 %s 执行失败，回喂原因给模型: %s", name, exc)
                    result = f"工具执行失败：{exc}"
                messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": call_id,
                        "name": name,
                        "content": result,
                    }
                )

        # 达到轮数上限：强制收束，避免无限循环
        logger.warning("工具调用达到轮数上限 %d，强制收束", max_rounds)
        response = self._chat(messages, [])
        return (response.get("message") or {}).get("content") or ""

    def _invoke_tool(self, name: str, conversation_id: str, args: dict[str, Any]) -> str:
        """调用工具。"""
        spec = self._tools.get(name)
        if spec is None:
            raise ValueError(f"未知工具: {name}")
        logger.info("调用工具 %s: %s", name, {k: v for k, v in args.items() if k != "ai_summary"})
        return spec.handler(name, conversation_id, args)

    def _chat(self, messages: list[dict[str, Any]], tools: list[dict[str, Any]]) -> dict[str, Any]:
        """调用对话模型。"""
        url = self.chat_settings.chat_base_url.rstrip("/") + "/chat/completions"
        payload: dict[str, Any] = {
            "model": self.chat_settings.chat_model,
            "messages": messages,
            "temperature": self.chat_settings.chat_temperature,
            "max_tokens": 1024,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"

        with httpx.Client(timeout=self.chat_settings.request_timeout) as client:
            response = client.post(
                url,
                headers={"Authorization": f"Bearer {self.chat_settings.chat_api_key}"},
                json=payload,
            )
            response.raise_for_status()
            data = response.json()

        choices = data.get("choices") or []
        if not choices:
            return {"message": {"role": "assistant", "content": ""}}
        return choices[0]

    @staticmethod
    def _build_context(contents: list[Content]) -> str:
        """把检索片段拼成带编号的参考资料。"""
        blocks: list[str] = []
        for i, content in enumerate(contents, start=1):
            blocks.append(f"[{i}] {content.text.strip()}")
        return "\n\n".join(blocks)


__all__ = [
    "ASSISTANT_SYSTEM_PROMPT",
    "ConsultantAssistant",
    "ConversationMemoryRegistry",
    "ToolSpec",
]
