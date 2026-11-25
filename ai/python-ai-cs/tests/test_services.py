"""业务服务层测试：预约校验与学习情况查询（离线，使用内存 SQLite）。"""

from __future__ import annotations

from datetime import date, timedelta

import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from src.core.response import InvalidArgumentError, StateConflictError
from src.db.engine import Base, StudentLearningProfile
from src.services.appointment_service import (
    STATUS_CANCELLED,
    STATUS_CONFIRMED,
    STATUS_PENDING,
    TYPE_CONSULT,
    TYPE_HOME_VISIT,
    AppointmentService,
    mask_phone,
)
from src.services.student_profile_service import StudentProfileService


@pytest.fixture
def session():
    """内存 SQLite 会话（每个测试独立）。"""
    engine = create_engine("sqlite:///:memory:", future=True)
    Base.metadata.create_all(engine)
    factory = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False, future=True)
    db = factory()
    try:
        yield db
    finally:
        db.close()


@pytest.fixture
def appointment_service(session):
    """预约服务。"""
    return AppointmentService(session)


def _command(**overrides) -> dict:
    """构造合法预约命令。"""
    command = {
        "appt_type": TYPE_CONSULT,
        "contact_name": "张三",
        "contact_phone": "13800138000",
        "visit_date": (date.today() + timedelta(days=3)).isoformat(),
        "time_slot": "14:00-17:00 下午",
        "topic": "咨询就业政策",
        "student_no": "",
        "address": "",
        "ai_summary": "",
    }
    command.update(overrides)
    return command


# ---------- 预约：参数校验 ----------

def test_create_valid_appointment(appointment_service):
    """合法参数可创建预约单。"""
    appointment = appointment_service.create(_command())
    assert appointment.ticket_no.startswith("AP")
    assert appointment.status == STATUS_PENDING
    assert appointment.channel == "AI"


def test_phone_masked_on_persist(appointment_service):
    """联系电话落库前脱敏（只保留前 3 后 4）。"""
    appointment = appointment_service.create(_command())
    assert appointment.contact_phone == "138****8000"
    assert "13800138000" not in appointment.contact_phone


def test_phone_format_validated(appointment_service):
    """手机号格式错误被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="手机号"):
        appointment_service.create(_command(contact_phone="12345"))


def test_phone_strips_separators(appointment_service):
    """手机号中的空格与横线被忽略后再校验。"""
    appointment = appointment_service.create(_command(contact_phone="138 0013-8000"))
    assert appointment.contact_phone == "138****8000"


def test_invalid_type_rejected(appointment_service):
    """预约类型只能是 CONSULT / HOME_VISIT。"""
    with pytest.raises(InvalidArgumentError, match="预约类型"):
        appointment_service.create(_command(appt_type="UNKNOWN"))


def test_past_date_rejected(appointment_service):
    """过去日期被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="不能早于今天"):
        appointment_service.create(
            _command(visit_date=(date.today() - timedelta(days=1)).isoformat())
        )


def test_far_future_date_rejected(appointment_service):
    """超出开放窗口的日期被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="仅开放至"):
        appointment_service.create(
            _command(visit_date=(date.today() + timedelta(days=365)).isoformat())
        )


def test_invalid_date_format_rejected(appointment_service):
    """日期格式错误给出可读提示。"""
    with pytest.raises(InvalidArgumentError, match="yyyy-MM-dd"):
        appointment_service.create(_command(visit_date="2026/10/30"))


def test_invalid_time_slot_rejected(appointment_service):
    """时间段必须来自配置的可选时段。"""
    with pytest.raises(InvalidArgumentError, match="时间段"):
        appointment_service.create(_command(time_slot="12:00-13:00 午休"))


def test_home_visit_requires_address(appointment_service):
    """上门预约必须提供地址。"""
    with pytest.raises(InvalidArgumentError, match="上门地址"):
        appointment_service.create(_command(appt_type=TYPE_HOME_VISIT, address=""))


def test_home_visit_address_too_short(appointment_service):
    """上门地址过于简略被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="门牌号"):
        appointment_service.create(_command(appt_type=TYPE_HOME_VISIT, address="重庆"))


def test_home_visit_address_saved(appointment_service):
    """上门预约保存地址。"""
    appointment = appointment_service.create(
        _command(appt_type=TYPE_HOME_VISIT, address="重庆市江北区建新南路 1 号中信大厦 1801")
    )
    assert "中信大厦" in appointment.address


def test_consult_address_ignored(appointment_service):
    """到校咨询不保存地址。"""
    appointment = appointment_service.create(_command(address="不该保存的地址"))
    assert appointment.address is None


def test_topic_length_limit(appointment_service):
    """咨询主题过长被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="200 字以内"):
        appointment_service.create(_command(topic="话" * 201))


def test_missing_required_field(appointment_service):
    """必填字段缺失被拒绝。"""
    with pytest.raises(InvalidArgumentError, match="联系人姓名"):
        appointment_service.create(_command(contact_name=""))


# ---------- 预约：状态机 ----------

def test_status_transition_to_confirmed(appointment_service):
    """PENDING → CONFIRMED 允许。"""
    appointment = appointment_service.create(_command())
    updated = appointment_service.update_status(appointment.ticket_no, STATUS_CONFIRMED, "陈老师")
    assert updated.status == STATUS_CONFIRMED
    assert updated.operator == "陈老师"


def test_cancelled_cannot_transition_again(appointment_service):
    """已取消的预约单不可再变更状态（状态冲突）。"""
    appointment = appointment_service.create(_command())
    appointment_service.update_status(appointment.ticket_no, STATUS_CANCELLED, "陈老师")
    with pytest.raises(StateConflictError, match="不可再变更"):
        appointment_service.update_status(appointment.ticket_no, STATUS_CONFIRMED, "陈老师")


def test_unsupported_target_status(appointment_service):
    """不支持的目标状态被拒绝。"""
    appointment = appointment_service.create(_command())
    with pytest.raises(InvalidArgumentError, match="不支持的目标状态"):
        appointment_service.update_status(appointment.ticket_no, "UNKNOWN", None)


def test_ticket_not_found(appointment_service):
    """单号不存在时给出可读提示。"""
    with pytest.raises(InvalidArgumentError, match="预约单不存在"):
        appointment_service.find_by_ticket_no("AP99999999999")


def test_max_active_appointments(appointment_service):
    """同一学员进行中预约数达上限后被拒绝。"""
    student_no = "S2026001"
    for _ in range(3):
        appointment_service.create(_command(student_no=student_no))
    with pytest.raises(InvalidArgumentError, match="进行中的预约"):
        appointment_service.create(_command(student_no=student_no))


def test_ticket_no_sequential(appointment_service):
    """预约单号日内递增。"""
    first = appointment_service.create(_command())
    second = appointment_service.create(_command())
    assert first.ticket_no != second.ticket_no
    assert int(second.ticket_no[-3:]) == int(first.ticket_no[-3:]) + 1


def test_available_date_range_format(appointment_service):
    """可预约日期范围格式为 yyyy-MM-dd ~ yyyy-MM-dd。"""
    text = appointment_service.available_date_range()
    assert " ~ " in text
    start, end = text.split(" ~ ")
    assert date.fromisoformat(start) == date.today()
    assert date.fromisoformat(end) == date.today() + timedelta(days=14)


def test_mask_phone_helper():
    """脱敏函数边界。"""
    assert mask_phone("13800138000") == "138****8000"
    assert mask_phone("123") == "123"
    assert mask_phone(None) is None


# ---------- 学习情况查询 ----------

@pytest.fixture
def student_service(session):
    """学习情况服务 + 一条演示档案。"""
    session.add(
        StudentLearningProfile(
            student_no="S2026001",
            name="张伟",
            phone_tail="6821",
            class_name="Java全栈001期",
            course="Java 全栈开发",
            campus="重庆校区",
            enroll_date=date(2026, 3, 2),
            status="ACTIVE",
            attendance_rate=96.5,
            homework_completion_rate=98.0,
            latest_score=88.0,
            latest_exam="Spring Cloud 阶段测评",
            project_count=3,
            job_status="INTERVIEWING",
            counselor="陈老师",
        )
    )
    session.commit()
    return StudentProfileService(session)


def test_verified_query_success(student_service):
    """学号 + 手机后 4 位都匹配时返回档案。"""
    profile = student_service.query_verified("S2026001", "6821")
    assert profile.name == "张伟"


def test_wrong_phone_tail_same_message(student_service):
    """手机后 4 位错误与学号不存在返回**同一句话**（不泄露学号存在性）。"""
    with pytest.raises(InvalidArgumentError) as wrong:
        student_service.query_verified("S2026001", "9999")
    with pytest.raises(InvalidArgumentError) as missing:
        student_service.query_verified("S9999999", "9999")
    assert str(wrong.value) == str(missing.value)


def test_missing_student_no(student_service):
    """未提供学号时给出可读提示。"""
    with pytest.raises(InvalidArgumentError, match="请先提供学号"):
        student_service.query_verified("", "6821")


def test_missing_phone_tail(student_service):
    """未提供手机后 4 位时给出可读提示。"""
    with pytest.raises(InvalidArgumentError, match="后 4 位"):
        student_service.query_verified("S2026001", "")


def test_phone_tail_must_be_4_digits(student_service):
    """手机后 4 位必须是 4 位数字。"""
    with pytest.raises(InvalidArgumentError, match="4 位数字"):
        student_service.query_verified("S2026001", "68")


def test_describe_contains_factual_fields(student_service):
    """档案描述只含事实字段（不做评价）。"""
    profile = student_service.query_verified("S2026001", "6821")
    text = student_service.describe(profile)
    assert "张伟" in text
    assert "S2026001" in text
    assert "在读" in text
    assert "96.5%" in text
    assert "98%" in text
    assert "88" in text
    assert "面试中" in text
    # 不含评价性措辞
    assert "建议" not in text
    assert "评价" not in text
