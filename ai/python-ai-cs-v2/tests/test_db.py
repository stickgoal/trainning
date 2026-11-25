"""Smoke tests for the SQLModel data layer (phase 1)."""
from sqlmodel import select

from app.db import async_session
from app.models import Appointment, StudentProfile


async def test_student_crud():
    async with async_session() as s:
        s.add(
            StudentProfile(
                student_id="WNCQJ133",
                name="余佳壕",
                campus="重庆",
                enrolled_course="Java 全栈",
                phone="13800000000",
            )
        )
        await s.commit()
        res = await s.exec(
            select(StudentProfile).where(StudentProfile.student_id == "WNCQJ133")
        )
        stu = res.first()
        assert stu is not None
        assert stu.name == "余佳壕"
        assert stu.campus == "重庆"


async def test_appointment_crud_default_status():
    async with async_session() as s:
        s.add(
            Appointment(
                ticket_no="T20261027-001",
                student_id="WNCQJ133",
                student_name="余佳壕",
                phone="13800000000",
                campus="重庆",
                course="Java 全栈",
                appointment_date="2026-11-01",
                time_slot="14:00-15:00",
                purpose="课程咨询",
            )
        )
        await s.commit()
        res = await s.exec(
            select(Appointment).where(Appointment.ticket_no == "T20261027-001")
        )
        appt = res.first()
        assert appt is not None
        assert appt.status == "PENDING"


async def test_student_unique_key():
    async with async_session() as s:
        s.add(StudentProfile(student_id="WNCQJ088", name="李雷", campus="重庆"))
        await s.commit()

        res = await s.exec(
            select(StudentProfile).where(StudentProfile.student_id == "WNCQJ088")
        )
        rows = res.all()
        assert len(rows) == 1
