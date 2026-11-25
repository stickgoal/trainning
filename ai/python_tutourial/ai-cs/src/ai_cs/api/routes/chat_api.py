from fastapi import APIRouter, Request
router = APIRouter(prefix="/chat", tags=["kb"])


@router.get("/", summary="与 Agent 对话，返回回答。")
def chat(msg:str,req:Request):
    """与 Agent 对话，返回回答。"""
    return req.app.state.agent.invoke({"input": msg})