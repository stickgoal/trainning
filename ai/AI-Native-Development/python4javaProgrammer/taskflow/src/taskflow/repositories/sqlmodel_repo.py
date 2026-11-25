"""SQLModel 仓储实现：把任务落到数据库。

对应 Java：interface TaskRepository 的 @Repository 实现类（用 JPA / MyBatis 持久化）。

这里实现了 repositories/task_repo.py 里的 TaskRepository Protocol，
所以 Service 层的代码（TaskService）一行都不用改——换存储 = 换一个实现类。

设计要点：
1. 数据库会话由 SessionMaker 提供：每个方法内 `async with SessionMaker() as session`
   自己开一个短事务。这样本类可以像内存版一样做成"应用级单例"，缓存进 app.state。
   （更"正统"的做法是让会话随请求生命周期走，见 api/deps.py 里的 get_session；
    本项目为保持和内存版一致的简单结构，采用每操作一会话的方式。）
2. TaskRecord（Pydantic 领域对象）↔ TaskTable（SQLModel 表对象）的互转在文件尾部。
3. search() 里 status/priority/assignee/keyword/overdue 下推到 SQL（WHERE），
   而 tag 过滤和排序/分页在 Python 里做——因为 JSON 列的"包含"查询跨方言写法不同，
   且数据集不大，这样最稳、最好讲。生产环境应把排序和分页也下推到 SQL。
"""
from typing import Optional

from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from taskflow.models.task import (
    TaskPriority,
    TaskQuery,
    TaskRecord,
    TaskStatus,
)
from taskflow.db.tables import TaskTable
from taskflow.repositories.task_repo import TaskRepository, _PRIORITY_ORDER


def _record_to_table(record: TaskRecord) -> TaskTable:
    """领域对象 → 表对象。"""
    return TaskTable(
        id=record.id,
        title=record.title,
        description=record.description,
        priority=record.priority,
        assignee=record.assignee,
        tags=list(record.tags),
        due_date=record.due_date,
        status=record.status,
        created_at=record.created_at,
        updated_at=record.updated_at,
        completed_at=record.completed_at,
    )


def _table_to_record(table: TaskTable) -> TaskRecord:
    """表对象 → 领域对象。

    table.priority / table.status 读出来可能是 str（String 列）也可能是枚举，
    统一用 TaskPriority(...) / TaskStatus(...) 包一层，保证拿到的是枚举实例。
    """
    return TaskRecord(
        id=table.id,
        title=table.title,
        description=table.description,
        priority=TaskPriority(table.priority),
        assignee=table.assignee,
        tags=list(table.tags or []),
        due_date=table.due_date,
        status=TaskStatus(table.status),
        created_at=table.created_at,
        updated_at=table.updated_at,
        completed_at=table.completed_at,
    )


def _sort_key(record: TaskRecord, sort_by: str) -> tuple[int, object]:
    """排序键：None 永远排最后（和内存版逻辑一致）。

    优先级按 "LOW<MEDIUM<HIGH<URGENT" 的权重排，而不是字母序。
    """
    if sort_by == "priority":
        return (0, _PRIORITY_ORDER[record.priority])
    raw = getattr(record, sort_by, None)
    if raw is None:
        return (1, "")
    return (0, raw)


class SQLModelTaskRepository:
    """基于 SQLModel 的仓储实现。"""

    def __init__(self, session_maker: async_sessionmaker[AsyncSession]) -> None:
        self._maker = session_maker

    # ---------------- 写操作 ----------------

    async def add(self, task: TaskRecord) -> TaskRecord:
        async with self._maker() as session:
            # 先查重，保持与内存版一致的语义：重复 id 抛 ValueError
            existing: TaskTable | None = (
                await session.execute(select(TaskTable).where(TaskTable.id == task.id))
            ).scalar_one_or_none()
            if existing is not None:
                raise ValueError(f"任务已存在: {task.id}")
            table = _record_to_table(task)
            session.add(instance=table)
            await session.commit()
            await session.refresh(table)
            return _table_to_record(table)

    async def update(self, task: TaskRecord) -> TaskRecord:
        async with self._maker() as session:
            table = (
                await session.execute(select(TaskTable).where(TaskTable.id == task.id))
            ).scalar_one_or_none()
            if table is None:
                raise KeyError(task.id)
            # 整体替换：把领域对象所有字段写回表对象（SQLModel 会顺带做校验）
            for key, value in task.model_dump().items():
                setattr(table, key, value)
            await session.commit()
            await session.refresh(table)
            return _table_to_record(table)

    async def delete(self, task_id: str) -> bool:
        async with self._maker() as session:
            table = (
                await session.execute(select(TaskTable).where(TaskTable.id == task_id))
            ).scalar_one_or_none()
            if table is None:
                return False
            await session.delete(table)
            await session.commit()
            return True

    # ---------------- 读操作 ----------------

    async def get(self, task_id: str) -> Optional[TaskRecord]:
        async with self._maker() as session:
            table = (
                await session.execute(select(TaskTable).where(TaskTable.id == task_id))
            ).scalar_one_or_none()
            return _table_to_record(table) if table is not None else None

    async def list_all(self) -> list[TaskRecord]:
        async with self._maker() as session:
            rows = (await session.execute(select(TaskTable))).scalars().all()
            return [_table_to_record(r) for r in rows]

    async def search(self, query: TaskQuery) -> tuple[list[TaskRecord], int]:
        """条件查询 + 分页。

        能下推到 SQL 的（精确匹配 / 模糊搜索 / 逾期）先过滤，
        tag 过滤和排序/分页在 Python 里做（见文件头注释）。
        """
        async with self._maker() as session:
            stmt = select(TaskTable)
            if query.status is not None:
                # 传枚举成员本身（而不是 .value）：MySQL 的 ENUM 列存的是枚举名，
                # 交给 SQLAlchemy 去做"成员 → 库里存的值"的映射，写死字符串容易对不上。
                stmt = stmt.where(TaskTable.status == query.status)
            if query.priority is not None:
                stmt = stmt.where(TaskTable.priority == query.priority)
            if query.assignee is not None:
                stmt = stmt.where(TaskTable.assignee == query.assignee)
            if query.keyword is not None:
                kw = f"%{query.keyword}%"
                stmt = stmt.where(
                    or_(
                        TaskTable.title.ilike(kw),
                        TaskTable.description.ilike(kw),
                    )
                )
            if query.overdue_before is not None:
                # 截止日期早于"今天"且不为空（与内存版 _matches 语义一致）
                stmt = stmt.where(TaskTable.due_date < query.overdue_before)

            rows = (await session.execute(stmt)).scalars().all()
            records = [_table_to_record(r) for r in rows]

        # tag：JSON 列，跨方言写法不同，统一在 Python 里过滤
        if query.tag is not None:
            records = [r for r in records if query.tag in r.tags]

        # 排序（None 排最后）
        records.sort(key=lambda r: _sort_key(r, query.sort_by), reverse=query.desc)

        total = len(records)
        start = (query.page - 1) * query.page_size
        end = start + query.page_size
        return records[start:end], total

