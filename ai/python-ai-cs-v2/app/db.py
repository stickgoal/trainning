"""Async database layer (SQLModel + aiosqlite).

Replaces the old ``engine.py`` + ``seed.py`` split: a single module owns the
engine, the session factory, table creation and optional demo seeding.
Business rows (students / appointments / knowledge-doc metadata) all live in
the one SQLite file alongside the vector + FTS5 tables added in the RAG layer.
"""
from __future__ import annotations

from pathlib import Path

from sqlalchemy.ext.asyncio import (
    AsyncSession,
    async_sessionmaker,
    create_async_engine,
)
from sqlmodel import SQLModel, select

from .config import settings

# Make sure the directory exists before the engine opens the file.
settings.data_dir.mkdir(parents=True, exist_ok=True)
if not str(settings.storage_dir).startswith(str(settings.data_dir)):
    settings.storage_dir.mkdir(parents=True, exist_ok=True)

DATABASE_URL = f"sqlite+aiosqlite:///{settings.db_path}"

engine = create_async_engine(DATABASE_URL, echo=False)
async_session = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)


async def init_db() -> None:
    """Create all tables (idempotent). Import models so they register."""
    from . import models  # noqa: F401

    async with engine.begin() as conn:
        await conn.run_sync(SQLModel.metadata.create_all)


async def get_session() -> AsyncSession:
    """FastAPI dependency yielding an async session."""
    async with async_session() as session:
        yield session


async def seed_demo_data() -> None:
    """Idempotent demo data so local dev has something to query.

    Only inserts rows that are missing (keyed by primary key), so it is safe
    to call on every startup when ``seed_demo`` is enabled.
    """
    from .models import StudentProfile

    demo_students = [
        StudentProfile(
            student_id="WNCQJ133",
            name="余佳壕",
            campus="重庆",
            enrolled_course="Java 全栈",
            phone="13800000000",
            total_hours=120,
            completed_hours=80,
            current_phase="框架进阶",
            notes="国庆编码作业 mall133 进行中",
        ),
        StudentProfile(
            student_id="WNCQJ088",
            name="李雷",
            campus="重庆",
            enrolled_course="Python 数据分析",
            phone="13900000000",
            total_hours=60,
            completed_hours=30,
            current_phase="基础语法",
            notes="",
        ),
    ]

    async with async_session() as session:
        for stu in demo_students:
            existing = await session.exec(
                select(StudentProfile).where(StudentProfile.student_id == stu.student_id)
            )
            if existing.first() is None:
                session.add(stu)
        await session.commit()
