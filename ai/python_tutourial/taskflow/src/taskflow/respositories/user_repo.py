from datetime import datetime

from sqlmodel import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from taskflow.core.logger import logger
from taskflow.models.user import UserForm
from taskflow.models.user_table import UserTable


class UserRepository:
    def __init__(self, session_maker: async_sessionmaker[AsyncSession]) -> None:
        self._maker = session_maker

    async def is_user_exists(self, username: str) -> bool:
        async with self._maker() as session:
            result = await session.execute(
                select(UserTable).where(UserTable.username == username)
            )
            user = result.scalar_one_or_none()
        logger.info(f"检查用户是否存在: {username}, 结果: {user is not None}")
        return user is not None

    async def create_user(self, user: UserForm) -> None:
        user_table = record_to_table(user)

        if await self.is_user_exists(user_table.username):
            logger.warning(f"用户已存在: {user_table.username}")
            raise ValueError("用户已存在")

        async with self._maker() as session:
            session.add(user_table)
            await session.commit()
            logger.info("创建新用户成功！")

    async def get_user_by_username(self, username: str):
        async with self._maker() as session:
            result = await session.execute(
                select(UserTable).where(UserTable.username == username)
            )
            return result.scalar_one_or_none()


def record_to_table(record: UserForm) -> UserTable:
    if record is None:
        return None
    return UserTable(
        username=record.username,
        password=record.password,
        created_at=datetime.now(),
        updated_at=datetime.now(),
    )