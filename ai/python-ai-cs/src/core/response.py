"""统一 API 响应结构与全局异常处理。

响应结构与 Java 版完全一致（前端可直接复用）：
    {"code": 200, "message": "success", "data": {...}, "timestamp": 1699999999999}

前端约定：`code !== 200` 一律按失败处理并展示 message。
"""

from __future__ import annotations

import time
from typing import Any, Generic, TypeVar

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

T = TypeVar("T")


class ApiResponse(BaseModel, Generic[T]):
    """统一 API 响应结构。"""

    code: int = Field(default=200, description="业务状态码：200 成功，4xx 客户端错误，5xx 服务端错误")
    message: str = Field(default="success", description="提示信息")
    data: T | None = Field(default=None, description="业务数据")
    timestamp: int = Field(default_factory=lambda: int(time.time() * 1000), description="服务端时间戳（毫秒）")

    @classmethod
    def ok(cls, data: Any = None, message: str = "success") -> "ApiResponse[T]":
        """成功响应。"""
        return cls(code=200, message=message, data=data, timestamp=int(time.time() * 1000))

    @classmethod
    def fail(cls, code: int, message: str) -> "ApiResponse[Any]":
        """失败响应。"""
        return cls(code=code, message=message, data=None, timestamp=int(time.time() * 1000))


class BusinessError(Exception):
    """业务规则异常基类（对应 Java 侧 IllegalArgumentException / IllegalStateException）。"""

    status_code = 400

    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.message = message


class InvalidArgumentError(BusinessError):
    """参数校验 / 业务规则错误 → 400。"""

    status_code = 400


class StateConflictError(BusinessError):
    """业务状态冲突（如预约单已取消后再次操作）→ 409。"""

    status_code = 409


class NotFoundError(BusinessError):
    """资源不存在 → 404。"""

    status_code = 404


class ServiceUnavailableError(BusinessError):
    """依赖未就绪（如模型 Key 未配置）→ 503。"""

    status_code = 503


def register_exception_handlers(app: FastAPI) -> None:
    """注册全局异常处理：统一转换为 ApiResponse，避免向前端泄露堆栈细节。"""

    @app.exception_handler(BusinessError)
    async def _handle_business(request: Request, exc: BusinessError) -> JSONResponse:
        return JSONResponse(
            status_code=200,
            content=ApiResponse.fail(exc.status_code, exc.message).model_dump(),
        )

    @app.exception_handler(RequestValidationError)
    async def _handle_validation(request: Request, exc: RequestValidationError) -> JSONResponse:
        """请求体校验失败 → 400，取第一条错误的人话说明。"""
        detail = "请求参数不合法"
        if exc.errors():
            first = exc.errors()[0]
            loc = ".".join(str(x) for x in first.get("loc", []) if x != "body")
            detail = f"{loc}: {first.get('msg', '参数不合法')}" if loc else str(first.get("msg", detail))
        return JSONResponse(
            status_code=200,
            content=ApiResponse.fail(400, detail).model_dump(),
        )

    @app.exception_handler(Exception)
    async def _handle_unexpected(request: Request, exc: Exception) -> JSONResponse:
        """兜底 → 500，记录堆栈但不返回给客户端。"""
        from src.core.logging import get_logger

        get_logger("api").error("服务端异常: %s", exc, exc_info=True)
        return JSONResponse(
            status_code=200,
            content=ApiResponse.fail(500, "服务内部错误，请稍后重试").model_dump(),
        )


__all__ = [
    "ApiResponse",
    "BusinessError",
    "InvalidArgumentError",
    "StateConflictError",
    "NotFoundError",
    "ServiceUnavailableError",
    "register_exception_handlers",
]
