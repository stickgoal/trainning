# M6 LangGraph 实战：有状态工作流与人工审批

> 上一模块：[M5 LangChain 实战](M5-LangChain实战.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M7 AutoGen 实战](M7-AutoGen实战.md)

**模块目标**：学完你能独立完成以下事情——

1. 说清 StateGraph 四要素（State/reducer、Node、两种 Edge、compile）并画出节点与边
2. 手搓一个带工具节点与条件边的 ReAct 循环图，讲清它与 [M2 手写最小 Agent 循环](M2-手写最小Agent循环.md)、[M5](M5-LangChain实战.md) `create_agent` 的等价关系
3. 用条件边实现带质量门槛与循环上限的多步工作流
4. 用 interrupt + checkpointer 实现人工审批与断点恢复，讲清 thread_id 如何隔离会话
5. 把复杂流程封装成子图，并按生产场景选 checkpointer

**前置依赖**：已完成 M5（理解 LCEL 与 create_agent）；有 M2 手写循环基础最佳。
**预计用时**：阅读约 45 分钟 + 动手约 4 小时。

## 一、知识点详解

### 1.1 四要素总览

LangGraph 把 Agent / 工作流建模成一张状态图：节点做计算，边定流向，状态在节点间流动。

```text
              ┌───────────── 固定边 ─────────────┐
              │                                  ▼
START ──► model 节点 ──条件边──► tools 节点 ────┘
              │
              └──条件边（无 tool_calls）──► END
```

| 要素 | 是什么 | 关键问题 |
|------|--------|----------|
| State | 图的共享内存，TypedDict 声明 | 多个节点写同一字段时怎么合并？→ reducer |
| Node | 普通 Python 函数 `(state) -> dict` | 返回局部更新，不是全量状态 |
| Edge | 固定边（无条件）+ 条件边（函数路由） | 流向是写死的还是算出来的 |
| compile | 蓝图 → `CompiledGraph` | 带校验；配 checkpointer 才有持久化与恢复 |

一句话：**State 管「数据怎么合并」，Node 管「干活」，Edge 管「往哪走」，compile 管「校验 + 落地」。**

### 1.2 State 与 reducer：状态怎么存、怎么合并

**是什么**：State 是节点之间传递的结构化状态，用 `TypedDict` 声明 schema。LangGraph 把整个图看成一个状态机：每个 superstep（一轮节点执行），节点读取 state、返回局部更新、框架按 reducer 合并进 state。

**解决什么问题**：手写循环里 `messages.append`、草稿覆盖、计数器累加，合并规则散落在业务代码各处；图需要统一的合并语义，否则并行节点互相覆盖。

**不这样做的后果**：两个节点同时返回 messages，后写的覆盖先写的，历史丢失；并行工具调用的结果只剩最后一个。

**内部怎么运转**：每个字段可以用 `Annotated[类型, reducer]` 标注合并函数，签名是 `reducer(old, new) -> merged`：

```python
from typing import Annotated, TypedDict
import operator
from langgraph.graph.message import add_messages

class State(TypedDict):
    messages: Annotated[list, add_messages]        # 消息：按 id 追加 / 更新
    draft: str                                      # 草稿：无 reducer，整体覆盖
    attempts: int                                   # 计数器：节点里 +1 后覆盖
    audit_log: Annotated[list[str], operator.add]  # 日志：只追加，不覆盖
```

三种字段语义对应三种真实需求：

| 字段语义 | reducer | 典型场景 |
|----------|---------|----------|
| 累加 / 追加 | `operator.add` | 审计日志、检索结果汇总 |
| 消息合并 | `add_messages` | 对话历史（按消息 id 去重更新） |
| 整体覆盖 | 无标注 | 草稿、当前得分、最新决策 |

两个必须记住的事实：

1. **State 必须继承 `TypedDict`**（或 Pydantic 模型）。源稿里 `class State(dict)` 只是伪代码示意——用普通 dict 声明不到 reducer，行为会退化成「整体覆盖」，消息历史直接丢。这是本节第一大坑。
2. **`add_messages` 与 `operator.add` 语义不同**：`add_messages` 按消息 id 更新（同 id 替换、新 id 追加），适合「修订上一条 AI 消息」；`operator.add` 纯追加，同一消息重放两次会出现两份。消息列表统一用 `add_messages`。

### 1.3 Node：普通 Python 函数

**是什么**：节点就是普通函数 `def node(state: State) -> dict`，返回「局部状态更新」字典。

**解决什么问题**：Agent 循环里每个环节（调模型、执行工具、审核）都是可测试、可替换的纯函数。单测直接 `node({"messages": [...]})`，不起图、不连模型。

**内部怎么运转**：框架把返回值按各字段的 reducer 合并进 state。返回 `{}` 表示只读不写；返回的键不在 schema 里，编译期直接报错。副作用（写库、发消息）放节点里，但注意 1.7 节的 interrupt 重跑问题——副作用要幂等。

### 1.4 Edge 两种：固定边与条件边

**固定边** `add_edge(a, b)`：a 跑完必去 b。`START` / `END` 是两个特殊节点，编译后分别是图的入口与出口。

**条件边** `add_conditional_edges(a, route_fn, path_map)`：`route_fn(state)` 返回「下一个节点名」或 `END`。

```python
def route(state):
    last = state["messages"][-1]
    return "tools" if getattr(last, "tool_calls", None) else END

builder.add_conditional_edges("model", route)
# 返回值与节点名不一致时，用显式路径映射：
# builder.add_conditional_edges("model", route, {"go_tools": "tools", END: END})
```

坑：route 的返回值必须与节点名逐字一致（或用 path_map 映射），返回 `"TOOLS"`、拼写不一致，都会 KeyError 或静默走错分支。生产习惯是把节点名定义成常量，route 与 add_node 共用。

### 1.5 compile：从蓝图到 CompiledGraph

`compile()` 做三件事：

1. **校验**：边引用的节点必须存在；`START` 至少要有一条出边。图没连完整会在编译期暴露，而不是运行到一半才崩。
2. **产出 `CompiledGraph`**：暴露 `invoke` / `stream` / `ainvoke` 执行；只有配了 checkpointer，才有 `get_state` / `update_state` / 历史回放。
3. **应用运行参数**：`checkpointer`、`interrupt_before` / `interrupt_after`、`recursion_limit`（默认 25，循环图必须盯这个数）。

调试三板斧：

```python
graph.get_graph().draw_mermaid()                        # 看结构
graph.get_state(config)                                 # 看暂停点与当前状态
graph.stream(state, config, stream_mode="updates")      # 看每个 superstep 的增量
```

### 1.6 checkpointer：持久化与 thread_id

**是什么**：checkpointer 在每个 superstep 后把「完整状态 + 元数据 + 下一步」存成一个 checkpoint。

**解决什么问题**：进程重启、服务多实例、人工审批跨时段，都要求「图跑到一半的状态不丢」。

**thread_id**：会话隔离的钥匙。`config = {"configurable": {"thread_id": "ticket-001"}}`——同一 thread_id 续跑，不同 thread_id 完全隔离。这就是 M4 讲的 thread_id 隔离在图上的落地，也是「刷新浏览器不丢会话」的实现：前端重连带回 thread_id，后端 `get_state` 恢复、`invoke` 续跑。

生产选型表：

| checkpointer | 存储 | 跨进程重启 | 并发 | 适用场景 | 备注 |
|--------------|------|------------|------|----------|------|
| MemorySaver | 进程内存 | 否 | 单进程 | 开发调试、单进程 demo、测试 | 1.x 正式名 `InMemorySaver`，`MemorySaver` 为兼容别名 |
| SqliteSaver | 单文件 SQLite | 单机可恢复 | 写锁受限 | 单机小工具、边缘部署、个人服务 | 别放 NFS / 网络盘；多 worker 写会锁库 |
| PostgresSaver | PostgreSQL | 是 | 连接池 | 生产多实例部署 | 需配连接池；历史 thread 定期清理，别只存不删 |

生产红线：MemorySaver 的数据在进程退出即消失，任何「重启后还要找得到会话」的需求都不能用它。M12 部署篇会把 PostgresSaver 接进 FastAPI。

### 1.7 Command 与 interrupt：状态 + 路由合一、人工介入

**Command**：让节点返回的不只是状态更新，还能决定去向。

```python
from langgraph.types import Command

def review(state):
    if state["score"] >= 0.8:
        return Command(goto="publish", update={"reviewed": True})
    return Command(goto="revise", update={"feedback": "引用不全"})
```

用了 `Command` 的节点不要再挂条件边——路由二选一，别混用。

**interrupt**：图内人工介入原语。节点内调用 `interrupt(payload)`：

1. 图立即暂停，payload 抛给调用方（`result["__interrupt__"]`），状态已落盘；
2. 人工在外部系统（UI、IM、审批后台）做决定；
3. 调用方 `graph.invoke(Command(resume=决定值), config)`，图从暂停处续跑，`interrupt()` 的返回值就是决定值。

```python
def approval(state):
    decision = interrupt({"draft": state["draft"], "说明": "请审批后继续"})
    return {"approved": decision["approved"]}
```

两个必须记住的事实：

- **interrupt 必须配 checkpointer**，否则运行期直接报错——没地方存暂停状态，恢复就无从谈起。
- **resume 时节点从函数开头重新执行**，`interrupt` 调用点之前的代码会跑第二遍。写日志、发消息这类副作用必须放在 `interrupt` 之后，或做幂等。这是 interrupt 最容易被忽视的坑。

另有编译期静态断点 `interrupt_before=["节点名"]`：只暂停不交互，用于观测或人工确认后 `invoke(None, config)` 放行。节点内 `interrupt()` 是生产主流，因为它能把人工输入的值带回图里参与后续路由。

### 1.8 子图：把复杂流程封装成节点

子图就是一张编译好的图，当普通节点挂到父图上：

```python
sub = sub_builder.compile()
parent_builder.add_node("research", sub)  # 子图直接作为节点
```

state 共享规则：父图与子图 schema 有相同 key 时自动共享；没有的 key 互不可见。想让子图收窄输入 / 输出，就在父图里包一层转换函数手动调用：

```python
def call_sub(state):
    out = sub.invoke({"query": state["question"]})  # 手动调用，显式传参
    return {"answer": out["answer"]}
```

两种挂法的区别：直接挂节点，子图共享父图 state 与 checkpointer（子图 checkpoint 落在父图命名空间下，可观测）；手动调用只传显式参数，父图看不到子图内部状态。生产里「复用 + 可观测」选前者，「隔离 + 收窄契约」选后者。

### 1.9 版本差异：langgraph 0.2 与 1.x 导入路径

| 导入项 | langgraph 0.2（老项目） | langgraph 1.x |
|--------|--------------------------|----------------|
| `StateGraph` / `START` / `END` | `from langgraph.graph import StateGraph, START, END` | 完全相同 |
| `add_messages` | `from langgraph.graph.message import add_messages` | 完全相同 |
| `Command` | `from langgraph.types import Command`（0.2 早期部分小版本在 `langgraph.graph` 下，以官网最新文档为准） | `from langgraph.types import Command` |
| `interrupt` | `from langgraph.types import interrupt`（0.2.20+） | 完全相同 |
| `MemorySaver` | `from langgraph.checkpoint.memory import MemorySaver` | 相同；1.x 另有正式名 `InMemorySaver` |
| `SqliteSaver` / `PostgresSaver` | `langgraph.checkpoint.sqlite` / `langgraph.checkpoint.postgres` | 完全相同 |
| `create_react_agent` | `from langgraph.prebuilt import create_react_agent` | 相同（即 M5 `create_agent` 的内部实现） |

迁移说明：0.2 → 1.x 主体 API 兼容，破坏集中在弃用项清理。老项目升级三步：① 锁版本跑通现有测试；② 全局搜旧导入逐个对齐上表；③ 关注 `checkpoint_ns`、`interrupt` 等内部 API 的弃用警告，以官网最新文档为准。

## 二、动手实践

### 2.0 环境准备

```bash
python -m venv venv
# Windows（CMD / PowerShell）
venv\Scripts\activate
# Windows（Git Bash）/ macOS / Linux
source venv/Scripts/activate 2>/dev/null || source venv/bin/activate

# LangGraph 1.x 线（本文默认）
pip install -i https://mirrors.aliyun.com/pypi/simple/ "langgraph>=1.0,<2.0" langchain-openai python-dotenv

# 若留在 langgraph 0.2.x：
pip install -i https://mirrors.aliyun.com/pypi/simple/ "langgraph>=0.2,<0.3" langchain-openai python-dotenv
```

项目目录（四个文件对应四个步骤，均可独立运行）：

```text
m6-langgraph/
├── .env                # 密钥，进 .gitignore
├── .gitignore
├── react_graph.py      # 步骤 1：手搓 ReAct 循环图
├── workflow.py         # 步骤 2：检索→草拟→审核→发布
├── approval.py         # 步骤 3：人工审批 + 断点恢复
└── parent_graph.py     # 步骤 4：子图封装（依赖 react_graph.py）
```

`.env` 与 `.gitignore` 同 M5 2.0 节（密钥只进 `.env`，`.env` 与 `venv/` 写进 `.gitignore`）。模型替换（DeepSeek / GLM / Qwen / Ollama，改 `base_url` + 模型名）同样适用，把各文件里的 `ChatOpenAI(model="gpt-4o-mini", ...)` 换掉即可。

### 步骤 1：手搓 ReAct 循环图

**目标**：不用 `create_react_agent`，用 StateGraph 四要素把 M2 手写循环复刻成图——这是打开框架黑盒的最好方式。

**操作**：新建 `react_graph.py`。

```python
"""M6 步骤 1：手搓 ReAct 循环图——create_react_agent 的内部长这样"""
import ast
import operator
import re
from typing import Annotated, TypedDict

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.messages import HumanMessage, ToolMessage
from langchain_core.tools import tool
from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages

load_dotenv()


# 要素 1：State——共享内存，reducer 决定合并规则
class State(TypedDict):
    messages: Annotated[list, add_messages]  # 消息按 id 追加 / 更新，不覆盖


WEATHER_DB = {"北京": "晴，26°C", "上海": "多云，29°C", "深圳": "阵雨，31°C"}
_ALLOWED_OPS = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
}


@tool
def get_weather(city: str) -> str:
    """查询指定城市的实时天气。city 为中文城市名，例如：上海。"""
    if not re.fullmatch(r"[\u4e00-\u9fff]{2,10}", city or ""):
        return "参数不合法：city 应为 2-10 个中文字符"
    return WEATHER_DB.get(city, f"未收录城市「{city}」，当前支持：{'、'.join(WEATHER_DB)}")


def _safe_eval(node):
    """ast 白名单求值：只放行数字与四则运算，拒绝 eval 式任意代码执行"""
    if isinstance(node, ast.Expression):
        return _safe_eval(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.BinOp) and type(node.op) in _ALLOWED_OPS:
        return _ALLOWED_OPS[type(node.op)](_safe_eval(node.left), _safe_eval(node.right))
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, ast.USub):
        return -_safe_eval(node.operand)
    raise ValueError("表达式含不允许的语法")


@tool
def calculator(expression: str) -> str:
    """计算算术表达式。仅支持数字与 + - * / 和括号，例如：99*99。"""
    if not re.fullmatch(r"[0-9+\-*/().\s]+", expression or ""):
        return "参数不合法：仅允许数字与 + - * / ( ) 和空格"
    try:
        return str(_safe_eval(ast.parse(expression, mode="eval")))
    except Exception as exc:
        return f"计算失败：{exc}"


TOOLS = {t.name: t for t in (get_weather, calculator)}
llm = ChatOpenAI(model="gpt-4o-mini", temperature=0).bind_tools([get_weather, calculator])


# 要素 2：Node——普通函数，返回局部更新
def call_model(state: State):
    response = llm.invoke(state["messages"])
    return {"messages": [response]}


def run_tools(state: State):
    last = state["messages"][-1]
    outputs = []
    for call in last.tool_calls:  # 一次可能带多个 tool_call（并行调用）
        name, args = call["name"], call["args"] or {}
        print(f"  [run_tools] {name}({args})")
        if name not in TOOLS:
            content = f"未知工具：{name}"
        else:
            content = TOOLS[name].invoke(args)  # @tool 已含参数校验
        outputs.append(ToolMessage(content=str(content), tool_call_id=call["id"]))
    return {"messages": outputs}  # 交给 add_messages 追加


# 要素 3：Edge——固定边 + 条件边
def route(state: State):
    last = state["messages"][-1]
    return "tools" if getattr(last, "tool_calls", None) else END


def build_research_graph():
    builder = StateGraph(State)
    builder.add_node("model", call_model)
    builder.add_node("tools", run_tools)
    builder.add_edge(START, "model")               # 固定边
    builder.add_conditional_edges("model", route)  # 条件边
    builder.add_edge("tools", "model")             # 固定边：循环回路
    return builder.compile(checkpointer=MemorySaver())  # 要素 4：compile


if __name__ == "__main__":
    graph = build_research_graph()
    config = {"configurable": {"thread_id": "m6-react-1"}}

    print("=== 图结构（Mermaid）===")
    print(graph.get_graph().draw_mermaid())

    result = graph.invoke(
        {"messages": [HumanMessage(content="上海天气怎么样？再帮我算 99*99")]}, config
    )
    print("\n=== 消息序列 ===")
    for m in result["messages"]:
        calls = getattr(m, "tool_calls", None)
        if calls:
            print(f"[{m.type}] tool_calls={[(c['name'], c['args']) for c in calls]}")
        else:
            print(f"[{m.type}] {m.content}")

    print("\n=== checkpointer 验证 ===")
    snapshot = graph.get_state(config)
    print("checkpoint thread_id:", snapshot.config["configurable"]["thread_id"])
    print("下一步 next:", snapshot.next)
    print("累计消息数:", len(snapshot.values["messages"]))
```

**预期输出**：

```text
=== 图结构（Mermaid）===
graph TD
    __start__([__start__]) --> model
    model --> tools
    model --> __end__([__end__])
    tools --> model

=== 消息序列 ===
  [run_tools] get_weather({'city': '上海'})
  [run_tools] calculator({'expression': '99*99'})
[human] 上海天气怎么样？再帮我算 99*99
[ai] tool_calls=[('get_weather', {'city': '上海'}), ('calculator', {'expression': '99*99'})]
[tool] 多云，29°C
[tool] 9801
[ai] 上海现在多云，气温 29°C；99*99 等于 9801。

=== checkpointer 验证 ===
checkpoint thread_id: m6-react-1
下一步 next: ()
累计消息数: 6
```

**输出解读**：Mermaid 里 `model` 节点有两条出边（条件路由到 `tools` 或 `__end__`），`tools` 有一条回边——这就是 ReAct 循环的图形态；消息序列与 M5 `create_agent` 的输出逐条同构，证明预构建 Agent 内部就是这么一张图，框架没有魔法；`run_tools` 的打印证明两个 tool_call 被同一个节点批量执行后一次性回填；checkpointer 验证证明每个 superstep 后状态已落盘，`next` 为空元组说明图已到达终态。

**常见错误**：
- 图跑完消息只剩 2 条：`State.messages` 没写 `Annotated[list, add_messages]`，字段被整体覆盖（对应坑表第 1 条）。
- `GraphRecursionError`：`route` 永远返回 `"tools"`（比如模型反复调同一工具），检查条件边逻辑与 `recursion_limit`。

### 步骤 2：多步工作流——检索 → 草拟 → 审核 → 发布

**目标**：用条件边实现质量门槛（低于阈值退回修订）与有界循环（超过次数强制发布）。

**操作**：新建 `workflow.py`。检索器与 M5 相同（保证本文件独立可运行，生产换成 M3 的 FAISS retriever）。

```python
"""M6 步骤 2：检索→草拟→审核→发布，质量门槛条件边 + 有界修订循环"""
import operator
import os
import re
from typing import Annotated, List, TypedDict

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.documents import Document
from langchain_core.prompts import ChatPromptTemplate
from langchain_core.retrievers import BaseRetriever
from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, START, StateGraph

load_dotenv()

DOCS = [
    Document(page_content="LangChain 1.x 用 create_agent 作为统一 Agent 入口，内部基于 LangGraph 的 StateGraph 实现 ReAct 循环。", metadata={"source": "docs/langchain-1x.md"}),
    Document(page_content="LCEL 使用管道运算符 | 组合 Runnable 组件，自动获得流式、批处理、异步与重试四种能力。", metadata={"source": "docs/lcel.md"}),
    Document(page_content="LangGraph 的 checkpointer 把图状态持久化，配合 thread_id 实现跨进程重启的会话恢复。", metadata={"source": "docs/langgraph.md"}),
    Document(page_content="RAG 标准链路包含文档加载、切分、向量化、检索、重排、生成六个阶段，评估可用 RAGAS。", metadata={"source": "docs/rag.md"}),
]


class KeywordRetriever(BaseRetriever):
    """与 M5 相同的零成本检索器，接口与 M3 的 FAISS retriever 一致"""

    top_k: int = 3
    docs: List[Document]

    def _get_relevant_documents(self, query: str, *, run_manager=None) -> List[Document]:
        terms = {t for t in re.findall(r"[a-z0-9\u4e00-\u9fff]+", query.lower()) if len(t) >= 2}
        scored = []
        for idx, doc in enumerate(self.docs):
            text = doc.page_content.lower()
            hits = sum(text.count(t) for t in terms)
            if hits > 0:
                scored.append((hits, idx, doc))
        scored.sort(key=lambda x: -x[0])
        return [doc for _, _, doc in scored[: self.top_k]]


retriever = KeywordRetriever(docs=DOCS, top_k=3)
llm = ChatOpenAI(model="gpt-4o-mini", temperature=0)

QUALITY_THRESHOLD = 0.8
MAX_ATTEMPTS = 2


class WorkflowState(TypedDict):
    question: str
    docs: list                                  # 无 reducer：每次整体替换
    draft: str                                  # 无 reducer：新草稿覆盖旧草稿
    score: float                                # 无 reducer：最新得分覆盖
    feedback: str
    attempts: int                               # 循环计数器：防死循环的关键
    audit_log: Annotated[list[str], operator.add]  # 只追加
    published: str


def retrieve(state: WorkflowState):
    docs = retriever.invoke(state["question"])
    return {"docs": docs, "audit_log": [f"检索到 {len(docs)} 篇资料"]}


def draft(state: WorkflowState):
    feedback_block = (
        f"上一轮审核未通过（得分 {state.get('score', 0)}）：{state['feedback']}。请逐条改进。"
        if state.get("feedback")
        else ""
    )
    prompt = ChatPromptTemplate.from_messages([
        ("system", "你是技术编辑。依据资料写 100-200 字中文摘要，引用资料用 [n] 标注，每篇资料至少被引用一次。{feedback_block}"),
        ("human", "资料：\n{context}\n\n问题：{question}"),
    ])
    messages = prompt.format_messages(
        feedback_block=feedback_block,
        context="\n\n".join(f"[{i + 1}] {d.page_content}" for i, d in enumerate(state["docs"])),
        question=state["question"],
    )
    response = llm.invoke(messages)
    round_no = state.get("attempts", 0) + 1
    return {"draft": response.content, "audit_log": [f"第 {round_no} 轮草拟完成"]}


def cited_all(draft: str, docs: list) -> bool:
    cited = {int(n) for n in re.findall(r"\[(\d+)\]", draft)}
    return bool(cited) and cited.issuperset(set(range(1, len(docs) + 1)))


def quality_score(draft: str, docs: list) -> float:
    score = 0.0
    if cited_all(draft, docs):
        score += 0.5                       # 引用覆盖：每篇资料都被标注
    if 50 <= len(draft) <= 500:
        score += 0.2                       # 篇幅达标
    if "未找到" not in draft and "没有检索到" not in draft:
        score += 0.3                       # 没有拒答话术
    return round(score, 2)


def review(state: WorkflowState):
    score = quality_score(state["draft"], state["docs"])
    if score >= QUALITY_THRESHOLD:
        feedback = ""
    elif not cited_all(state["draft"], state["docs"]):
        feedback = "有资料未被引用，请为每篇资料补充 [n] 标注"
    else:
        feedback = "篇幅或完整性不达标，请扩充到 100-200 字"
    return {"score": score, "feedback": feedback, "audit_log": [f"审核得分 {score}"]}


def revise(state: WorkflowState):
    return {"attempts": state.get("attempts", 0) + 1, "audit_log": ["进入修订"]}


def publish(state: WorkflowState):
    # 生产上这里是发布 API 调用；本地演示只写固定白名单目录 outbox/
    out_path = os.path.join("outbox", "report.md")
    os.makedirs("outbox", exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        f.write(f"# {state['question']}\n\n{state['draft']}\n\n得分：{state['score']}｜轮次：{state.get('attempts', 0) + 1}\n")
    return {"published": out_path, "audit_log": [f"已发布到 {out_path}"]}


def review_route(state: WorkflowState):
    if state["score"] >= QUALITY_THRESHOLD or state.get("attempts", 0) >= MAX_ATTEMPTS:
        return "publish"
    return "revise"


def build_workflow():
    builder = StateGraph(WorkflowState)
    builder.add_node("retrieve", retrieve)
    builder.add_node("draft", draft)
    builder.add_node("review", review)
    builder.add_node("revise", revise)
    builder.add_node("publish", publish)
    builder.add_edge(START, "retrieve")
    builder.add_edge("retrieve", "draft")
    builder.add_edge("draft", "review")
    builder.add_conditional_edges("review", review_route, {"publish": "publish", "revise": "revise"})
    builder.add_edge("revise", "draft")  # 修订回路
    builder.add_edge("publish", END)
    return builder.compile(checkpointer=MemorySaver())


if __name__ == "__main__":
    graph = build_workflow()
    config = {"configurable": {"thread_id": "report-001"}}
    final = graph.invoke(
        {"question": "LangChain 与 LangGraph 是什么关系？checkpointer 有什么用？"}, config
    )
    print("最终得分：", final["score"])
    print("发布文件：", final["published"])
    print("审计日志：")
    for line in final["audit_log"]:
        print(" -", line)
```

**预期输出**：

```text
最终得分： 1.0
发布文件： outbox/report.md
审计日志：
 - 检索到 3 篇资料
 - 第 1 轮草拟完成
 - 审核得分 0.5
 - 进入修订
 - 第 2 轮草拟完成
 - 审核得分 1.0
 - 已发布到 outbox/report.md
```

**输出解读**：第一轮得分 0.5——模型没给每篇资料都加 `[n]` 标注（0.5 分拿不到），但篇幅和拒答检查通过（0.2 + 0.3）。`review_route` 发现 0.5 < 0.8 且 attempts 未用尽，路由到 `revise`；`revise` 只做一件事：attempts + 1，把「第几次修订」写进状态；第二轮 prompt 里出现了第一轮的 feedback，模型补齐引用，得分 1.0 走 `publish`。这条 `revise → draft → review` 回路就是「带质量门槛的循环」，`attempts` 是它的保险丝——即使模型永远不达标，第三次 review 也会因 `attempts >= MAX_ATTEMPTS` 强制发布，不会无限循环。

注意：具体得分随模型输出波动。若一轮即得 1.0 属正常（首轮就引全了）；想稳定复现修订路径，可把 `MAX_ATTEMPTS` 调大或在 `review` 里临时加严门槛。

**常见错误**：
- 循环停不下来，最后 `GraphRecursionError`：`review_route` 漏了 attempts 判断，或 `revise` 忘了 +1。
- 修订后 draft 没变化：`feedback_block` 没拼进 prompt——检查 `state.get("feedback")` 初始为空时的分支。

### 步骤 3：人工审批 + 断点恢复

**目标**：完整走一遍「第一次调用暂停 → 模拟人工批准 → resume 续跑」，验证 thread_id、checkpoint 与 `__interrupt__`。

**操作**：新建 `approval.py`。

```python
"""M6 步骤 3：人工审批 + 断点恢复（interrupt / Command / MemorySaver）"""
import operator
import os
from typing import Annotated, TypedDict

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.prompts import ChatPromptTemplate
from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, START, StateGraph
from langgraph.types import Command, interrupt

load_dotenv()

llm = ChatOpenAI(model="gpt-4o-mini", temperature=0)

SENSITIVE_WORDS = ("内部机密", "未公开", "泄露")
QUALITY_THRESHOLD = 0.8
MAX_REVISIONS = 1
DEMO_FORCE_HUMAN_REVIEW = True  # 演示用：强制走人工审批；生产按 risk/score 路由


class ApprovalState(TypedDict):
    topic: str
    draft: str
    risk: str
    score: float
    approved: bool
    reviewer: str
    feedback: str
    revisions: int
    audit_log: Annotated[list[str], operator.add]  # 只追加：审计不能丢历史
    outcome: str


def draft_content(state: ApprovalState):
    prompt = ChatPromptTemplate.from_template("就「{topic}」写一段 80-150 字的中文发布稿，语气正式。")
    return {"draft": llm.invoke(prompt.format(topic=state["topic"])).content, "audit_log": ["草稿生成"]}


def machine_review(state: ApprovalState):
    hits = [w for w in SENSITIVE_WORDS if w in state["draft"]]
    risk = "high" if hits else "low"
    length_ok = 80 <= len(state["draft"]) <= 300
    score = (0.0 if hits else 0.5) + (0.5 if length_ok else 0.0)
    return {
        "risk": risk,
        "score": round(score, 2),
        "audit_log": [f"机审：风险 {risk}（命中 {hits or '无'}），质量分 {round(score, 2)}"],
    }


def human_approval(state: ApprovalState):
    # 注意：interrupt 之前的代码在 resume 时会重跑，副作用一律放 interrupt 之后
    decision = interrupt({
        "draft": state["draft"],
        "risk": state["risk"],
        "score": state["score"],
        "说明": "高风险或低分内容必须人工审批后才可发布",
    })
    approved = bool(decision.get("approved"))
    reviewer = decision.get("reviewer", "unknown")
    return {
        "approved": approved,
        "reviewer": reviewer,
        "feedback": decision.get("reason", ""),
        "audit_log": [f"人工审批：{'批准' if approved else '驳回'}（审批人 {reviewer}）"],
    }


def route_after_review(state: ApprovalState):
    if DEMO_FORCE_HUMAN_REVIEW:
        return "human_approval"
    if state["risk"] == "high" or state["score"] < QUALITY_THRESHOLD:
        return "human_approval"
    return "auto_publish"


def route_after_approval(state: ApprovalState):
    if state["approved"]:
        return "publish"
    if state.get("revisions", 0) >= MAX_REVISIONS:
        return "abandon"
    return "revise"


def auto_publish(state: ApprovalState):
    return {"outcome": "published", "audit_log": ["机审通过，自动发布"]}


def publish(state: ApprovalState):
    # 生产上这里是发布 API 调用；本地演示只写固定白名单目录 outbox/
    out_path = os.path.join("outbox", "approved.md")
    os.makedirs("outbox", exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        f.write(state["draft"])
    return {"outcome": "published", "audit_log": [f"审批通过，已发布到 {out_path}"]}


def revise(state: ApprovalState):
    prompt = ChatPromptTemplate.from_template(
        "就「{topic}」写一段 80-150 字的中文发布稿。上次被驳回，理由：{feedback}。请按理由修改。"
    )
    return {
        "draft": llm.invoke(prompt.format(topic=state["topic"], feedback=state.get("feedback", "未说明"))).content,
        "revisions": state.get("revisions", 0) + 1,
        "audit_log": ["按驳回理由修订"],
    }


def abandon(state: ApprovalState):
    return {"outcome": "abandoned", "audit_log": ["修订次数用尽，工单废弃"]}


def build_approval_graph():
    builder = StateGraph(ApprovalState)
    builder.add_node("draft_content", draft_content)
    builder.add_node("machine_review", machine_review)
    builder.add_node("human_approval", human_approval)
    builder.add_node("auto_publish", auto_publish)
    builder.add_node("publish", publish)
    builder.add_node("revise", revise)
    builder.add_node("abandon", abandon)

    builder.add_edge(START, "draft_content")
    builder.add_edge("draft_content", "machine_review")
    builder.add_conditional_edges(
        "machine_review", route_after_review,
        {"human_approval": "human_approval", "auto_publish": "auto_publish"},
    )
    builder.add_conditional_edges(
        "human_approval", route_after_approval,
        {"publish": "publish", "revise": "revise", "abandon": "abandon"},
    )
    builder.add_edge("revise", "human_approval")  # 修订后重新送人工审
    builder.add_edge("auto_publish", END)
    builder.add_edge("publish", END)
    builder.add_edge("abandon", END)
    return builder.compile(checkpointer=MemorySaver())


if __name__ == "__main__":
    graph = build_approval_graph()
    config = {"configurable": {"thread_id": "ticket-001"}}

    # ---- 第一次 invoke：图跑到人工审批处暂停并落盘 ----
    print("=== 第一次 invoke：跑到人工审批处暂停 ===")
    result = graph.invoke({"topic": "向量数据库选型指南"}, config)
    print("返回键：", sorted(result.keys()))
    for item in result["__interrupt__"]:
        print("__interrupt__.value：", item.value)
    paused = graph.get_state(config)
    print("暂停在节点：", paused.next)
    print("此时 draft：", paused.values["draft"][:40], "...")

    # ---- 模拟人工在审批 UI 点「批准」 ----
    # 生产环境把这个决定换成前端回传的值；手动体验可用 input("批准？(y/n)：")
    print("\n=== 模拟人工在 UI 点「批准」 ===")
    decision = {"approved": True, "reviewer": "admin"}
    print("决定：", decision)

    # ---- resume 续跑：同一 thread_id + Command(resume=...) ----
    print("\n=== resume 续跑 ===")
    final = graph.invoke(Command(resume=decision), config)
    print("最终 outcome：", final.get("outcome"))
    print("审计日志：")
    for line in final["audit_log"]:
        print(" -", line)
    done = graph.get_state(config)
    history = list(graph.get_state_history(config))
    print("终态 next：", done.next, "｜历史 checkpoint 数：", len(history))
```

**预期输出**：

```text
=== 第一次 invoke：跑到人工审批处暂停 ===
返回键： ['__interrupt__', 'approved', 'draft', 'feedback', 'reviewer', 'revisions', 'risk', 'score', 'topic']
__interrupt__.value： {'draft': '向量数据库选型需综合考量数据规模、查询延迟与运维成本……', 'risk': 'low', 'score': 1.0, '说明': '高风险或低分内容必须人工审批后才可发布'}
暂停在节点： ('human_approval',)
此时 draft： 向量数据库选型需综合考量数据规模、查询延迟与运维成本……

=== 模拟人工在 UI 点「批准」 ===
决定： {'approved': True, 'reviewer': 'admin'}

=== resume 续跑 ===
最终 outcome： published
审计日志：
 - 草稿生成
 - 机审：风险 low（命中 无），质量分 1.0
 - 人工审批：批准（审批人 admin）
 - 审批通过，已发布到 outbox/approved.md
终态 next： () ｜历史 checkpoint 数： 4
```

**输出解读**：三个关键证据。第一，第一次 `invoke` 的返回里没有 `outcome`，只有中断前的字段加 `__interrupt__`——图真的停在了 `human_approval`，`paused.next == ('human_approval',)` 是落盘的暂停点。第二，`__interrupt__.value` 就是节点里 `interrupt({...})` 的 payload，它把「待审草稿 + 风险 + 分数」完整抛给了外部审批系统——这就是 Human-in-the-Loop 的数据通道。第三，resume 之后 `audit_log` 里「人工审批：批准」出现在「机审」之后，证明 `interrupt()` 的返回值被写回了状态并参与了路由；`route_after_approval` 读到 `approved=True` 才走向 `publish`。历史 checkpoint 数说明每个 superstep 都落了盘（数值随框架版本可能 ±1，以实际为准）——把进程 kill 掉，用同一 thread_id 再 `invoke(Command(resume=...))` 一样能续跑；把 `MemorySaver` 换成 `SqliteSaver` 即跨进程恢复（见延伸练习 2）。

**常见错误**：
- `interrupt()` 运行期报错（Interrupts require a checkpointer 之类）：`compile()` 时漏了 `checkpointer=MemorySaver()`，没地方存暂停状态。
- resume 后审计日志里「机审」出现两次：interrupt 之前的代码在 resume 时重跑，副作用放错了位置。本文件所有日志都在 `interrupt()` 之后写入，重跑安全。
- resume 报错或像全新会话：`Command(resume=...)` 必须配原 `config`；thread_id 变了等于开了一个新工单。

### 步骤 4：子图封装

**目标**：把步骤 1 的 ReAct 循环图封装成可复用节点，挂进带人工确认的父图。

**操作**：新建 `parent_graph.py`（与 `react_graph.py` 同目录运行）。

```python
"""M6 步骤 4：子图封装——ReAct 循环图作为父图的一个节点"""
import operator
from typing import Annotated, TypedDict

from dotenv import load_dotenv
from langgraph.checkpoint.memory import MemorySaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages
from langgraph.types import Command, interrupt

from react_graph import build_research_graph  # 复用步骤 1 的循环图

load_dotenv()


class ParentState(TypedDict):
    # 与子图 schema 共享的 key：父子图自动流通
    messages: Annotated[list, add_messages]
    question: str
    approved: bool
    outcome: str
    audit_log: Annotated[list[str], operator.add]


def human_gate(state: ParentState):
    decision = interrupt({
        "最新结论": state["messages"][-1].content,
        "说明": "确认研究结论后归档",
    })
    return {
        "approved": bool(decision.get("approved")),
        "audit_log": [f"人工确认：{decision}"],
    }


def archive(state: ParentState):
    return {"outcome": "archived", "audit_log": ["已归档"]}


def build_parent():
    builder = StateGraph(ParentState)
    # 编译好的子图直接当节点挂上去，内部循环对父图透明
    builder.add_node("research", build_research_graph())
    builder.add_node("human_gate", human_gate)
    builder.add_node("archive", archive)
    builder.add_edge(START, "research")
    builder.add_edge("research", "human_gate")
    builder.add_conditional_edges(
        "human_gate", lambda s: "archive" if s["approved"] else END,
        {"archive": "archive", END: END},
    )
    builder.add_edge("archive", END)
    return builder.compile(checkpointer=MemorySaver())


if __name__ == "__main__":
    graph = build_parent()
    config = {"configurable": {"thread_id": "research-ticket-001"}}
    result = graph.invoke(
        {
            "messages": [{"role": "user", "content": "查一下上海天气并计算 99*99"}],
            "question": "上海天气与计算",
        },
        config,
    )
    print("research 子图执行后消息数：", len(result["messages"]))
    print("暂停点：", graph.get_state(config).next)
    final = graph.invoke(Command(resume={"approved": True}), config)
    print("最终 outcome：", final["outcome"])
    print("审计日志：", final["audit_log"])
```

**预期输出**：

```text
  [run_tools] get_weather({'city': '上海'})
  [run_tools] calculator({'expression': '99*99'})
research 子图执行后消息数： 6
暂停点： ('human_gate',)
最终 outcome： archived
审计日志： ['人工确认：{'approved': True}', '已归档']
```

**输出解读**：父图只画了 3 个节点，但 `research` 节点内部是一整张 ReAct 图——子图把认知复杂度关进了节点里，父图一眼能读完；消息数 6 证明 state 通过共享 key（`messages`）自动在父子图之间流动，不需要手工传参；暂停点 `human_gate` 证明 interrupt 在父图层工作，与子图内部的循环互不干扰。若用 `graph.get_state(config, subgraphs=True)` 还能看到子图命名空间下的 checkpoint——生产排查「图停在哪一层」就靠它。

**常见错误**：
- 父图看不到子图写的字段：schema 没有共享 key；要么对齐 schema，要么在父图里包一层转换函数手动调用子图。
- 子图状态没进父 checkpoint：子图 `compile()` 时自带了自己的 checkpointer，状态存到了两处；生产上子图不单独配 checkpointer，由父图统一管理。

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| 节点返回 `{"messages": [...]}` 后历史丢失，只剩最后几条 | State 用普通 dict 或没写 `Annotated[list, add_messages]`，字段被整体覆盖 | State 继承 `TypedDict`，messages 标注 `Annotated[list, add_messages]` |
| `interrupt()` 运行期报错，提示需要 checkpointer | `compile()` 没传 checkpointer，暂停状态无处存 | `builder.compile(checkpointer=MemorySaver())`；生产换 SqliteSaver / PostgresSaver |
| resume 后节点从头重跑，日志 / 消息发了两遍 | interrupt 恢复时节点从函数开头重新执行，`interrupt` 之前的副作用会再跑一次 | 副作用放 `interrupt()` 调用之后，或做幂等（按 id 去重） |
| 条件边报 KeyError 或静默走错分支 | route 返回值与节点名不一致（大小写 / 拼写），且没配 path_map | 节点名用常量共用；或用 `{"go_tools": "tools", END: END}` 显式映射 |
| resume 后状态丢失或像全新会话 | `Command(resume=...)` 带了新的 thread_id | 同一 config 复用；thread_id 业务化（ticket-001），别每次随机 |
| 修订循环跑到 `GraphRecursionError` | 循环没有退出计数器，`recursion_limit`（默认 25）兜底报错 | 加 attempts 计数器 + 强制出口条件 |
| 服务重启后会话全丢 | MemorySaver 是进程内存，不跨进程 | 生产用 SqliteSaver（单机）或 PostgresSaver（多实例） |
| 同一条消息在历史里出现两份 | `messages` 用了 `operator.add` 而不是 `add_messages`，重放时按 id 去重失败 | 消息列表统一 `add_messages`，纯列表累加才用 `operator.add` |

## 四、自检清单

- [ ] 打印 `graph.get_graph().draw_mermaid()`，数出节点数、条件边数与设计一致
- [ ] 把步骤 1 的 `State.messages` 去掉 `Annotated[..., add_messages]`，观察历史丢失，再改回（复现坑表第 1 条）
- [ ] 把步骤 3 的 `checkpointer=MemorySaver()` 删掉，捕捉 interrupt 的报错信息，再改回（复现坑表第 2 条）
- [ ] 用同一 thread_id 先 invoke 到暂停、再 resume，确认 `get_state` 的 `next` 从 `('human_approval',)` 变为 `()`
- [ ] 把步骤 3 的 `MemorySaver` 换成 `SqliteSaver`，写两个脚本模拟「进程退出 → 重启 → 恢复」，验证跨进程续跑
- [ ] 把步骤 2 的 `review_route` 去掉 attempts 判断并把 `MAX_ATTEMPTS` 调到很大，触发 `GraphRecursionError`，再改回（复现坑表第 6 条）
- [ ] 给步骤 3 的 resume 换一个不存在的 thread_id，观察行为并解释原因

## 五、延伸练习

1. **驳回闭环**：把步骤 3 的 `revise` 接到 `route_after_approval` 的驳回分支上，让人工理由进入 `feedback`、修订后重新送审，`MAX_REVISIONS` 设为 2（思路：`revise` 里已拼好 feedback，注意 revisions 计数与 abandon 出口）。
2. **跨进程恢复**：把步骤 3 的 checkpointer 换成 `from langgraph.checkpoint.sqlite import SqliteSaver`（`SqliteSaver.from_conn_string("state.db")`），拆成 `submit.py`（跑到暂停退出）和 `approve.py`（另起进程 resume），体验真实生产的「工单隔天审批」。
3. **审批超时自动升级**：`interrupt` 本身不支持超时。实现一个外部定时器：超过 N 分钟未审批，用同一 thread_id `invoke(Command(resume={"approved": False, "reason": "超时未审批"}))` 注入超时驳回（思路：调度线程 + 共享 thread_id + 幂等校验，防止定时器与真人审批竞争）。

## 六、面试考点

**Q1：reducer 解决什么问题？为什么 messages 能累加而草稿字段被覆盖？**
30 秒骨架：reducer 是字段级的合并函数 `(old, new) -> merged`。`messages` 标注 `add_messages`，新消息按 id 追加 / 更新所以累加；`draft` 无标注，默认 last-write-wins 所以覆盖。并行节点写同一字段时合并语义由 reducer 决定，这是图比手写循环可靠的核心原因。

**Q2：节点内 `interrupt()` 和编译期 `interrupt_before` 有什么区别？**
30 秒骨架：`interrupt_before` 是静态断点，只暂停不交互，用于观测或人工确认后 `invoke(None)` 放行；节点内 `interrupt(payload)` 是动态中断，能把待审数据抛给外部系统，并用 `Command(resume=值)` 把人工决定带回图里参与路由。生产人工审批用后者。

**Q3：checkpointer + thread_id 怎么实现「刷新浏览器不丢会话」？**
30 秒骨架：每个 superstep 后 checkpointer 把完整状态落盘成 checkpoint，key 是 thread_id；前端刷新后重连带回 thread_id，后端 `get_state` 读到暂停点与历史、`invoke` / `Command(resume=...)` 从断点续跑。不同 thread_id 状态完全隔离，这就是 M4 讲的会话隔离在图上的落地。

**Q4：图里的循环怎么防止死循环？**
30 秒骨架：三重保险——状态里放计数器（attempts）配强制出口条件；条件边只返回已注册的节点名；`recursion_limit` 兜底。步骤 2 的质量门槛循环就是「阈值不达标才回退 + attempts 用尽强制放行」。

**Q5：什么时候从链（LCEL）升级到图（LangGraph）？**
30 秒骨架：需要循环、条件分支、状态持久化、人工介入，任一出现就上图。LCEL 是有向无环图，表达不了回环；`create_agent` 内部本身就是一张图，所以 M5 的预构建 Agent 能直接接 checkpointer 与 interrupt。
