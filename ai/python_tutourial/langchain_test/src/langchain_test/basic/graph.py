import os
import operator
from typing import Annotated, TypedDict, Literal

from langchain_core.tools import tool
from langchain_core.messages import HumanMessage, AIMessage
from langgraph.graph import StateGraph, START, END
from langchain_test.basic.basic import build_chat_model

# ======定义状态对象======
class AgentState(TypedDict):
    messages:Annotated[list,operator.add] # Annotated是python的类型功能，附加元数据信息；而operator.add是LangGraph提供的reducer归约器；这里LangGraph扫描时会将新的list加入到当前list里
    step: int

# ======定义工具======
@tool
def search_docs(keyword:str)-> str:
    """文档搜索工具"""

    return f"搜索{keyword}结果："



# ======定义节点======
def call_llm(state:AgentState) -> dict:
    """执行大语言模型的调用"""
    model = build_chat_model()
    model.bind_tools()
    return {}

# ======定义图======
def build_graph() -> StateGraph:
    """构建整个执行图"""
    graph = StateGraph(AgentState)

    graph.add_node("agent",call_llm)

    return None

def main():
    app = build_graph()


if __name__=='__main__':
    main