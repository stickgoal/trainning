"""工具调用副作用记录器 + 本轮工具调用追踪。

**副作用记录器（ToolCallRecorder）**

AI 工具（如创建预约单）会产生**模型看不见但业务上必须回传前端**的副作用：
预约单号。工具方法的返回值会进入模型上下文，但模型可能改写、漏写单号，
因此这里把结构化结果按会话单独留存，由接口层合并进响应（``sideEffects`` 字段）。

会话结果在读取后即清空（``drain``），避免同一单号被后续轮次重复展示。

**本轮工具调用追踪（ToolInvocationTracker）**

「本轮调用了哪些工具」是**单例级回调**，而 HTTP 请求是并发的，
因此用 ``contextvars.ContextVar`` 隔离每轮对话的工具调用记录，
避免把 A 请求的工具名混进 B 请求的响应。

⚠️ Java 版用 ``ThreadLocal`` 隔离；但本项目是 FastAPI（异步），
异步任务在同一线程内可能交错，``ThreadLocal`` 不够安全——
故用 ``ContextVar``（异步上下文天然隔离）。
"""

from __future__ import annotations

from collections import deque
from contextvars import ContextVar
from threading import Lock
from typing import Any

MAX_PER_CONVERSATION = 20
"""每个会话最多保留的工具副作用条数，防止模型异常循环调用导致内存膨胀。"""


class ToolCallRecorder:
    """工具调用副作用记录器。"""

    def __init__(self) -> None:
        self._store: dict[str, deque[dict[str, Any]]] = {}
        self._lock = Lock()

    def record(self, conversation_id: str | None, effect_type: str, payload: dict[str, Any]) -> None:
        """记录一条副作用。

        conversation_id：会话 ID
        effect_type：副作用类型，如 ``APPOINTMENT_CREATED``
        payload：结构化载荷，原样返回给前端
        """
        if not conversation_id:
            return
        with self._lock:
            deque_ = self._store.setdefault(conversation_id, deque(maxlen=MAX_PER_CONVERSATION))
            deque_.append({"type": effect_type, "data": payload})

    def drain(self, conversation_id: str | None) -> list[dict[str, Any]]:
        """读取并清空某会话的工具副作用。"""
        if not conversation_id:
            return []
        with self._lock:
            deque_ = self._store.pop(conversation_id, None)
        return list(deque_) if deque_ else []

    def clear(self, conversation_id: str | None) -> None:
        """清理某会话记录（会话结束时调用）。"""
        if not conversation_id:
            return
        with self._lock:
            self._store.pop(conversation_id, None)

    def active_conversations(self) -> int:
        """当前持有副作用记录的会话数（供监控）。"""
        with self._lock:
            return len(self._store)


class ToolInvocationTracker:
    """本轮工具调用追踪。"""

    def __init__(self) -> None:
        self._current: ContextVar[list[str] | None] = ContextVar(
            "tool_invocation_tracker", default=None
        )

    def begin(self) -> None:
        """开始新一轮记录（重复调用会覆盖上一轮残留）。"""
        self._current.set([])

    def record(self, tool_name: str) -> None:
        """记录一次工具调用。"""
        current = self._current.get()
        if current is None:
            return
        # 同一工具在同一轮内可能被重试式调用多次，去重后记录
        if tool_name not in current:
            current.append(tool_name)

    def drain(self) -> list[str]:
        """读取并清空本轮记录。"""
        current = self._current.get()
        self._current.set(None)
        return list(current) if current else []


__all__ = ["MAX_PER_CONVERSATION", "ToolCallRecorder", "ToolInvocationTracker"]
