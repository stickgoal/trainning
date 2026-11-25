"""学习情况查询服务。

**身份校验规则**：必须同时提供「学号 + 手机号后 4 位」才返回明细，
且两者必须同时匹配同一条记录——防止仅凭学号枚举他人数据。

学号不存在与手机号不匹配返回**同一句话**，避免通过话术差异枚举学号。
"""

from __future__ import annotations

from datetime import date

from sqlalchemy import select
from sqlalchemy.orm import Session

from src.core.response import InvalidArgumentError
from src.db.engine import StudentLearningProfile


class StudentProfileService:
    """学习情况查询服务（AI 工具与 REST 查询 API 的唯一数据出口）。"""

    def __init__(self, session: Session) -> None:
        self.session = session

    def find_by_student_no(self, student_no: str) -> StudentLearningProfile | None:
        """按学号查询档案（不做身份校验，仅供内部/管理端使用）。"""
        if not student_no or not student_no.strip():
            raise InvalidArgumentError("学号不能为空")
        stmt = select(StudentLearningProfile).where(
            StudentLearningProfile.student_no == student_no.strip()
        ).limit(1)
        return self.session.scalars(stmt).first()

    def query_verified(self, student_no: str | None, phone_tail: str | None) -> StudentLearningProfile:
        """带身份校验的查询：学号 + 手机号后 4 位必须同时匹配。"""
        no = (student_no or "").strip()
        tail = (phone_tail or "").strip()
        if not no:
            raise InvalidArgumentError("请先提供学号")
        if not tail:
            raise InvalidArgumentError("请先提供注册手机号的后 4 位，用于身份校验")
        if not (len(tail) == 4 and tail.isdigit()):
            raise InvalidArgumentError("手机号后 4 位必须是 4 位数字")

        profile = self.find_by_student_no(no)
        # 学号不存在与手机号不匹配返回同一句话，避免通过话术差异枚举学号
        if profile is None or tail != profile.phone_tail:
            raise InvalidArgumentError("未查询到匹配的学员档案，请核对学号与手机号后 4 位")
        return profile

    def describe(self, p: StudentLearningProfile) -> str:
        """把档案格式化为给 LLM 阅读的简洁文本。

        工具返回值会直接进入模型上下文，因此只输出事实性字段，不做评价性描述，
        避免模型在转述时加入「建议」「评价」等资料中不存在的内容。
        """
        lines = [
            f"- 姓名：{p.name}（学号 {p.student_no}）",
            f"- 学籍状态：{self._status_label(p.status)}",
        ]
        self._append_if_present(lines, "班级", p.class_name)
        self._append_if_present(lines, "课程方向", p.course)
        self._append_if_present(lines, "校区", p.campus)
        if p.enroll_date:
            days = (date.today() - p.enroll_date).days
            lines.append(f"- 入学日期：{p.enroll_date}（距今 {days} 天）")
        self._append_percent(lines, "出勤率", p.attendance_rate)
        self._append_percent(lines, "作业完成率", p.homework_completion_rate)
        if p.latest_score is not None:
            lines.append(
                f"- 最近阶段测评：{p.latest_exam or '（未登记）'}，成绩 "
                f"{self._decimal_str(p.latest_score)} 分"
            )
        if p.project_count is not None:
            lines.append(f"- 已完成项目数：{p.project_count}")
        job_label = self._job_status_label(p.job_status)
        if job_label:
            lines.append(f"- 就业状态：{job_label}")
        self._append_if_present(lines, "班主任/就业老师", p.counselor)
        self._append_if_present(lines, "备注", p.remark)
        return "学员学习情况：\n" + "\n".join(lines)

    @staticmethod
    def _append_if_present(lines: list[str], label: str, value: str | None) -> None:
        """可选字段非空时追加一行。"""
        if value and value.strip():
            lines.append(f"- {label}：{value}")

    @staticmethod
    def _append_percent(lines: list[str], label: str, rate) -> None:
        """百分比字段非空时追加一行。"""
        if rate is not None:
            lines.append(f"- {label}：{StudentProfileService._decimal_str(rate)}%")

    @staticmethod
    def _decimal_str(value) -> str:
        """Decimal → 去掉多余尾零的字符串。"""
        return format(value.normalize(), "f")

    @staticmethod
    def _status_label(status: str | None) -> str:
        """学籍状态中文标签。"""
        if not status:
            return "未登记"
        return {
            "ACTIVE": "在读",
            "SUSPENDED": "休学",
            "GRADUATED": "已结业",
            "DROPPED": "已退学",
        }.get(status, status)

    @staticmethod
    def _job_status_label(status: str | None) -> str | None:
        """就业状态中文标签。"""
        if not status:
            return None
        return {
            "NONE": "尚未开始",
            "INTERVIEWING": "面试中",
            "OFFERED": "已获得 offer",
            "EMPLOYED": "已就业",
        }.get(status, status)


__all__ = ["StudentProfileService"]
