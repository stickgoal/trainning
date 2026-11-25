"""学习情况查询工具（Function Calling）。

工具方法的设计原则：

- **参数描述写清格式与示例**：模型据此生成参数，说明不清就会反复追问或造参数；
- **返回值是纯事实文本**：只包含数据库字段，不含评价/建议，避免模型二次发挥；
- **身份校验在服务层**：学号 + 手机号后 4 位同时匹配，工具不自行判断。

⚠️ **身份校验话术统一**：学号不存在与手机号不匹配返回同一句话，
避免通过话术差异枚举学号。
"""

from __future__ import annotations

from typing import Any

from src.services.student_profile_service import StudentProfileService


class StudentQueryTool:
    """学习情况查询工具。"""

    def __init__(self, student_profile_service: StudentProfileService) -> None:
        self.student_profile_service = student_profile_service

    def definitions(self) -> list[dict[str, Any]]:
        """返回 OpenAI 兼容的 tools 定义。"""
        return [
            {
                "type": "function",
                "function": {
                    "name": "queryLearningStatus",
                    "description": (
                        "查询学员本人的学习情况（出勤率、作业完成率、阶段测评成绩、项目数、就业进度）。"
                        "必须同时提供学号和注册手机号后4位进行身份校验，缺一不可。"
                    ),
                    "parameters": {
                        "type": "object",
                        "properties": {
                            "student_no": {
                                "type": "string",
                                "description": "学员学号，例如 S2026001",
                            },
                            "phone_tail": {
                                "type": "string",
                                "description": "注册手机号的后4位数字，用于身份校验，例如 6821",
                            },
                        },
                        "required": ["student_no", "phone_tail"],
                    },
                },
            }
        ]

    def query_learning_status(self, conversation_id: str, student_no: str, phone_tail: str) -> str:
        """查询学习情况（身份校验在服务层完成）。"""
        profile = self.student_profile_service.query_verified(student_no, phone_tail)
        return self.student_profile_service.describe(profile)

    def dispatch(self, name: str, conversation_id: str, args: dict[str, Any]) -> str:
        """按工具名分发调用。"""
        if name != "queryLearningStatus":
            raise ValueError(f"未知工具: {name}")
        return self.query_learning_status(
            conversation_id=conversation_id,
            student_no=args.get("student_no", ""),
            phone_tail=args.get("phone_tail", ""),
        )


__all__ = ["StudentQueryTool"]
