"""SQLModel tables — double as pydantic models for the API.

Replaces the old ``schemas.py`` (separate request/response models) AND the
business tables previously split across ``engine.py`` / ``seed.py``. One class
is the table, the read schema, and (with subset validation) the create schema.
"""
from __future__ import annotations

from datetime import datetime
from typing import Optional

from sqlmodel import Field, SQLModel


class StudentProfile(SQLModel, table=True):
    """Student learning profile — backing data for the student tool."""

    __tablename__ = "student_profile"

    student_id: str = Field(primary_key=True)  # e.g. WNCQJ133
    name: str
    campus: str = ""
    enrolled_course: str = ""
    phone: str = ""  # used for identity verification on booking
    enrollment_date: Optional[str] = None  # YYYY-MM-DD
    total_hours: int = 0
    completed_hours: int = 0
    current_phase: str = ""
    notes: str = ""


class Appointment(SQLModel, table=True):
    """Booking record — created by the appointment tool."""

    __tablename__ = "appointment"

    id: Optional[int] = Field(default=None, primary_key=True)
    ticket_no: str = Field(index=True, unique=True)
    student_id: str = Field(index=True)
    student_name: str = ""
    phone: str = ""
    campus: str = ""
    course: str = ""
    appointment_date: str = ""  # YYYY-MM-DD
    time_slot: str = ""  # e.g. 14:00-15:00
    purpose: str = ""
    status: str = "PENDING"  # PENDING | CONFIRMED | CANCELLED
    created_at: datetime = Field(default_factory=datetime.now)


class KnowledgeDocument(SQLModel, table=True):
    """Admin-side document registry (metadata only; chunks live in FTS5/vec)."""

    __tablename__ = "knowledge_document"

    doc_key: str = Field(primary_key=True)
    title: str = ""
    category: str = ""
    version: str = ""
    status: str = "PENDING"  # PENDING | INDEXED | FAILED
    source_path: str = ""
    chunk_count: int = 0
    created_at: datetime = Field(default_factory=datetime.now)
    updated_at: datetime = Field(default_factory=datetime.now)
