"""业务数据层：SQLAlchemy 2.0 模型与引擎。

对应 Java 侧的 MyBatis-Plus 实体 + Mapper，但用 SQLAlchemy 的声明式模型表达：
- student_learning_profile：学生学习情况档案（自助查询数据源）
- appointment：咨询 / 上门预约单
- knowledge_document：知识文档接入登记

数据库默认 SQLite（零依赖、免安装），URL 可改为 MySQL：
    mysql+pymysql://ragapp:ragapp123@localhost:3306/rag_app

⚠️ 迁移 MinIO / MySQL 时只改引擎与连接串，模型与查询层零改动。
"""

from __future__ import annotations

from datetime import date, datetime
from decimal import Decimal
from typing import Iterator

from sqlalchemy import (
    Date,
    DateTime,
    ForeignKey,
    Integer,
    Numeric,
    String,
    Text,
    create_engine,
    func,
)
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker

from src.core.config import settings

_engine = create_engine(
    settings.database.url,
    echo=settings.database.echo,
    future=True,
    connect_args={"check_same_thread": False} if settings.database.url.startswith("sqlite") else {},
)

SessionLocal = sessionmaker(bind=_engine, autoflush=False, expire_on_commit=False, future=True)


class Base(DeclarativeBase):
    """所有 ORM 模型的基类。"""


class StudentLearningProfile(Base):
    """学生学习情况档案（对应 student_learning_profile 表）。

    手机号仅存后 4 位（phone_tail），作为 AI 自助查询的身份校验凭证，
    避免明文存储个人信息。
    """

    __tablename__ = "student_learning_profile"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    student_no: Mapped[str] = mapped_column(String(32), unique=True, nullable=False, index=True)
    name: Mapped[str] = mapped_column(String(64), nullable=False)
    phone_tail: Mapped[str] = mapped_column(String(8), nullable=False)
    class_name: Mapped[str | None] = mapped_column(String(128))
    course: Mapped[str | None] = mapped_column(String(128))
    campus: Mapped[str | None] = mapped_column(String(64))
    enroll_date: Mapped[date | None] = mapped_column(Date)
    status: Mapped[str] = mapped_column(String(32), nullable=False, default="ACTIVE")
    attendance_rate: Mapped[Decimal | None] = mapped_column(Numeric(5, 2))
    homework_completion_rate: Mapped[Decimal | None] = mapped_column(Numeric(5, 2))
    latest_score: Mapped[Decimal | None] = mapped_column(Numeric(5, 2))
    latest_exam: Mapped[str | None] = mapped_column(String(128))
    project_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    job_status: Mapped[str | None] = mapped_column(String(32))
    counselor: Mapped[str | None] = mapped_column(String(64))
    remark: Mapped[str | None] = mapped_column(String(1000))
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now(), onupdate=func.now())


class Appointment(Base):
    """咨询 / 上门预约单（对应 appointment 表）。

    状态流转：PENDING（待确认）→ CONFIRMED（已确认）→ COMPLETED（已完成），
    任意未完成态可 CANCELLED。
    """

    __tablename__ = "appointment"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    ticket_no: Mapped[str] = mapped_column(String(32), unique=True, nullable=False, index=True)
    appt_type: Mapped[str] = mapped_column(String(16), nullable=False)
    channel: Mapped[str] = mapped_column(String(16), nullable=False, default="AI")
    student_no: Mapped[str | None] = mapped_column(String(32), index=True)
    contact_name: Mapped[str] = mapped_column(String(64), nullable=False)
    contact_phone: Mapped[str] = mapped_column(String(32), nullable=False)
    visit_date: Mapped[date | None] = mapped_column(Date)
    time_slot: Mapped[str | None] = mapped_column(String(32))
    address: Mapped[str | None] = mapped_column(String(500))
    topic: Mapped[str] = mapped_column(String(256), nullable=False)
    ai_summary: Mapped[str | None] = mapped_column(Text)
    status: Mapped[str] = mapped_column(String(32), nullable=False, default="PENDING")
    operator: Mapped[str | None] = mapped_column(String(64))
    remark: Mapped[str | None] = mapped_column(String(500))
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now(), onupdate=func.now())


class KnowledgeDocument(Base):
    """知识文档登记表（对应 knowledge_document 表）。

    记录每份政策文档的入库状态，内容哈希用于变更检测：
    文件内容未变化时，重新入库可跳过重复嵌入调用（节省 embedding 成本）。
    """

    __tablename__ = "knowledge_document"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    doc_key: Mapped[str] = mapped_column(String(128), unique=True, nullable=False, index=True)
    title: Mapped[str] = mapped_column(String(256), nullable=False)
    category: Mapped[str | None] = mapped_column(String(64))
    version: Mapped[str | None] = mapped_column(String(32))
    source_path: Mapped[str] = mapped_column(String(500), nullable=False)
    file_hash: Mapped[str] = mapped_column(String(64), nullable=False)
    chunk_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    ingested_at: Mapped[datetime | None] = mapped_column(DateTime)
    status: Mapped[str] = mapped_column(String(32), nullable=False, default="ACTIVE")
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())
    updated_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now(), onupdate=func.now())


class EvalCase(Base):
    """测评数据集用例（对应 eval_case 表）。"""

    __tablename__ = "eval_case"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    dataset_name: Mapped[str] = mapped_column(String(64), nullable=False, index=True)
    question: Mapped[str] = mapped_column(String(500), nullable=False)
    expected_doc_keys: Mapped[str | None] = mapped_column(String(500))
    expected_keywords: Mapped[str | None] = mapped_column(String(500))
    reference_answer: Mapped[str | None] = mapped_column(Text)
    category: Mapped[str | None] = mapped_column(String(64))
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())


class EvalRun(Base):
    """测评运行记录（对应 eval_run 表）。"""

    __tablename__ = "eval_run"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    run_name: Mapped[str] = mapped_column(String(128), nullable=False)
    dataset_name: Mapped[str] = mapped_column(String(64), nullable=False)
    model: Mapped[str | None] = mapped_column(String(128))
    total_cases: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    retrieval_hit_rate: Mapped[Decimal | None] = mapped_column(Numeric(5, 4))
    answer_accuracy: Mapped[Decimal | None] = mapped_column(Numeric(5, 4))
    avg_latency_ms: Mapped[int | None] = mapped_column(Integer)
    note: Mapped[str | None] = mapped_column(String(500))
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())


class EvalRunDetail(Base):
    """测评运行明细（对应 eval_run_detail 表）。"""

    __tablename__ = "eval_run_detail"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    run_id: Mapped[int] = mapped_column(Integer, ForeignKey("eval_run.id"), nullable=False, index=True)
    case_id: Mapped[int] = mapped_column(Integer, nullable=False)
    question: Mapped[str] = mapped_column(String(500), nullable=False)
    retrieved_doc_keys: Mapped[str | None] = mapped_column(String(500))
    hit: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    llm_answer: Mapped[str | None] = mapped_column(Text)
    judge_score: Mapped[Decimal | None] = mapped_column(Numeric(3, 2))
    judge_reason: Mapped[str | None] = mapped_column(String(1000))
    latency_ms: Mapped[int | None] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(DateTime, server_default=func.now())


def init_db() -> None:
    """建表（幂等）。"""
    Base.metadata.create_all(_engine)


def get_session() -> Iterator[Session]:
    """FastAPI 依赖：每个请求一个会话，请求结束自动关闭。"""
    session = SessionLocal()
    try:
        yield session
    finally:
        session.close()


__all__ = [
    "Base",
    "Appointment",
    "EvalCase",
    "EvalRun",
    "EvalRunDetail",
    "KnowledgeDocument",
    "SessionLocal",
    "StudentLearningProfile",
    "get_session",
    "init_db",
]
