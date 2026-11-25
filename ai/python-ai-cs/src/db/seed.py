"""演示数据种子（仅 dev 环境加载）。

对应 Java 侧的 ``docs/sql/seed-demo.sql``。演示学生档案是「学习情况自助查询」的数据源，
演示预约单是 AI 渠道创建的待确认咨询预约。

灌入策略：**幂等**（已存在则跳过），重复启动不撞唯一键。
"""

from __future__ import annotations

from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import select
from sqlalchemy.orm import Session

from src.db.engine import Appointment, StudentLearningProfile

SEED_STUDENTS = [
    {
        "student_no": "S2026001",
        "name": "张伟",
        "phone_tail": "6821",
        "class_name": "Java全栈001期",
        "course": "Java 全栈开发",
        "campus": "重庆校区",
        "enroll_date": date(2026, 3, 2),
        "status": "ACTIVE",
        "attendance_rate": Decimal("96.50"),
        "homework_completion_rate": Decimal("98.00"),
        "latest_score": Decimal("88.00"),
        "latest_exam": "Spring Cloud 阶段测评",
        "project_count": 3,
        "job_status": "INTERVIEWING",
        "counselor": "陈老师",
        "remark": "阶段测评排名前 10%，已进入就业推荐流程",
    },
    {
        "student_no": "S2026002",
        "name": "李娜",
        "phone_tail": "1357",
        "class_name": "前端开发002期",
        "course": "前端开发",
        "campus": "重庆校区",
        "enroll_date": date(2026, 4, 13),
        "status": "ACTIVE",
        "attendance_rate": Decimal("92.00"),
        "homework_completion_rate": Decimal("90.00"),
        "latest_score": Decimal("85.00"),
        "latest_exam": "Vue3 工程化阶段测评",
        "project_count": 2,
        "job_status": "NONE",
        "counselor": "陈老师",
        "remark": "作业提交偶有延迟，需关注",
    },
    {
        "student_no": "S2026003",
        "name": "王强",
        "phone_tail": "9012",
        "class_name": "大模型003期",
        "course": "大模型应用开发",
        "campus": "成都校区",
        "enroll_date": date(2026, 5, 5),
        "status": "SUSPENDED",
        "attendance_rate": Decimal("78.50"),
        "homework_completion_rate": Decimal("85.00"),
        "latest_score": Decimal("72.00"),
        "latest_exam": "RAG 基础阶段测评",
        "project_count": 1,
        "job_status": "NONE",
        "counselor": "刘老师",
        "remark": "因个人原因休学一个月，预计 11 月复学",
    },
]


def seed_students(session: Session) -> int:
    """灌入演示学生档案（幂等）。返回新增条数。"""
    added = 0
    for item in SEED_STUDENTS:
        exists = session.scalars(
            select(StudentLearningProfile).where(
                StudentLearningProfile.student_no == item["student_no"]
            )
        ).first()
        if exists is not None:
            continue
        session.add(StudentLearningProfile(**item))
        added += 1
    if added:
        session.commit()
    return added


def seed_appointments(session: Session) -> int:
    """灌入演示预约单（幂等）。返回新增条数。"""
    existing = session.scalars(
        select(Appointment).where(Appointment.ticket_no == "AP20261019001")
    ).first()
    if existing is not None:
        return 0
    session.add(
        Appointment(
            ticket_no="AP20261019001",
            appt_type="CONSULT",
            channel="AI",
            student_no="S2026001",
            contact_name="张伟",
            contact_phone="138****6821",
            visit_date=date(2026, 10, 21),
            time_slot="14:00-17:00 下午",
            address=None,
            topic="咨询就业推荐流程与简历优化",
            ai_summary="学员希望了解就业推荐的具体安排，以及简历优化的时间节点。",
            status="PENDING",
            operator=None,
        )
    )
    session.commit()
    return 1


def seed_all(session: Session) -> tuple[int, int]:
    """灌入全部演示数据（幂等）。"""
    return seed_students(session), seed_appointments(session)


__all__ = ["SEED_STUDENTS", "seed_all", "seed_appointments", "seed_students"]
