"""数据库会话层：引擎、会话工厂、建表、释放。

对应 Java：DataSource + EntityManagerFactory + TransactionTemplate。

== 这是"全局使用数据库"的唯一入口 ==

模块级单例：整个进程共用**一个**引擎（一套连接池）和**一个**会话工厂。
要访问数据库，从这里拿，别自己 create_engine：

    # 1) FastAPI 路由里（推荐）：靠依赖注入，随请求自动开/关会话
    from taskflow.api.deps import SessionDep
    async def route(session: SessionDep): ...

    # 2) 请求之外的场景（脚本、后台任务、命令行）：开一个会话块
    from taskflow.db import open_session
    async with open_session() as session:
        ...  # 退出时自动关闭

    # 3) 需要把"会话工厂"注入给别人时（例如仓储构造函数）
    from taskflow.db import session_maker
    repo = SomeRepository(session_maker())

多表场景：所有表模型集中在 taskflow/db/tables/ 下，本模块 import 它，
保证 create_all 时 metadata 里已注册全部表（详见 tables/__init__.py）。

为什么用"异步"引擎？
Service / 仓储的方法都是 async，异步引擎才能真并发。
默认库是 MySQL，异步驱动 aiomysql（URL 用 mysql+aiomysql://）；
不想装 MySQL 时换成 sqlite+aiosqlite:///./taskflow.db 即可——同一套代码。

MySQL 比 SQLite 多三件事要处理（这也是"换数据库"真正的成本）：
1. 字符集：连接必须声明 utf8mb4，否则中文/emoji 会变问号或报 1366；
2. 连接池：MySQL 有 wait_timeout（默认 8 小时），空闲连接会被服务端单方面踢掉，
   所以必须开 pool_pre_ping（用之前先探活）+ pool_recycle（定期回收重建）；
3. 事件循环：异步连接池里的连接归属于创建它的那个事件循环，
   应用关闭时要 dispose() 掉，否则下次启动（或测试里换个 loop）会拿到"别人的连接"。
"""
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Any

from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import (
    AsyncEngine,
    AsyncSession,
    async_sessionmaker,
    create_async_engine,
)
from sqlmodel import SQLModel

# 副作用导入：触发所有表模块被 import，从而注册进 SQLModel.metadata。
# 没有这一行，create_all() 会漏建表（见 tables/__init__.py 的说明）。
import taskflow.db.tables  # noqa: F401
from taskflow.core.settings import Settings, get_settings


def _build_engine(settings: Settings) -> AsyncEngine:
    """根据连接串创建异步引擎，并按数据库类型套用各自的参数。"""
    url = make_url(settings.database_url)

    # 两种库都适用的通用参数。
    # pool_pre_ping：取连接前先发一条极轻量的探活语句，
    # 拿到的就一定还活着（MySQL 隔夜被踢掉的场景靠它兜底）。
    options: dict[str, Any] = {
        "future": True,
        "echo": settings.database_echo,
        "pool_pre_ping": True,
    }

    if url.get_backend_name() == "sqlite":
        # sqlite 需要 check_same_thread=False（否则多线程/异步下会报"同线程"错误）。
        options["connect_args"] = {"check_same_thread": False}
    else:
        # MySQL：显式给连接池规模 + 回收周期。
        # charset 只在 URL 里没写时才补，避免和连接串里的 ?charset=utf8mb4 重复传参。
        options.update(
            pool_size=settings.database_pool_size,
            max_overflow=settings.database_max_overflow,
            pool_recycle=settings.database_pool_recycle_seconds,
            connect_args={} if "charset" in url.query else {"charset": "utf8mb4"},
        )

    return create_async_engine(url, **options)


_settings = get_settings()

# 模块级单例（对应 Java 的 Bean 单例）。
# ⚠️ 只有"启用数据库"时才创建：database_url 是 "memory" 这个哨兵值时，
#    就退回纯内存仓储，此时不建引擎——否则 make_url("memory") 会直接抛
#    ArgumentError，应用连启动都过不去。
engine: AsyncEngine | None = None
_SessionMaker: async_sessionmaker[AsyncSession] | None = None

if _settings.use_database:
    engine = _build_engine(_settings)
    _SessionMaker = async_sessionmaker(engine, expire_on_commit=False, class_=AsyncSession)


def session_maker() -> async_sessionmaker[AsyncSession]:
    """取全局会话工厂（单例）。

    给"需要注入会话工厂"的地方用，例如仓储的构造函数。
    未启用数据库时抛错——那种情况下根本不该走到要会话的代码。
    """
    if _SessionMaker is None:
        raise RuntimeError(
            "数据库未启用（TASKFLOW_DATABASE_URL=memory），没有会话可用；"
            "内存模式下请不要访问数据库仓储。"
        )
    return _SessionMaker


async def init_db() -> None:
    """建表。开发期用 create_all；生产环境请用 Alembic 做迁移，别用这个。"""
    if engine is None:
        return
    async with engine.begin() as conn:
        await conn.run_sync(SQLModel.metadata.create_all)


async def close_db() -> None:
    """释放连接池。

    异步连接池里的连接绑定在"创建它的那个事件循环"上：
    不 dispose 的话，进程内再次启动应用（典型场景：pytest 里每建一个 TestClient
    就换一个事件循环）会复用旧连接，报 'NoneType' object has no attribute 'send'。
    生产环境同理——优雅关闭就该把连接还回去。
    """
    if engine is not None:
        await engine.dispose()


async def get_session() -> AsyncIterator[AsyncSession]:
    """FastAPI 依赖：每个请求一个会话，用完自动关闭。

    对应 Java：@Transactional 里的 EntityManager，方法结束自动释放。
    """
    async with session_maker()() as session:
        yield session


@asynccontextmanager
async def open_session() -> AsyncIterator[AsyncSession]:
    """请求之外的场景用（脚本、后台任务）。

        from taskflow.db import open_session
        async with open_session() as session:
            ...
    """
    async with session_maker()() as session:
        yield session
