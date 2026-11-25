# M2 手写最小 Agent 循环：不依赖任何框架理解 Agent 本质

> 上一模块：[M1 Prompt 工程与结构化输出](M1-Prompt工程与结构化输出.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M3 RAG 全链路与评估](M3-RAG全链路与评估.md)

**模块目标**：学完你能独立完成以下事情——

1. 说清 Agent 的本质循环，并画出 Function Calling 协议时序图（tools 注入 → tool_calls → 本地执行 → tool 消息回喂 → 再请求）
2. 不查文档默写最小 Agent 循环骨架（消息列表、`tool_calls` 判断、`tool` 消息回喂、`max_steps` 保护）
3. 写出带工具注册表、参数校验、错误回喂、并行调用、逐步 trace 打印的工程级循环
4. 解释 `tool_call_id` 配对关系，并能复现不配对时 API 的具体报错
5. 设计并运行一个错误自愈实验，完整观察"模型传错参数 → 校验失败回喂 → 模型自行纠正"的全过程

**前置依赖**：已完成 M1（理解 system/user/assistant/tool 消息角色）；Python 环境与密钥管理见 M0。
**预计用时**：阅读约 35 分钟 + 动手约 3 小时。

---

## 一、知识点详解

### 1.1 Agent 的本质：一个带工具的 while 循环

**是什么**：把"模型决策"和"工具执行"缝进同一个循环——模型看当前上下文，决定是直接回答还是调用工具；你的代码执行工具、把结果回喂进上下文，再请求模型；直到模型不再请求工具，循环终止，输出最终答案。

**解决什么问题**：纯对话模型有三个硬伤——知识有截止时间、不会做精确计算、无法触碰外部系统（数据库、API、文件）。工具调用把"模型的大脑"和"代码的手"连起来：模型负责判断"该做什么"，代码负责"真的做到"。

**不这样做的后果**：如果硬用纯 Prompt 实现同样能力，你要把每一步中间结果手写进 prompt，模型无法获取实时数据、无法执行动作，上下文被中间垃圾塞满，且每一步都在赌模型"记得"之前的约定。Agent 循环把这些机械化：模型只负责决策，状态由代码显式管理。

**内部怎么运转**：

```
        ┌─────────────────────────────────────────────┐
        │                                             │
        ▼                                             │
  [用户问题] ──▶ [模型决策] ──需要工具？──否──▶ [输出最终答案，循环结束]
                        │
                       是
                        ▼
                 [本地执行工具] ──▶ [结果以 tool 消息回喂] ──┘
```

循环体只有四个动作：**观察**（读消息历史）→ **决策**（模型返回 content 或 tool_calls）→ **执行**（本地跑工具）→ **回喂**（结果进消息列表）。终止条件是"模型这一轮没有 tool_calls"；兜底条件是 `max_steps`（防止模型抽风无限调工具烧钱）。

记住这个判断：**框架（LangChain / LangGraph / AutoGen，见 M5/M6/M7）做的事情，本质都是把这个循环包装得更好看、更可观测、更可恢复**。手写一遍，后面看任何框架都会会心一笑。

### 1.2 Function Calling 协议：模型与工具之间的"合同"

**是什么**：请求时把工具的 JSON Schema 随 `tools` 参数注入上下文；模型不执行工具，只在响应里返回"调用意图"（`tool_calls`：工具名 + JSON 参数）；你的代码在本地执行，把结果封装成 `role="tool"` 的消息回喂；然后再次请求，让模型基于工具结果继续。

**时序图**（以"问天气 + 算数"为例）：

```
用户            你的代码(Agent Loop)        模型(LLM)            工具(本地函数)
 │                    │                       │                    │
 │─ "北京天气?算128*46" ─▶│                   │                    │
 │                    │─ messages + tools ──▶│                    │
 │                    │   (工具 schema 注入)   │                    │
 │                    │                       │ 决定调用两个工具    │
 │                    │◀──── tool_calls ─────│                    │
 │                    │  [get_weather, calculator]                │
 │                    │                                       │
 │                    │─ 并行本地执行 ───────────────────────────▶│
 │                    │◀────────────────── 返回值 ───────────────│
 │                    │                                       │
 │                    │─ messages + tool 消息(×2) ─▶│           │
 │                    │   (结果回喂)               │            │
 │                    │                          │ 整合结果      │
 │                    │◀──── 最终回答(无 tool_calls) ────────────│
 │◀──── 自然语言答案 ──│                          │            │
```

**五步协议**（背下这个顺序，面试直接画）：

1. **tools 注入**：请求体带 `tools=[{...JSON Schema...}]`，模型"看见"了有哪些工具可用。
2. **tool_calls 返回**：模型响应 `message.tool_calls = [{id, function.name, function.arguments}]`，其中 `arguments` 是 JSON **字符串**（注意不是 dict）。
3. **本地执行**：解析 arguments JSON，在你自己的进程里调用对应函数——**执行权永远在你手里，模型碰不到你的系统**。
4. **tool 消息回喂**：每条 tool 消息带 `tool_call_id`（回填第 2 步的 id）和 `content`（执行结果的字符串形式）。
5. **再请求**：带着完整消息历史（含助手消息和 tool 消息）再次请求，直到某轮响应没有 `tool_calls`。

**关键事实**：模型全程只产出"意图"（调哪个工具、传什么参数），从不直接运行代码。这是安全边界，也是为什么工具实现（SQL、HTTP、文件操作）可以完全按你的工程标准来写。

### 1.3 原生协议 vs Prompt 技巧式 ReAct：生产为什么优先原生协议

ReAct（Reasoning + Acting）是一种纯 Prompt 技巧：在 prompt 里约定格式，让模型输出 `Thought: ... / Action: 工具名 / Action Input: {...}`，再用正则/字符串解析提取并执行，把 `Observation: ...` 拼回 prompt。

| 维度 | Function Calling（原生协议） | Prompt 技巧式 ReAct |
|------|------------------------------|---------------------|
| 调用意图载体 | API 结构化字段 `tool_calls` | 模型自由生成的文本 |
| 解析可靠性 | API 层保证，schema 可校验 | 靠正则/字符串匹配，格式漂移即崩 |
| 参数正确率 | 高（schema 强约束 + 可校验） | 低（模型容易漏引号、编字段名） |
| 并行调用 | 原生支持（一次多个 tool_calls） | 需自己约定格式，极易解析错 |
| 工具描述注入 | `tools` 参数，模型专门微调过 | 挤在 prompt 里，占用上下文 |
| 适用面 | 所有主流 API（含国产兼容端点） | 模型不支持 FC 时的降级方案 |

**结论**：生产环境优先原生 Function Calling；只有当模型/端点不支持 tools 参数时，才退化到 ReAct，且必须加容错解析（提取失败时重试或要求模型重写）。本模块之后所有内容默认走原生协议。

### 1.4 工具三要素：name / description / parameters

一个工具 schema 由三部分构成，每一部分都直接影响模型的调用准确率。

**name（动宾结构）**：模型靠名字猜用途，动宾结构最清晰。

```python
# 正例：一看就知道干什么、输入是什么
"get_weather"          # 查询天气
"search_logs"          # 检索日志
"get_server_status"    # 查服务器状态

# 反例：模型只能瞎猜，多工具并存时必选错
"tool1"                # 这是什么？
"handler"              # 处理什么？
"data"                 # 什么数据？
```

**description（写清什么时候用）**：三要素里对选择准确率影响最大的一项。好 description 回答三个问题：**做什么**（返回什么）、**什么时候用**（触发场景）、**什么时候不用**（与相邻工具的分界）。

```python
# 反例：信息量≈0，模型在两个工具间只能抛硬币
{"name": "get_server_status", "description": "处理服务器"}

# 正例：场景、边界、返回内容全写清
{
  "name": "get_server_status",
  "description": "查询指定服务器主机的实时健康指标（CPU 使用率、内存使用率、整体状态）。"
                 "仅当用户询问某台机器当前运行状况时使用；"
                 "若用户想看具体报错日志，请改用 search_logs。",
  "parameters": {...}
}
```

**parameters（JSON Schema）**：约束参数名、类型、必填项。写清每个字段的 description 与示例值；用 `required` 标必填；`additionalProperties: False` 可阻止模型乱传多余字段（个别兼容端点不支持时删掉即可，报 schema 相关 400 先查这里）。

```python
# 反例：字段名+含义全靠模型悟
{"expression": {"type": "string"}}

# 正例：类型、必填、说明、示例四件套
{"expr": {"type": "string", "description": "要计算的数学表达式，如 '2*(3+4)'"}}
```

**description 质量对照实验**（跑完再写工具，收益立竿见影）：同一问题、两个工具（一个查机器状态、一个查日志），只改 description，各采样 10 次统计模型的选择分布。保存为 `desc_ab_test.py`：

```python
"""desc_ab_test.py —— description 质量 A/B 对照实验
运行：python desc_ab_test.py（会真实请求模型，注意 token 成本）
"""
import os
from collections import Counter

from dotenv import load_dotenv
from openai import OpenAI

load_dotenv()
client = OpenAI(
    api_key=os.environ["OPENAI_API_KEY"],
    base_url=os.environ.get("OPENAI_BASE_URL", "https://api.openai.com/v1"),
)
MODEL = os.environ.get("MODEL_NAME", "gpt-4o-mini")
QUESTION = "db-01 的 CPU 是不是爆了？帮我看看它现在的状况"

VAGUE_TOOLS = [
    {"type": "function", "function": {
        "name": "get_server_status", "description": "处理服务器",
        "parameters": {"type": "object",
            "properties": {"server_name": {"type": "string"}},
            "required": ["server_name"]}}},
    {"type": "function", "function": {
        "name": "search_logs", "description": "查日志",
        "parameters": {"type": "object",
            "properties": {"service": {"type": "string"}},
            "required": ["service"]}}},
]

PRECISE_TOOLS = [
    {"type": "function", "function": {
        "name": "get_server_status",
        "description": "查询指定服务器主机的实时健康指标（CPU/内存/整体状态）。"
                       "仅当用户询问某台机器当前运行状况时使用。",
        "parameters": {"type": "object",
            "properties": {"server_name": {"type": "string", "description": "服务器短名，如 db-01"}},
            "required": ["server_name"]}}},
    {"type": "function", "function": {
        "name": "search_logs",
        "description": "按服务名检索最近的错误日志条目。"
                       "仅当用户需要查看具体报错内容时使用；"
                       "只关心机器整体健康状况时应改用 get_server_status。",
        "parameters": {"type": "object",
            "properties": {"service": {"type": "string", "description": "服务名，如 db"}},
            "required": ["service"]}}},
]

def ask(tools, n=10):
    picks = Counter()
    for _ in range(n):
        r = client.chat.completions.create(
            model=MODEL, temperature=0.7,  # 部分模型不支持 temperature，报错就删掉这行
            messages=[{"role": "user", "content": QUESTION}], tools=tools)
        calls = r.choices[0].message.tool_calls or []
        picks[calls[0].function.name if calls else "(未调用)"] += 1
    return dict(picks)

if __name__ == "__main__":
    print("模糊 description :", ask(VAGUE_TOOLS))
    print("精确 description :", ask(PRECISE_TOOLS))
```

**预期输出**（典型趋势，具体数字以你的运行为准）：

```text
模糊 description : {'search_logs': 6, 'get_server_status': 3, '(未调用)': 1}
精确 description : {'get_server_status': 9, 'search_logs': 1}
```

**输出解读**：问题问的是"CPU 爆没爆"——机器整体状况，正确工具是 `get_server_status`。模糊 description 下模型近半数选错（甚至不调用），因为两个工具的描述都没有给出场景边界；精确 description 把"什么时候用、什么时候改用别的工具"写死之后，选择分布明显向正确工具收敛。**这就是"description 直接影响选择准确率"的可复现证据**。

### 1.5 tool_choice 三态：控制模型的"调用自由度"

`tool_choice` 决定模型这一轮**可不可以不调工具**：

```python
# 1) auto（默认）：模型自行决定调不调、调哪个
tool_choice="auto"

# 2) required：必须调用至少一个工具（用于"必须先查数据再回答"的强制流程）
tool_choice="required"

# 3) 强制指定某个工具：锁定唯一选择（用于路由、分类等确定性子流程）
tool_choice={"type": "function", "function": {"name": "get_weather"}}

# 补充：none —— 明确禁止调用工具（收尾、纯聊天场景）
tool_choice="none"
```

**坑点提醒**：`required` 模式下模型每一轮都被迫调工具，**不会自己收尾**——你必须在外层控制何时关闭（比如固定步数后切回 `auto`，或业务上已知"查一次就够"时下一步直接不给 tools）。部分国产兼容端点对 `required` 支持不一（可能 400 或被静默忽略），以对应厂商文档为准。

### 1.6 并行工具调用：一次响应，多个 tool_calls

模型可以在**一个响应里**返回多个 `tool_calls`（例如"北京天气怎么样？顺便算一下 128*46"会同时触发 `get_weather` 和 `calculator`）。处理原则四条：

1. **全部执行**：对 `msg.tool_calls` 里的每一个调用都执行，一个不能跳过。
2. **并行执行**：工具之间通常无依赖，用 `ThreadPoolExecutor`（或 asyncio）并行跑，总耗时约等于最慢的一个而不是总和。
3. **一个不漏地回喂**：每个 `tool_call_id` 都要有一条对应的 `role="tool"` 消息，漏一个直接 400（见 1.7）。
4. **顺序对齐**：按 `tool_calls` 的原始顺序回喂，虽然多数端点不强制，但对齐是好习惯，出问题好排查。

核心代码（完整版见步骤 3）：

```python
from concurrent.futures import ThreadPoolExecutor

with ThreadPoolExecutor(max_workers=len(msg.tool_calls)) as pool:
    results = list(pool.map(
        lambda c: execute_tool(c.function.name, c.function.arguments, registry, tools),
        msg.tool_calls))
for c, r in zip(msg.tool_calls, results):
    messages.append({"role": "tool", "tool_call_id": c.id, "content": r})
```

注意：`max_workers=len(msg.tool_calls)` 保证每个调用一个线程；即使模型某轮只返回一个调用，这段代码也自然退化为串行，无需特判。

### 1.7 专节：tool_call_id 配对关系与失配后果

**配对关系**是 Function Calling 里最容易被忽视、但踩雷最准的一条规则：

| 消息 | 关键字段 | 内容 |
|------|----------|------|
| assistant | `tool_calls[i].id` | 模型生成的调用意图，id 形如 `call_abc123`，一次响应内多个 id 互不相同 |
| tool | `tool_call_id` | 必须等于某个**尚未被应答**的 `tool_calls[i].id` |

规则三句话：**每个 tool_call 必须被一条 tool 消息应答；tool 消息的 tool_call_id 必须原样回填，不许自己拼；一个 assistant 消息里的多个 tool_calls 必须全部应答完，才能进入下一轮。**

**失配会报什么错**（三种典型场景，步骤 5 给出可复现代码）：

| 场景 | API 行为 |
|------|----------|
| tool 消息的 `tool_call_id` 写错/不存在（如手拼 `call_999`） | 400，报错形如 `Invalid parameter: messages with role 'tool' must be a response to a preceding message with 'tool_calls'.` |
| 并行 tool_calls 只回喂了一部分 | 400，报错会**点名缺失的 id**，形如 `... The following tool_call_ids did not have response messages: call_b` |
| tool 消息完全不带 `tool_call_id` | 400，缺少必填参数 |

报错原文措辞随厂商和版本略有差异，以实际捕获为准；共同点是：**HTTP 400，且明确指出对不上的 id**——不会静默失败，也不会"猜"你的对应关系。所以生产代码里永远用 `call.id` 回填，永远用 `zip(msg.tool_calls, results)` 对齐，从源头上消灭失配。

### 1.8 错误自愈：把失败也当作信息回喂

**是什么**：工具执行失败（参数校验不过、JSON 解析失败、业务异常）时，**不抛出异常中断循环**，而是把错误描述字符串作为 `tool` 消息回喂给模型；模型读到"我传的参数不对，错在哪"，通常会自行修正参数重试。

**为什么有效**：现代模型在微调阶段见过大量"错误反馈 → 修正"的样本，错误消息本身就是强信号。前提是**错误消息要写好**：说清 schema 要求什么、实际收到了什么、正确示例长什么样——只写"参数错误"四个字，模型只能瞎猜；写"'server_name' is a required property，收到的参数: {"hostname": "db-01"}"，模型一步就能纠正。

**风险与兜底**：错误信息可能被模型当成"事实"写进最终答案；也可能反复重试同一错误。兜底三件套：`max_steps` 强制中止、相同 `(工具名, 参数)` 指纹检测（见延伸练习 1）、关键工具的返回做二次校验。

### 1.9 关键取舍与版本差异

| 点 | 情况 | 写法 / 说明 |
|----|------|-------------|
| openai SDK 1.x（当前主流） | `messages.append(msg)` 可直接追加响应对象 | SDK 会序列化 pydantic 模型；若要落库/打日志，用 `msg.model_dump(exclude_none=True)` 转 dict |
| openai SDK 0.3.x | 已停止维护，API 形状差异大 | 直接升 1.x，不要混用；旧代码里的 `openai.ChatCompletion.create` 全部要改 |
| `tool_choice="required"` | 部分国产兼容端点不支持 | 可能 400 或被忽略，以对应厂商文档为准；不支持时用 prompt 约束代替 |
| 并行 tool_calls | deepseek-chat、qwen-plus 等支持较好 | 弱模型可能一次只返回一个调用——本循环两种形态都兼容，无需改代码 |
| `additionalProperties: False` | 个别端点解析严格 schema 有 bug | 报 schema 相关 400 时，先删这个字段再排查其他原因 |
| reasoning 模型（o 系列等） | 工具调用主流程一致 | 可能附带 reasoning 字段需额外处理，以官网最新文档为准 |
| 本地 Ollama 零成本备选 | 读者本机有 qwen3 系列 | `base_url=http://localhost:11434/v1`，模型名如 `qwen3:8b`；本地模型 tool calling 能力普遍弱于云端 API，实验时多给耐心 |

---

## 二、动手实践

### 2.0 环境准备

安装依赖（阿里云镜像加速，Python 3.10+）：

```bash
pip install -i https://mirrors.aliyun.com/pypi/simple/ openai jsonschema python-dotenv
```

激活虚拟环境（venv 创建详见 M0）：

```bash
# Windows (PowerShell)
venv\Scripts\Activate.ps1
# Windows (Git Bash)
source venv/Scripts/activate
# macOS / Linux
source venv/bin/activate
```

项目目录结构：

```text
m2-agent-demo/
├── .env                 # 密钥（不进 git）
├── .gitignore
├── agent_core.py        # 步骤 1-3：工具 + 注册表 + Agent 循环（本模块核心）
├── heal_experiment.py   # 步骤 4：错误自愈实验
└── id_mismatch_demo.py  # 步骤 5：tool_call_id 失配复现
```

`.env` 样板（默认走 OpenAI；国产模型与 Ollama 只改这两个变量，见步骤 1 说明）：

```env
OPENAI_API_KEY=sk-你的key
OPENAI_BASE_URL=https://api.openai.com/v1
MODEL_NAME=gpt-4o-mini
```

`.gitignore`（安全红线：密钥只进 `.env`，永不入库）：

```gitignore
.env
__pycache__/
venv/
```

### 步骤 1：定义工具与 OpenAI 兼容客户端

**目标**：把"工具三要素"落成代码：mock 数据函数 + JSON Schema + OpenAI 兼容客户端，并支持一键切换国产模型/Ollama。

**操作**：创建 `agent_core.py`，写入客户端与工具定义部分：

```python
"""agent_core.py —— 手写最小 Agent 循环（工程级）
运行：python agent_core.py
依赖：pip install -i https://mirrors.aliyun.com/pypi/simple/ openai jsonschema python-dotenv
"""
import ast
import json
import operator
import os
from concurrent.futures import ThreadPoolExecutor
from typing import Optional

from dotenv import load_dotenv
from jsonschema import ValidationError, validate
from openai import OpenAI

load_dotenv()

# ---------- 客户端：OpenAI 兼容协议，换 base_url + 模型名即可换厂商 ----------
client = OpenAI(
    api_key=os.environ["OPENAI_API_KEY"],
    base_url=os.environ.get("OPENAI_BASE_URL", "https://api.openai.com/v1"),
)
MODEL = os.environ.get("MODEL_NAME", "gpt-4o-mini")
MAX_STEPS = 8  # 死循环保护：最多迭代 8 轮

SYSTEM_PROMPT = (
    "你是一个运维查询助手，可以调用工具获取真实数据。规则："
    "1) 严格按工具 schema 传参，不要编造参数名；"
    "2) 工具返回错误信息时，根据错误修正参数后重试；"
    "3) 拿到足够信息后用简洁中文作答，不再调用工具。"
)

# ---------- 工具 1：安全计算器（AST 白名单求值，禁用 eval） ----------
_BIN_OPS = {ast.Add: operator.add, ast.Sub: operator.sub, ast.Mult: operator.mul,
            ast.Div: operator.truediv, ast.FloorDiv: operator.floordiv,
            ast.Mod: operator.mod, ast.Pow: operator.pow}
_UNARY_OPS = {ast.USub: operator.neg, ast.UAdd: operator.pos}

def _eval_node(node):
    """只放行数字与四则运算节点，其余一律拒绝（防代码注入）。"""
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.BinOp) and type(node.op) in _BIN_OPS:
        left, right = _eval_node(node.left), _eval_node(node.right)
        if isinstance(node.op, ast.Pow) and (abs(left) > 1000 or abs(right) > 100):
            raise ValueError("指数运算超限，拒绝执行")
        return _BIN_OPS[type(node.op)](left, right)
    if isinstance(node, ast.UnaryOp) and type(node.op) in _UNARY_OPS:
        return _UNARY_OPS[type(node.op)](_eval_node(node.operand))
    raise ValueError(f"表达式含不允许的元素: {ast.dump(node)[:80]}")

def calculator(expr: str):
    """计算数学表达式，如 '2*(3+4)' 或 '128*46'。"""
    return _eval_node(ast.parse(expr, mode="eval").body)

# ---------- 工具 2：天气查询（mock 数据） ----------
_WEATHER_DB = {
    "北京": {"temp_c": 17, "condition": "晴", "aqi": 62},
    "上海": {"temp_c": 21, "condition": "多云", "aqi": 78},
    "深圳": {"temp_c": 27, "condition": "阵雨", "aqi": 45},
}

def get_weather(city: str):
    """查询指定城市的实时天气（mock）。"""
    if city not in _WEATHER_DB:
        raise ValueError(f"未收录城市 '{city}'，目前支持: {list(_WEATHER_DB)}")
    return {"city": city, **_WEATHER_DB[city]}

# ---------- 工具 schema：注入给模型的"合同" ----------
TOOLS_SCHEMA = [
    {"type": "function", "function": {
        "name": "get_weather",
        "description": "查询指定城市的实时天气（温度、天气状况、AQI）。仅当用户询问某个城市的天气时使用。",
        "parameters": {
            "type": "object",
            "properties": {"city": {"type": "string", "description": "城市名，如：北京"}},
            "required": ["city"],
            "additionalProperties": False,  # 个别端点不支持可删
        }}},
    {"type": "function", "function": {
        "name": "calculator",
        "description": "计算数学表达式（支持 + - * / // % ** 与括号），如 '2*(3+4)'。仅当需要精确数值计算时使用。",
        "parameters": {
            "type": "object",
            "properties": {"expr": {"type": "string", "description": "要计算的表达式字符串"}},
            "required": ["expr"],
            "additionalProperties": False,
        }}},
]

# ---------- 注册表：工具名 -> 本地函数 ----------
TOOL_REGISTRY = {
    "get_weather": get_weather,
    "calculator": calculator,
}
```

**国产模型 / Ollama 替换说明**（OpenAI 兼容，只改 `.env`，代码零改动）：

```text
DeepSeek : OPENAI_BASE_URL=https://api.deepseek.com/v1                 MODEL_NAME=deepseek-chat
智谱 GLM : OPENAI_BASE_URL=https://open.bigmodel.cn/api/paas/v4       MODEL_NAME=glm-4-air
通义 Qwen: OPENAI_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1  MODEL_NAME=qwen-plus
Ollama   : OPENAI_BASE_URL=http://localhost:11434/v1                  MODEL_NAME=qwen3:8b
```

**预期输出**：无（本步只定义不执行）。

**输出解读**：`TOOLS_SCHEMA` 就是 1.4 节"工具三要素"的落地——name 动宾、description 带场景边界、parameters 带 required；`TOOL_REGISTRY` 把"模型看到的工具名"映射到"你进程里的真函数"，这是 dispatch 的地基。

**常见错误**：
- `KeyError: 'OPENAI_API_KEY'`——`.env` 没建或没配 key；检查文件是否在运行目录下、`load_dotenv()` 是否在取值之前调用。
- 国产端点报连接错误——`base_url` 拼错或漏了 `/v1`；各家地址以官网文档为准，会不定期调整。

### 步骤 2：工具注册表 dispatch + 参数校验 + 异常兜底

**目标**：实现 `execute_tool`——任何失败（工具不存在、JSON 非法、参数校验不过、执行抛异常）都转换成字符串返回，供回喂给模型自愈，绝不中断循环。

**操作**：在 `agent_core.py` 中 `TOOL_REGISTRY` 之后追加：

```python
# ---------- dispatch：分发 + 参数校验 + 异常兜底 ----------
def _schema_of(name: str, tools: list) -> dict:
    for t in tools:
        if t["function"]["name"] == name:
            return t["function"]["parameters"]
    return {}

def execute_tool(name: str, arguments_json: str,
                 registry: dict, tools: list) -> str:
    """执行工具并把一切失败转成字符串（回喂给模型自愈，而不是抛异常中断）。"""
    if name not in registry:
        return f"错误：未注册的工具 '{name}'。可用工具: {sorted(registry)}"

    try:
        args = json.loads(arguments_json or "{}")
    except json.JSONDecodeError as e:
        return f"错误：arguments 不是合法 JSON（{e.msg}）。请按 schema 重新输出参数。"

    schema = _schema_of(name, tools)
    try:
        validate(instance=args, schema=schema)  # 类型/必填/枚举/额外字段校验
    except ValidationError as e:
        field = "/".join(str(p) for p in e.absolute_path) or "(根)"
        return (f"参数校验失败：{e.message}（字段: {field}）。"
                f"请严格按 schema 传参后重试。收到的参数: "
                f"{json.dumps(args, ensure_ascii=False)}")

    try:
        result = registry[name](**args)
    except Exception as e:  # 工具内部异常也回喂，让模型知道"这条路走不通"
        return f"工具执行异常：{type(e).__name__}: {e}"

    if isinstance(result, (dict, list)):
        return json.dumps(result, ensure_ascii=False)
    return str(result)
```

在文件末尾加一段自测（正式循环在步骤 3 加，先单独验证 dispatch）：

```python
if __name__ == "__main__":
    # 自测 1：正常调用
    print(execute_tool("calculator", '{"expr": "128*46"}', TOOL_REGISTRY, TOOLS_SCHEMA))
    # 自测 2：参数校验失败（漏传 city）
    print(execute_tool("get_weather", '{}', TOOL_REGISTRY, TOOLS_SCHEMA))
    # 自测 3：工具不存在
    print(execute_tool("delete_db", '{}', TOOL_REGISTRY, TOOLS_SCHEMA))
    # 自测 4：业务异常（城市未收录）
    print(execute_tool("get_weather", '{"city": "月球"}', TOOL_REGISTRY, TOOLS_SCHEMA))
```

**预期输出**：

```text
5888
参数校验失败：'city' is a required property（字段: (根)）。请严格按 schema 传参后重试。收到的参数: {}
错误：未注册的工具 'delete_db'。可用工具: ['calculator', 'get_weather']
工具执行异常：ValueError: 未收录城市 '月球'，目前支持: ['北京', '上海', '深圳']
```

**输出解读**：四种失败全部转成了**带修复指引的字符串**——第 2 行告诉模型缺 `city`，第 4 行告诉它可用城市列表。这些字符串回喂进上下文后，就是 1.8 节错误自愈的"药引"。注意 dispatch 层永远不抛异常：回喂错误比中断循环更有利于任务完成。

**常见错误**：
- 第 3 行没出现反而抛了 `jsonschema` 相关异常——`TOOLS_SCHEMA` 与 `registry` 传混了，两个参数要来自同一套工具。
- 计算器收到 `"expr": "os.system('...')"` 返回"含不允许的元素"——这是白名单在正常工作，不是 bug，不要为了"跑通"把它改成 `eval`。

### 步骤 3：工程级 Agent 循环（核心，建议默写）

**目标**：把协议五步落成 `run_agent`：消息历史管理、`tool_calls` 判断、并行执行、`tool_call_id` 回喂、`max_steps` 保护、每步 trace 打印。

**操作**：把 `agent_core.py` 末尾的自测 `__main__` 块替换为：

```python
# ---------- Agent 主循环 ----------
def run_agent(question: str,
              tools: Optional[list] = None,
              registry: Optional[dict] = None,
              max_steps: int = MAX_STEPS,
              verbose: bool = True) -> str:
    tools = tools if tools is not None else TOOLS_SCHEMA
    registry = registry if registry is not None else TOOL_REGISTRY

    messages = [
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": question},
    ]

    for step in range(1, max_steps + 1):
        # 1) 带 tools 请求模型
        resp = client.chat.completions.create(
            model=MODEL, messages=messages, tools=tools, tool_choice="auto")
        msg = resp.choices[0].message

        # 2) 关键：助手消息（含 tool_calls）必须原样入列，否则下一步模型"失忆"
        messages.append(msg)

        if verbose:
            print(f"\n[step {step}/{max_steps}] finish_reason={resp.choices[0].finish_reason}")

        # 3) 没有 tool_calls -> 模型给出最终答案，循环结束
        if not msg.tool_calls:
            if verbose:
                print(f"[step {step}] 无 tool_calls，模型给出最终答案")
            return msg.content or ""

        if verbose:
            for c in msg.tool_calls:
                print(f"[step {step}] 请求调用 {c.function.name}({c.function.arguments})")

        # 4) 并行执行本轮全部 tool_calls（失败也返回字符串，不中断）
        with ThreadPoolExecutor(max_workers=len(msg.tool_calls)) as pool:
            results = list(pool.map(
                lambda c: execute_tool(c.function.name, c.function.arguments, registry, tools),
                msg.tool_calls))

        # 5) 按同一批 tool_call_id 一个不漏地回喂
        for c, r in zip(msg.tool_calls, results):
            if verbose:
                print(f"[tool] {c.function.name} -> {r}")
            messages.append({"role": "tool", "tool_call_id": c.id, "content": r})

    return f"已达最大步数 {max_steps}，任务中止（防止死循环烧钱）。"


if __name__ == "__main__":
    # 问一个需要两个工具协作的问题，观察并行调用
    print(run_agent("北京现在天气怎么样？顺便算一下 128*46"))
```

**预期输出**：

```text
[step 1/8] finish_reason=tool_calls
[step 1/8] 请求调用 get_weather({"city": "北京"})
[step 1/8] 请求调用 calculator({"expr": "128*46"})
[tool] get_weather -> {"city": "北京", "temp_c": 17, "condition": "晴", "aqi": 62}
[tool] calculator -> 5888

[step 2/8] finish_reason=stop
[step 2/8] 无 tool_calls，模型给出最终答案
北京现在晴，气温 17°C，空气质量良（AQI 62）。另外，128*46 = 5888。
```

**输出解读**（逐行拆解机制）：

- 第 1 行 `finish_reason=tool_calls`：模型没有直接回答，而是发起了调用意图——这是循环继续的信号。
- 第 2-3 行：**两个调用出现在同一个响应里**，即并行 tool_calls；`arguments` 是 JSON 字符串，由 `execute_tool` 解析。
- 第 4-5 行：本地并行执行的结果，dict 被序列化为 JSON 字符串、数字转为 `"5888"`，这就是回喂的 `content`。
- 第 7 行 `finish_reason=stop` 且无 `tool_calls`：模型已拿到工具结果，整合为自然语言回答——**这就是 Agent 的终止条件**。
- 最后一行：`run_agent` 的返回值，即用户看到的最终答案。

补充说明：不同模型/温度下，模型也可能分两轮串行调用（先天气、再算数），这同样正确——循环对串行/并行两种形态天然兼容。若想提高并行概率，问题里明确给出两个相互独立的子任务（如本例）。

**常见错误**：
- 返回 `None`：`msg.content` 在"有 tool_calls 的轮次"可能为 None，本代码用 `if not msg.tool_calls` 守卫 + `or ""` 兜底，不会走到那步。
- 400 报错说 tool 消息没对应调用：`messages.append(msg)` 被漏掉或挪到了 `tool_calls` 判断之后——顺序必须是"先追加助手消息，再回喂 tool 消息"。

### 步骤 4：错误自愈实验——故意传错参数，看模型如何纠正

**目标**：复现 1.8 节机制：schema 与 description 措辞不一致（description 说参数叫 `hostname`，schema 里却叫 `server_name`）诱导模型第一次传错参数名，观察"校验失败 → 回喂 → 模型自行纠正"的完整路径。

**操作**：创建 `heal_experiment.py`（复用 `agent_core` 的循环，只换一套工具）：

```python
"""heal_experiment.py —— 错误自愈实验
故意制造"description 与 schema 措辞不一致"，诱导模型首轮传错参数名，
观察校验失败回喂后模型如何自行纠正。
运行：python heal_experiment.py
"""
from agent_core import run_agent

_HOSTS = {
    "web-01":   {"cpu_pct": 34, "mem_pct": 58, "status": "healthy"},
    "db-01":    {"cpu_pct": 91, "mem_pct": 76, "status": "warning"},
    "cache-01": {"cpu_pct": 12, "mem_pct": 41, "status": "healthy"},
}

def get_server_status(server_name: str):
    """查询服务器实时健康状态（mock）。"""
    if server_name not in _HOSTS:
        raise ValueError(f"未知主机 '{server_name}'，可用主机: {list(_HOSTS)}")
    return {"server_name": server_name, **_HOSTS[server_name]}

# 故意埋雷：description 里说参数叫 hostname，schema 里却叫 server_name
OPS_TOOLS = [
    {"type": "function", "function": {
        "name": "get_server_status",
        "description": "查询指定服务器的实时健康状态（CPU/内存/整体状态）。"
                       "入参 hostname 为主机短名，如 'db-01'。",
        "parameters": {
            "type": "object",
            "properties": {"server_name": {"type": "string", "description": "服务器短名"}},
            "required": ["server_name"],
            "additionalProperties": False,
        },
    }},
]
OPS_REGISTRY = {"get_server_status": get_server_status}

if __name__ == "__main__":
    print(run_agent("帮我看看 db-01 现在健康吗？",
                    tools=OPS_TOOLS, registry=OPS_REGISTRY))
```

**预期输出**：

```text
[step 1/8] finish_reason=tool_calls
[step 1/8] 请求调用 get_server_status({"hostname": "db-01"})
[tool] get_server_status -> 参数校验失败：'server_name' is a required property（字段: (根)）。请严格按 schema 传参后重试。收到的参数: {"hostname": "db-01"}

[step 2/8] finish_reason=tool_calls
[step 2/8] 请求调用 get_server_status({"server_name": "db-01"})
[tool] get_server_status -> {"server_name": "db-01", "cpu_pct": 91, "mem_pct": 76, "status": "warning"}

[step 3/8] finish_reason=stop
[step 3/8] 无 tool_calls，模型给出最终答案
db-01 当前状态为 warning：CPU 91%、内存 76%，负载偏高，建议尽快排查。
```

**输出解读**：step 1 模型被 description 误导，传了 `hostname`；`jsonschema` 校验发现缺 `server_name` 且多了 `hostname`（若报错文案是 `Additional properties are not allowed ('hostname' was unexpected)` 也正常，以实际抛出为准），错误被**转成 tool 消息回喂**而不是抛异常；step 2 模型读到错误后自行把参数名纠正为 `server_name`，一次成功；step 3 拿到真实数据，输出整合答案。**整个纠错过程没有你写一行"重试逻辑"——这就是错误自愈**。

注意：若你的模型首轮就直接传对（读 schema 读得仔细），说明它没被埋雷骗到——把 description 里的误导写得更明显（比如直接写"参数名：hostname"）即可稳定复现；自愈路径本身不变。

**常见错误**：
- 模型连续两三轮都传错：system prompt 里没写"工具返回错误时修正参数重试"，或错误消息太简略；把 `SYSTEM_PROMPT` 的第 2 条规则加上再试。
- 没有 `run_agent` 被导入：确认 `agent_core.py` 与本文件在同一目录，且从该目录运行 `python heal_experiment.py`。

### 步骤 5：失配复现——删掉/写错 tool_call_id，看 API 报什么错

**目标**：亲手触发 1.7 节的两种 400，把报错原文钉在脑子里，以后半夜被告警吵醒能一眼认出来。

**操作**：创建 `id_mismatch_demo.py`：

```python
"""id_mismatch_demo.py —— 复现 tool_call_id 失配的 API 报错
只发请求、不执行工具，成本极低。复现完就删，别把错误写法留在生产代码里。
运行：python id_mismatch_demo.py
"""
from openai import BadRequestError

from agent_core import client, MODEL, TOOLS_SCHEMA

def try_create(tag, messages):
    print(f"\n===== {tag} =====")
    try:
        client.chat.completions.create(model=MODEL, messages=messages, tools=TOOLS_SCHEMA)
        print("请求通过（未复现错误）")
    except BadRequestError as e:
        body = getattr(e, "body", None) or str(e)
        print("HTTP 400 BadRequest:")
        print(body)
    except Exception as e:
        print(f"{type(e).__name__}: {e}")

ONE_CALL_ASSISTANT = {
    "role": "assistant", "content": None,
    "tool_calls": [{"id": "call_real_001", "type": "function",
                    "function": {"name": "get_weather",
                                 "arguments": "{\"city\": \"北京\"}"}}],
}

TWO_CALLS_ASSISTANT = {
    "role": "assistant", "content": None,
    "tool_calls": [
        {"id": "call_a", "type": "function",
         "function": {"name": "get_weather", "arguments": "{\"city\": \"北京\"}"}},
        {"id": "call_b", "type": "function",
         "function": {"name": "calculator", "arguments": "{\"expr\": \"1+1\"}"}},
    ],
}

if __name__ == "__main__":
    # 场景 A：tool 消息的 tool_call_id 写错，对不上任何待应答调用
    try_create("A: tool_call_id 写错", [
        {"role": "user", "content": "北京天气如何？"},
        ONE_CALL_ASSISTANT,
        {"role": "tool", "tool_call_id": "call_wrong_999", "content": "{\"temp_c\": 17}"},
    ])

    # 场景 B：并行 tool_calls 只回喂了一个，另一个没有应答
    try_create("B: 并行调用漏回喂一个", [
        {"role": "user", "content": "北京天气如何？顺便算 1+1"},
        TWO_CALLS_ASSISTANT,
        {"role": "tool", "tool_call_id": "call_a", "content": "{\"temp_c\": 17}"},
    ])
```

**预期输出**（报错措辞以实际捕获为准，重点看"400 + 点名对不上的 id"）：

```text
===== A: tool_call_id 写错 =====
HTTP 400 BadRequest:
{'error': {'message': "Invalid parameter: messages with role 'tool' must be a response to a preceding message with 'tool_calls'.", 'type': 'invalid_request_error', 'param': 'messages[2]', 'code': None}}

===== B: 并行调用漏回喂一个 =====
HTTP 400 BadRequest:
{'error': {'message': "An assistant message with 'tool_calls' must be followed by tool messages responding to each 'tool_call_id'. The following tool_call_ids did not have response messages: call_b", 'type': 'invalid_request_error', 'param': 'messages[2]', 'code': None}}
```

**输出解读**：场景 A 的 `messages[2]` 就是那条乱填 id 的 tool 消息；场景 B 报错**直接点名 `call_b`**——API 用最直白的方式告诉你"哪个调用没有应答"。这两个报错分别对应 1.7 节表格的前两行，记住它们的形状，线上排错时能省半小时。

**常见错误**：
- 场景 B 意外请求通过：部分端点对"漏回喂"宽容，直到下一轮才报错——此时把 `messages` 再请求一次（不带 tools）即可触发；行为以实际端点为准。
- 手写 `assistant` 消息时漏了 `"type": "function"`：某些端点会报 tool_calls 结构错误，照抄本文件的完整结构即可。

---

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| 400：`messages with role 'tool' must be a response to a preceding message with 'tool_calls'` | tool 消息的 `tool_call_id` 写错、不存在，或没有先出现带 `tool_calls` 的 assistant 消息 | 用 `call.id` 原样回填，不手拼 id；步骤 5 可复现 |
| 400：`The following tool_call_ids did not have response messages: call_xxx` | 并行 `tool_calls` 只回喂了部分结果（常见于某个工具抛异常被跳过） | dispatch 层吞掉异常转成错误字符串，保证每个 call 都有 tool 消息；用 `zip(msg.tool_calls, results)` 对齐 |
| 删掉 `messages.append(msg)` 后，模型反复要求调同一个工具 | 助手消息（含 tool_calls）没进历史，模型看不到自己发起过调用 | 顺序固定：先 `messages.append(msg)`，再判断 `tool_calls`、再回喂 |
| 循环跑到 `max_steps` 也没结束，token 账单飙升 | 模型死循环调同一工具且结果无变化；或 `tool_choice="required"` 模式下永远在调工具 | `max_steps` 兜底 + `(工具名, 参数)` 指纹检测提前干预；`required` 场景外层控制收尾 |
| `return msg.content` 返回 None | 有 `tool_calls` 的轮次 `content` 可能为 None；空 content 也会蒙混过关 | 判空：`if not msg.tool_calls` 才算结束，`return msg.content or ""` |
| 换国产模型后工具完全不被调用 / 调用即 400 | 模型 tool calling 能力弱，或端点对 schema/`tool_choice` 支持差异 | 换 tool 能力更强的型号（deepseek-chat、qwen-plus、glm-4 系列）；先删 `additionalProperties: False` 排查；以官网文档为准 |
| 计算器用 `eval(expr)` 执行模型给的表达式 | 直接 eval 不可信输入 = 任意代码执行 | AST 白名单求值，禁属性访问/函数调用/import（步骤 1 已实现） |

---

## 四、自检清单

- [ ] 合上文档，在白纸上默写 `run_agent` 骨架：消息列表初始化、请求带 `tools`、`messages.append(msg)`、`tool_calls` 判断、`tool` 消息回喂、`max_steps` 兜底——六个要素缺一不可
- [ ] 运行 `python agent_core.py`，确认 trace 打印了每一步的 `finish_reason`、请求的工具与参数、以及每个工具的返回内容
- [ ] 删掉 `messages.append(msg)` 再跑一次，记录 API 报错原文；把它加回来，确认恢复
- [ ] 把回喂循环改成只喂第一个结果（加 `break`），问一个并行问题，记录 400 报错原文
- [ ] 运行 `python heal_experiment.py`，确认第一步参数校验失败、第二步模型自行把 `hostname` 纠正为 `server_name`
- [ ] 运行 `python desc_ab_test.py` 各采样 10 次，统计两种 description 下的工具选择分布，写下三行结论
- [ ] 把 `tool_choice` 改成 `{"type": "function", "function": {"name": "calculator"}}` 再问天气问题，观察模型如何"被迫"使用计算器
- [ ] 修改 `.env` 为 DeepSeek（`OPENAI_BASE_URL=https://api.deepseek.com/v1`、`MODEL_NAME=deepseek-chat`）跑通同一份代码，记录与 gpt-4o-mini 的行为差异

---

## 五、延伸练习

1. **指纹检测防死循环**：给 `run_agent` 加一个 `seen` 集合，记录 `(工具名, 参数JSON)`；若本步全部调用都已在 `seen` 中，回喂内容改为"该参数已尝试过且无新信息，请换参数或换工具"，逼模型换路。提示：集合判断放在并行执行之后、回喂之前；`max_steps` 之外再加一道闸。
2. **并行加速实测**：写三个各自 `time.sleep(1)` 的 mock 工具，让模型一次并行调用三个；把 `ThreadPoolExecutor` 换成串行 `for`，用 `time.perf_counter()` 对比总耗时（预期约 1s vs 3s）。提示：只改执行部分，回喂代码保持不变。
3. **强制收尾**：实现"最后一招"——当 `step == max_steps - 1` 且模型仍在调工具时，不再带 `tools` 发一次请求（或 `tool_choice="none"`），逼它基于已有信息给出答复。提示：请求参数里 `tools=None` 即可；对比开启前后"任务中止"提示的出现频率。

---

## 六、面试考点

**Q1：用一句话说明 Agent 的本质，并画出它的循环。**
30 秒骨架：第一句"Agent 本质是一个带工具的 while 循环：观察 → 决策 → 执行 → 回喂"；中间四步各展开一句，强调工具在本地执行、模型只输出调用意图、终止条件是模型不再请求工具；收尾"LangChain/LangGraph/AutoGen 的内核都是对这个循环的封装，手写一遍是为了看懂框架在替你管什么（消息历史、注册、重试、可观测）"。

**Q2：`tool_calls` 和 `tool` 消息是怎么配对的？不配对会怎样？**
30 秒骨架：第一句"每个 tool_call 有唯一 id，tool 消息必须用同一个 `tool_call_id` 回填"；中间讲并行时一个都不能漏、助手消息必须先入列、顺序建议对齐；收尾"不配对或漏回喂，OpenAI 兼容端点直接 400 并点名缺失的 id，不会静默失败——这是线上最容易踩的坑"。

**Q3：Function Calling 和 Prompt 技巧式 ReAct 的本质差异？生产为什么优先原生协议？**
30 秒骨架：第一句"一个靠结构化字段承载调用意图，一个靠文本约定"；中间讲 ReAct 要解析 `Action:/Action Input:` 文本，格式漂移就崩，FC 由 API 层保证 schema 与参数结构；收尾"生产优先原生协议，只有模型不支持 tools 参数时才退化 ReAct，并且必须加容错解析"。

**Q4：并行 tool_calls 怎么处理？注意点有哪些？**
30 秒骨架：第一句"一次响应多个调用，本地并行执行，结果按同一批 id 一起回喂"；中间讲线程池/异步、执行异常也要回喂成错误字符串而不是丢弃、用 `zip` 对齐顺序；收尾"别串行等阻塞 IO——三个各 1 秒的工具，串行 3 秒、并行 1 秒"。

**Q5：错误自愈是怎么实现的？有什么风险？**
30 秒骨架：第一句"把参数校验失败/工具异常作为 tool 消息回喂，模型通常能自行修正参数重试"；中间讲错误消息要写清 schema 要求+实际收到的值+示例，配合 `max_steps` 与指纹检测兜底；收尾"风险是错误信息可能被模型当成事实写进答案，关键场景要对工具返回做二次校验"。
