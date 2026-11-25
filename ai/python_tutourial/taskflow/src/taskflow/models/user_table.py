"""
用户表模型

"""
from datetime import  datetime

from sqlmodel import SQLModel, Field

class UserTable(SQLModel, table=True):
    # 这种内置的__tablename__和__table_args__是SQLModel的特性，用于指定表名和表的参数
    __tablename__ = "user"
    __table_args__ = {"mysql_charset": "utf8mb4", "mysql_collate": "utf8mb4_unicode_ci"}

    user_id: int | None = Field(default=None, primary_key=True)
    username: str = Field(max_length=100,min_length=6,index=True, unique=True)
    password: str = Field(max_length=256,min_length=6,default=None)
    created_at: datetime | None = Field(default=None)
    updated_at: datetime | None = Field(default=None)
