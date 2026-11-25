"""
大语言聊天
"""
from fastapi import APIRouter


router = APIRouter()

@router.post("/chat")
def chat(userMessage: str) -> str:
    """
    处理用户消息并返回响应
    """
    # 在这里实现聊天逻辑，例如调用大语言模型进行处理
    response = f"你说的是: {userMessage}"
    return response