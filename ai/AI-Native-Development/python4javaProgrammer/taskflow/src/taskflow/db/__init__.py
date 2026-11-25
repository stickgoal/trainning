"""数据库包：整个应用访问数据库的**唯一入口**。

对外只暴露这里列出的名字，上层（仓储 / Service / 路由 / 脚本）都从这里 import：

    from taskflow.db import (
        session_maker,   # 全局会话工厂（注入给仓储用）
        open_session,    # 开一个会话块（脚本 / 后台任务用）
        get_session,     # FastAPI 依赖（路由里用）
        init_db,         # 启动时建表
        close_db,        # 关闭时释放连接池
        TaskTable,       # 表模型
    )

目录结构（多表友好）：

    db/
      __init__.py       ← 你在这里（统一出口）
      session.py        ← 引擎 / 会话工厂 / 建表 / 释放（“怎么连库”）
      tables/
        __init__.py     ← 聚合所有表（多表的关键，见该文件说明）
        task.py         ← tasks 表
        <新表>.py       ← 以后一张表一个模块

对应 Java：这一层相当于 `DataSource + EntityManagerFactory` 的配置类，
`tables/` 相当于 `entity/` 包（一张表一个实体类）。
"""
from taskflow.db.session import (
    close_db,
    engine,
    get_session,
    init_db,
    open_session,
    session_maker,
)
from taskflow.db.tables import TaskTable

__all__ = [
    "session_maker",
    "open_session",
    "get_session",
    "init_db",
    "close_db",
    "engine",
    "TaskTable",
]
