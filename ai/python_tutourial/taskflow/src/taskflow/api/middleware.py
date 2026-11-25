import time
from typing import Any, MutableMapping
from uuid import uuid4

from loguru import logger
from starlette.datastructures import MutableHeaders

from starlette.types import ASGIApp, Receive, Scope, Send

class RequestContextMiddleware:
    """请求上下文中间件：生成 request_id、统计耗时、写访问日志、回写响应头。

    这是**纯 ASGI 中间件**（直接实现 `__call__(scope, receive, send)`），
    没有继承 BaseHTTPMiddleware。

    为什么？BaseHTTPMiddleware 会把响应体先收进内存再转发，
    StreamingResponse / SSE 就"流"不起来了（客户端会等到结束才收到数据）。
    本项目有 SSE 导出接口，所以这个中间件必须写成纯 ASGI。
    """

    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            # websocket / lifespan 等非 HTTP 请求直接放行
            await self.app(scope, receive, send)
            return

        request_id = uuid4().hex[:12]
        started = time.perf_counter()
        status_holder: dict[str, int] = {"status": 500}

        async def send_wrapper(message: MutableMapping[str, Any]) -> None:
            # 抓住 http.response.start 这一帧，就能拿到状态码并往响应头里塞东西
            if message["type"] == "http.response.start":
                status_holder["status"] = message["status"]
                headers = MutableHeaders(scope=message)
                headers.append("X-Request-ID", request_id)
            await send(message)

        try:
            await self.app(scope, receive, send_wrapper)
        finally:
            elapsed_ms = (time.perf_counter() - started) * 1000
            logger.info(
                f"{scope['method']} {scope['path']} → {status_holder['status']} "
                f"({elapsed_ms:.1f}ms) rid={request_id}"
            )