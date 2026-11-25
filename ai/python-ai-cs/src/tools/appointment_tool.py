"""预约工具（Function Calling）。

对应业务链路中的第③类意图：多轮收集信息 → 调用工具落库 → 返回预约单号。

**错误处理约定**：业务校验失败时抛 :class:`InvalidArgumentError`，
由 Agent 装配的「错误回喂模型」策略把可读原因回传给模型，
模型据此向用户追问或纠正信息，而不是笼统地报「创建失败」。

工具用 JSON Schema 描述参数——docstring 与注解是模型选工具、填参数的唯一依据，
措辞必须写清格式与示例。
"""

from __future__ import annotations

from typing import Any, Callable

from src.services.appointment_service import (
    AppointmentService,
    status_label,
    type_label,
)
from src.tools.recorder import ToolCallRecorder


class AppointmentTool:
    """预约工具集。"""

    def __init__(self, appointment_service: AppointmentService, recorder: ToolCallRecorder) -> None:
        self.appointment_service = appointment_service
        self.recorder = recorder

    # ---------- 工具定义 ----------

    def definitions(self) -> list[dict[str, Any]]:
        """返回 OpenAI 兼容的 tools 定义。"""
        return [
            {
                "type": "function",
                "function": {
                    "name": "checkAvailability",
                    "description": (
                        "查询当前可预约的日期范围与可选时间段。"
                        "创建预约前应先调用本工具确认合法值。"
                    ),
                    "parameters": {"type": "object", "properties": {}, "required": []},
                },
            },
            {
                "type": "function",
                "function": {
                    "name": "createAppointment",
                    "description": (
                        "创建蜗牛学苑的咨询或上门预约单。"
                        "只有在用户明确表达预约意愿、并且姓名、联系电话、预约日期、时间段、"
                        "咨询主题都已确认后才能调用；信息不全时先向用户追问。"
                        "创建成功后必须把预约单号原样告知用户。"
                    ),
                    "parameters": {
                        "type": "object",
                        "properties": {
                            "appt_type": {
                                "type": "string",
                                "description": "预约类型，CONSULT 表示到校咨询，HOME_VISIT 表示上门服务",
                            },
                            "contact_name": {"type": "string", "description": "联系人姓名"},
                            "contact_phone": {
                                "type": "string",
                                "description": "11 位中国大陆手机号，例如 13800138000",
                            },
                            "visit_date": {
                                "type": "string",
                                "description": "预约日期，格式 yyyy-MM-dd，例如 2026-10-25；必须在可预约日期范围内",
                            },
                            "time_slot": {
                                "type": "string",
                                "description": "预约时间段，必须是可选时间段之一，如「14:00-17:00 下午」",
                            },
                            "topic": {"type": "string", "description": "咨询主题，20 字以内说明想咨询的事项"},
                            "student_no": {
                                "type": "string",
                                "description": "关联学号，非在校生或不知道学号时传空字符串",
                            },
                            "address": {
                                "type": "string",
                                "description": "上门地址，仅 HOME_VISIT 必填，需含门牌号；CONSULT 时传空字符串",
                            },
                            "ai_summary": {
                                "type": "string",
                                "description": "对话摘要，用 1-2 句话概括学员诉求，便于老师提前准备",
                            },
                        },
                        "required": [
                            "appt_type",
                            "contact_name",
                            "contact_phone",
                            "visit_date",
                            "time_slot",
                            "topic",
                        ],
                    },
                },
            },
            {
                "type": "function",
                "function": {
                    "name": "queryMyAppointments",
                    "description": (
                        "查询指定学号学员已提交的预约单（单号、类型、时间、状态）。"
                        "学员询问「我预约了吗/我的预约到哪一步了」时调用。"
                    ),
                    "parameters": {
                        "type": "object",
                        "properties": {
                            "student_no": {
                                "type": "string",
                                "description": "学号，例如 S2026001",
                            }
                        },
                        "required": ["student_no"],
                    },
                },
            },
        ]

    # ---------- 工具实现 ----------

    def check_availability(self, conversation_id: str, **_: Any) -> str:
        """查询可预约的日期范围与时间段。

        模型需要先知道有哪些合法值才不至于反复造参数，因此单独提供一个「可用性查询」工具。
        """
        return (
            f"可预约日期范围：{self.appointment_service.available_date_range()}\n"
            f"可选时间段：{' / '.join(self.appointment_service.available_time_slots())}\n"
            "预约类型：CONSULT(到校咨询) 或 HOME_VISIT(上门服务，上门必须提供详细地址)"
        )

    def create_appointment(
        self,
        conversation_id: str,
        appt_type: str,
        contact_name: str,
        contact_phone: str,
        visit_date: str,
        time_slot: str,
        topic: str,
        student_no: str = "",
        address: str = "",
        ai_summary: str = "",
    ) -> str:
        """创建预约单。"""
        command = {
            "appt_type": appt_type,
            "contact_name": contact_name,
            "contact_phone": contact_phone,
            "visit_date": visit_date,
            "time_slot": time_slot,
            "topic": topic,
            "student_no": student_no,
            "address": address,
            "ai_summary": ai_summary,
        }
        appointment = self.appointment_service.create(command)

        # 结构化副作用：预约单号必须原样返回前端，模型转述可能改写，故单独留存
        payload = {
            "ticketNo": appointment.ticket_no,
            "type": type_label(appointment.appt_type),
            "visitDate": str(appointment.visit_date),
            "timeSlot": appointment.time_slot,
            "contactName": appointment.contact_name,
            "contactPhone": appointment.contact_phone,
            "address": appointment.address,
            "topic": appointment.topic,
            "status": status_label(appointment.status),
        }
        self.recorder.record(conversation_id, "APPOINTMENT_CREATED", payload)

        lines = [
            "预约单创建成功：",
            f"- 预约单号：{appointment.ticket_no}",
            f"- 类型：{type_label(appointment.appt_type)}",
            f"- 联系人：{appointment.contact_name} {appointment.contact_phone}",
            f"- 时间：{appointment.visit_date} {appointment.time_slot}",
        ]
        if appointment.address:
            lines.append(f"- 上门地址：{appointment.address}")
        lines.append(f"- 主题：{appointment.topic}")
        lines.append(
            f"- 状态：{status_label(appointment.status)}"
            "（校区老师确认后会电话联系，请保持手机畅通）"
        )
        return "\n".join(lines)

    def query_my_appointments(self, conversation_id: str, student_no: str) -> str:
        """查询某学员已有的预约单。"""
        appointments = self.appointment_service.list_by_student_no(student_no, 5)
        if not appointments:
            return f"学号 {student_no} 当前没有任何预约记录。"
        lines = [f"学号 {student_no} 的预约记录："]
        for a in appointments:
            lines.append(
                f"- {a.ticket_no} {type_label(a.appt_type)}，"
                f"{a.visit_date} {a.time_slot}，{status_label(a.status)}，主题：{a.topic}"
            )
        return "\n".join(lines)

    # ---------- 分发 ----------

    def dispatch(self, name: str, conversation_id: str, args: dict[str, Any]) -> str:
        """按工具名分发调用。

        业务校验失败时抛异常，由上层把可读原因回喂模型。
        """
        handler: Callable[..., str] | None = {
            "checkAvailability": self.check_availability,
            "createAppointment": self.create_appointment,
            "queryMyAppointments": self.query_my_appointments,
        }.get(name)
        if handler is None:
            raise ValueError(f"未知工具: {name}")
        return handler(conversation_id=conversation_id, **args)


__all__ = ["AppointmentTool"]
