from fastapi import FastAPI
from taskflow.api.routes import chat_api, user_api
from taskflow.core.logger import logger
from taskflow.respositories.session import init_db, session_maker
from taskflow.respositories.user_repo import UserRepository
from taskflow.respositories.user_repo import UserRepository
from taskflow.services.user_service import UserService
from contextlib import asynccontextmanager
from taskflow.api.middleware import RequestContextMiddleware
from fastapi.middleware.cors import CORSMiddleware


def create_app() -> FastAPI:
    """
    创建FastAPI应用实例
    :return: FastAPI应用实例
    """
   

   

    # 生命周期管理，用于在应用启动前后执行某些操作，类似于生命周期钩子或者AOP的环绕通知的实现
    @asynccontextmanager
    async def lifespan(app: FastAPI):
        # 应用启动前执行的操作
        logger.info("应用启动中...")
        # 应用实例的有状态的单例加入到全局变量中，方便在其他地方使用
        await init_db()  # 建表（首次运行才真正创建）
        app.state.repository = UserRepository(session_maker=session_maker())
            
        yield
        # 应用关闭后执行的操作
        logger.info("应用关闭中...")

    # 创建FastAPI应用实例
    app = FastAPI(
        title="TaskFlow 任务管理项目",
        lifespan=lifespan, #生命周期处理挂载
    )

     # ===== 中间件 =====
    # ⚠️ 执行顺序与注册顺序相反：最后添加的在最外层，最先接触请求。
    #    实际顺序：CORS → RequestContext → RateLimit → 路由
 
    app.add_middleware(RequestContextMiddleware)
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],   # 生产环境必须写具体域名
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )


    # 加入路由
    app.include_router(user_api.router)
    app.include_router(chat_api.router)


    return app


app = create_app()