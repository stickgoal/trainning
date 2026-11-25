"""预约业务服务：承载预约的全部业务规则。

AI 工具与 REST 接口都调用这里，保证口径一致：
- 预约日期必须在 [今天, 今天+advance_days] 区间内
- 时间段必须来自配置的可选时段
- 上门预约必须提供地址
- 同一学员进行中预约不超过 max_active_per_student
- 联系电话落库前脱敏，只保留前 3 后 4
"""

from __future__ import annotations

import re
from datetime import date, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from src.core.config import settings
from src.core.response import InvalidArgumentError, StateConflictError
from src.db.engine import Appointment

PHONE_PATTERN = re.compile(r"^1[3-9]\d{9}$")

TYPE_CONSULT = "CONSULT"
TYPE_HOME_VISIT = "HOME_VISIT"
CHANNEL_AI = "AI"

STATUS_PENDING = "PENDING"
STATUS_CONFIRMED = "CONFIRMED"
STATUS_CANCELLED = "CANCELLED"
STATUS_COMPLETED = "COMPLETED"


def is_valid_type(appt_type: str) -> bool:
    """预约类型是否合法。"""
    return appt_type in (TYPE_CONSULT, TYPE_HOME_VISIT)


def is_active_status(status: str) -> bool:
    """是否为进行中状态（PENDING / CONFIRMED）。"""
    return status in (STATUS_PENDING, STATUS_CONFIRMED)


def type_label(appt_type: str) -> str:
    """预约类型中文标签。"""
    return {TYPE_CONSULT: "到校咨询", TYPE_HOME_VISIT: "上门服务"}.get(appt_type, appt_type)


def status_label(status: str) -> str:
    """预约状态中文标签。"""
    return {
        STATUS_PENDING: "待确认",
        STATUS_CONFIRMED: "已确认",
        STATUS_CANCELLED: "已取消",
        STATUS_COMPLETED: "已完成",
    }.get(status, status)


def mask_phone(phone: str | None) -> str | None:
    """手机号脱敏：138****8888，库中不存明文。"""
    if phone is None or len(phone) < 7:
        return phone
    return phone[:3] + "****" + phone[-4:]


class AppointmentService:
    """预约业务服务。"""

    def __init__(self, session: Session) -> None:
        self.session = session

    # ---------- 创建 ----------

    def create(self, command: dict) -> Appointment:
        """创建预约单。业务规则不满足时抛 InvalidArgumentError。"""
        self.validate(command)

        student_no = (command.get("student_no") or "").strip() or None
        if student_no:
            active = self._count_active(student_no)
            limit = settings.appointment.max_active_per_student
            if active >= limit:
                raise InvalidArgumentError(
                    f"该学员已有 {active} 个进行中的预约（上限 {limit} 个），"
                    "请先处理已有预约或联系老师协助"
                )

        appointment = Appointment(
            ticket_no=self._next_ticket_no(),
            appt_type=command["appt_type"].strip(),
            channel=CHANNEL_AI,
            student_no=student_no,
            contact_name=command["contact_name"].strip(),
            contact_phone=mask_phone(command["contact_phone"].strip()),
            visit_date=date.fromisoformat(command["visit_date"].strip()),
            time_slot=command["time_slot"].strip(),
            address=(command.get("address") or "").strip() if command["appt_type"].strip() == TYPE_HOME_VISIT else None,
            topic=command["topic"].strip(),
            ai_summary=command.get("ai_summary"),
            status=STATUS_PENDING,
        )
        self.session.add(appointment)
        self.session.commit()
        self.session.refresh(appointment)
        return appointment

    # ---------- 查询 ----------

    def list_by_student_no(self, student_no: str, limit: int | None = 5) -> list[Appointment]:
        """按学号查询预约单（按创建时间倒序）。"""
        stmt = (
            select(Appointment)
            .where(Appointment.student_no == student_no.strip())
            .order_by(Appointment.created_at.desc())
            .limit(min(limit or 10, 50))
        )
        return list(self.session.scalars(stmt))

    def find_by_ticket_no(self, ticket_no: str) -> Appointment:
        """按单号查询预约单；不存在时抛 InvalidArgumentError。"""
        if not ticket_no or not ticket_no.strip():
            raise InvalidArgumentError("预约单号不能为空")
        stmt = select(Appointment).where(Appointment.ticket_no == ticket_no.strip()).limit(1)
        appointment = self.session.scalars(stmt).first()
        if appointment is None:
            raise InvalidArgumentError(f"预约单不存在: {ticket_no}")
        return appointment

    def list_all(self, limit: int = 50) -> list[Appointment]:
        """管理端：列出全部预约单（按创建时间倒序）。"""
        stmt = select(Appointment).order_by(Appointment.created_at.desc()).limit(min(limit, 200))
        return list(self.session.scalars(stmt))

    # ---------- 状态流转 ----------

    def update_status(self, ticket_no: str, target_status: str, operator: str | None) -> Appointment:
        """更新预约状态（管理端确认/取消/完成）。"""
        if target_status not in (STATUS_CONFIRMED, STATUS_CANCELLED, STATUS_COMPLETED):
            raise InvalidArgumentError(f"不支持的目标状态: {target_status}")
        appointment = self.find_by_ticket_no(ticket_no)
        if not is_active_status(appointment.status):
            raise StateConflictError(
                f"预约单 {ticket_no} 当前状态为「{status_label(appointment.status)}」，"
                f"不可再变更为「{status_label(target_status)}」"
            )
        appointment.status = target_status
        appointment.operator = operator
        self.session.commit()
        self.session.refresh(appointment)
        return appointment

    # ---------- 供工具使用 ----------

    def available_time_slots(self) -> list[str]:
        """可选时间段列表（供工具描述与前端选择器共用同一份数据）。"""
        return list(settings.appointment.time_slots)

    def available_date_range(self) -> str:
        """可预约日期范围（含端点），返回 yyyy-MM-dd ~ yyyy-MM-dd。"""
        today = date.today()
        return f"{today} ~ {today + timedelta(days=settings.appointment.advance_days)}"

    # ---------- 内部方法 ----------

    def _count_active(self, student_no: str) -> int:
        """统计该学员进行中的预约数。"""
        stmt = select(func.count(Appointment.id)).where(
            Appointment.student_no == student_no,
            Appointment.status.in_([STATUS_PENDING, STATUS_CONFIRMED]),
        )
        return int(self.session.scalar(stmt) or 0)

    def _next_ticket_no(self) -> str:
        """生成预约单号：AP + yyyyMMdd + 3 位日内序号。

        依赖唯一索引 uk_ticket_no 兜底：并发下若序号碰撞，插入失败由调用方重试。
        """
        prefix = "AP" + date.today().strftime("%Y%m%d")
        stmt = select(func.count(Appointment.id)).where(Appointment.ticket_no.like(f"{prefix}%"))
        count = int(self.session.scalar(stmt) or 0)
        return f"{prefix}{count + 1:03d}"

    def validate(self, c: dict) -> None:
        """参数与业务规则校验（拆成独立方法便于单元测试直接覆盖各条规则）。"""
        self._require_text(c.get("appt_type"), "预约类型")
        self._require_text(c.get("contact_name"), "联系人姓名")
        self._require_text(c.get("contact_phone"), "联系电话")
        self._require_text(c.get("visit_date"), "预约日期")
        self._require_text(c.get("time_slot"), "预约时间段")
        self._require_text(c.get("topic"), "咨询主题")

        appt_type = c["appt_type"].strip()
        if not is_valid_type(appt_type):
            raise InvalidArgumentError("预约类型只能是 CONSULT(到校咨询) 或 HOME_VISIT(上门服务)")

        phone = re.sub(r"[\s-]", "", c["contact_phone"].strip())
        if not PHONE_PATTERN.match(phone):
            raise InvalidArgumentError("联系电话格式不正确，需要 11 位中国大陆手机号")

        if len(c["topic"].strip()) > 200:
            raise InvalidArgumentError("咨询主题过长，请精简到 200 字以内")

        try:
            visit_date = date.fromisoformat(c["visit_date"].strip())
        except ValueError as exc:
            raise InvalidArgumentError("预约日期格式应为 yyyy-MM-dd，例如 2026-10-25") from exc

        today = date.today()
        latest = today + timedelta(days=settings.appointment.advance_days)
        if visit_date < today:
            raise InvalidArgumentError(f"预约日期不能早于今天（{today}）")
        if visit_date > latest:
            raise InvalidArgumentError(f"目前仅开放至 {latest} 的预约，请选择该日期之前的日期")

        slot = c["time_slot"].strip()
        if slot not in self.available_time_slots():
            raise InvalidArgumentError("时间段只能是：" + " / ".join(self.available_time_slots()))

        if appt_type == TYPE_HOME_VISIT:
            self._require_text(c.get("address"), "上门地址")
            if len(c["address"].strip()) < 5:
                raise InvalidArgumentError("上门地址过于简略，请提供包含门牌号的完整地址")

    @staticmethod
    def _require_text(value: str | None, field_name: str) -> None:
        """必填文本校验。"""
        if value is None or not value.strip():
            raise InvalidArgumentError(f"{field_name}不能为空")


__all__ = [
    "AppointmentService",
    "CHANNEL_AI",
    "STATUS_CANCELLED",
    "STATUS_COMPLETED",
    "STATUS_CONFIRMED",
    "STATUS_PENDING",
    "TYPE_CONSULT",
    "TYPE_HOME_VISIT",
    "is_active_status",
    "is_valid_type",
    "mask_phone",
    "status_label",
    "type_label",
]
