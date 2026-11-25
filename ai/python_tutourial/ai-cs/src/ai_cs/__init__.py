from fastapi import FastAPI
from fastapi.concurrency import asynccontextmanager
from ai_cs.api.routes.health import router as health_router
from ai_cs.api.routes.chat_api import router as chat_router
from ai_cs.agent.build_agent import build_agent

import os
def main() -> None:
    """创建 FastAPI 应用实例。"""
    @asynccontextmanager
    async def lifespan(app: FastAPI):
        # 启动时创建 Agent
        agent = build_agent([])
        print(agent)
        app.state.agent = agent
        yield
        # 关闭时的清理逻辑
    app = FastAPI(title="AI-CS", lifespan=lifespan,version="0.1.0")


    app.include_router(health_router)
    app.include_router(chat_router)
    return app


app = main()