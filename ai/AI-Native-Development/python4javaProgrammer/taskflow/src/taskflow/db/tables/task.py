"""任务表模型（tasks）。

对应 Java：JPA 的 @Entity / @Table 类。

这是"存储层真正的表结构"，和 models/task.py 里的 TaskRecord（Pydantic 实体）是两回事：
- TaskRecord  是 API 内部用的"领域对象"，承载校验和业务语义；
- TaskTable   是"数据库行"的映射，字段类型必须能被 SQLAlchemy 翻译成列。

二者字段一一对应，通过 repositories/sqlmodel_repo.py 里的互转函数转换。

为什么不直接让 TaskRecord 继承 SQLModel？
因为 TaskRecord 是 Pydantic 模型，已经定义了校验/派生逻辑/枚举，
让它同时承担"数据库映射"会污染领域层。分层保持干净：领域对象 ≠ 表对象。

对应 Java：你通常会有一份 TaskEntity（JPA）和一份 Task（领域），中间靠 MapStruct 转换。

命名约定：一张表一个模块（task.py → tasks 表），类名 = 表名 + Table 后缀。
新增表请看同目录的 __init__.py（聚合点）。
"""
from datetime import date, datetime

from sqlalchemy import JSON, Column
from sqlmodel import Field, SQLModel

from taskflow.models.task import TaskPriority, TaskStatus


class TaskTable(SQLModel, table=True):
    """tasks 表（MySQL）。

    字段说明（重点看几个"不能直接映射"的）：
    - id           主键，字符串（沿用内存版 uuid 短串，便于 URL 展示）。
    - priority/status  是 str 枚举：SQLModel 映射成 MySQL 的 ENUM 列，存枚举名
                  （TODO / IN_PROGRESS / ...，见下方"为什么是枚举名"）。
    - tags         是 list[str]：SQLModel 没有原生的"列表列"，必须显式指定
                  sa_column=Column(JSON)，让 MySQL 用 JSON 类型存。
    - due_date/created_at/updated_at/completed_at  日期时间，直接用 date / datetime。

    两个 MySQL 专属的坑（SQLite 上都不会暴露）：
    1. 字符串列必须有长度：模型里没写 max_length 的 str 字段，SQLModel 会兜底成
       VARCHAR(255)（AutoString）。而 description 在 Pydantic 里允许 2000 字，
       所以这里必须显式 max_length=2000，否则长描述会被 MySQL 截断/报 1406。
    2. __table_args__ 里声明 utf8mb4：建表时就定好字符集，
       否则会用库的默认字符集，中文索引/排序行为不可控。

    为什么枚举存"枚举名"而不是"值"？
    SQLAlchemy 的 Enum 默认持久化 enum 的 name（TODO）而不是 value（todo）。
    读写都由 ORM 转换，领域层拿到的仍是 TaskStatus 枚举，所以业务无感；
    只有写裸 SQL 时才需要注意：WHERE status = 'TODO'（大写）。
    """

    __tablename__ = "tasks"
    __table_args__ = {"mysql_charset": "utf8mb4", "mysql_collate": "utf8mb4_unicode_ci"}

    id: str = Field(primary_key=True, max_length=12, description="任务ID（主键）")
    title: str = Field(max_length=200, description="任务标题")
    description: str | None = Field(default=None, max_length=2000, description="任务描述")

    priority: TaskPriority = Field(
        default=TaskPriority.MEDIUM,
        max_length=10,
        description="优先级（MySQL ENUM，存枚举名）",
    )
    assignee: str | None = Field(default=None, max_length=50, description="负责人用户名")

    # list[str] → MySQL JSON 列。default_factory=list 保证构造时不为 None。
    tags: list[str] = Field(
        default_factory=list,
        sa_column=Column(JSON),
        description="标签（MySQL JSON 类型存储）",
    )

    due_date: date | None = Field(default=None, description="截止日期 YYYY-MM-DD")

    status: TaskStatus = Field(
        default=TaskStatus.TODO,
        max_length=12,
        description="状态（MySQL ENUM，存枚举名）",
    )
    created_at: datetime = Field(description="创建时间")
    updated_at: datetime = Field(description="更新时间")
    completed_at: datetime | None = Field(default=None, description="完成时间")
