"""服务启动入口。

用法：

    # 开发模式（自动重载）
    python -m src.main --reload

    # 生产模式
    python -m src.main

    # 指定端口
    python -m src.main --port 8082
"""

from __future__ import annotations

import argparse

import uvicorn

from src.core.config import settings


def main() -> None:
    """解析参数并启动服务。"""
    parser = argparse.ArgumentParser(description="蜗牛学苑 AI 咨询助手（Python 版）")
    parser.add_argument("--host", default=settings.host, help="监听地址")
    parser.add_argument("--port", type=int, default=settings.port, help="监听端口")
    parser.add_argument("--reload", action="store_true", help="开发模式：文件变更自动重载")
    parser.add_argument("--log-level", default="info", help="日志级别")
    args = parser.parse_args()

    print("=" * 60)
    print(f"  {settings.app_name} v{settings.app_version}")
    print(f"  对话模型: {settings.models.chat_model} ({'已配置' if settings.chat_ready else '未配置'})")
    print(f"  嵌入模型: {settings.models.embedding_model} ({'已配置' if settings.embedding_ready else '未配置'})")
    print(f"  向量库  : {settings.redis.host}:{settings.redis.port} / {settings.redis.index_name}")
    print(f"  文档存储: {settings.storage.dir}")
    print(f"  服务地址: http://{args.host}:{args.port}")
    print("=" * 60)

    uvicorn.run(
        "src.api.app:app",
        host=args.host,
        port=args.port,
        reload=args.reload,
        log_level=args.log_level,
    )


if __name__ == "__main__":
    main()
