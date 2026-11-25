from langchain_core.tools import tool
from langchain.agents import create_agent
from langchain_test.basic.basic import build_chat_model
from langchain_core.messages import AIMessage, HumanMessage, ToolMessage

@tool
def add(a:int,b:int)->int:
    """计算两个整数相加"""
    print(f'\t计算 {a}+{b}')
    return a+b

@tool
def multipy(a:int,b:int)->int:
    """计算两个整数相乘"""
    print(f'\t计算 {a}*{b}')
    return a*b

tools = [add,multipy]
model = build_chat_model()
agent = create_agent(model,tools,system_prompt='你是一个能算算术的助手')
result = agent.invoke({"messages": [{"role": "user", "content": "计算 3 乘以 4，再加 5。"}]})
for i, m in enumerate(result["messages"], 1):
    label = type(m).__name__
    if isinstance(m, ToolMessage):
        print(f"  {i}. [{label}] ← 工具返回：{str(m.content)[:50]}")
    elif isinstance(m, AIMessage) and getattr(m, "tool_calls", None):
        calls = ", ".join(f"{c['name']}({c['args']})" for c in m.tool_calls)
        print(f"  {i}. [{label}] → 决定调用：{calls}")
    elif isinstance(m, AIMessage):
        print(f"  {i}. [{label}] 最终回答：{str(m.content)[:60]}")
