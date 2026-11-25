# M11 MCP 实战：标准化工具体系

> 上一模块：[M10 Coze 实战](M10-Coze实战.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M12 生产级部署与 LLMOps](M12-生产级部署与LLMOps.md)

**模块目标**：学完你能独立完成以下事情——
1. 画出 MCP 架构三角，讲清 Host / Client / Server 各自职责与边界
2. 用 FastMCP 写出带参数校验与错误处理的 Tool / Resource / Prompt 三类原语
3. 把自研 MCP Server 通过 MultiServerMCPClient 接入 LangGraph Agent，并管好 async 生命周期
4. 按场景在 stdio / SSE / Streamable HTTP 三种传输之间做选型
5. 落实四条安全守则：最小权限、二次确认、来源审查、参数白名单

**前置依赖**：已完成 M6（理解 StateGraph 与 Agent 循环）；Python 环境与密钥管理见 M0。
**预计用时**：阅读约 35 分钟 + 动手约 3 小时。
**验收标准**：能说清 MCP 与「各框架私有工具接口」的差异；能独立写出带资源与工具的 Server 并接入 Agent；能脱口而出三条以上 MCP 安全守则。

---

## 一、知识点详解

### 1.1 MCP 解决什么问题：从 N×M 到 N+M

**是什么**：MCP（Model Context Protocol，模型上下文协议）是 2024 年底由 Anthropic 开源、随后被 OpenAI、Google、Microsoft 等跟进的开放协议，在 JSON-RPC 2.0 之上定义了「模型应用 ↔ 外部能力」之间的标准接口。

**解决什么问题**：在 MCP 之前，工具集成是 N×M 问题——M 个消费方（LangChain、AutoGen、自研循环、各家 IDE）× N 个能力方（数据库、GitHub、文件系统、内部 API），每个组合都要写一遍适配。MCP 把它变成 N+M：能力方实现一次 MCP Server，所有支持 MCP 的客户端直接复用。

**不这样做的后果**：每接一个新框架，工具代码就要重新翻译一遍；同一个「查订单」功能在 LangChain 工具、Coze 插件、IDE 插件里各存一份，字段一改要改三处；工具描述散落各处，无法统一做权限管控与审计。

**内部怎么运转**：协议本身只有几种消息——客户端发送 `tools/list`、`tools/call`、`resources/list`、`resources/read`、`prompts/list`、`prompts/get`，Server 返回 JSON。传输层负责把这些 JSON-RPC 消息从一个进程搬到另一个进程（stdio / SSE / Streamable HTTP）。注意：**模型永远通过「客户端注入的工具描述」看见 Server 能力，它不直接认识 Server**——发现能力的是客户端，执行决策的是模型，这两件事分属两层。

**和「各框架私有工具接口」的对比**（验收标准第一条，务必能脱口而出）：

| 维度 | 私有工具接口（如 LangChain `@tool`） | MCP |
|------|--------------------------------------|-----|
| 复用粒度 | 绑死一个框架、一种语言 | 一次实现，所有 MCP 客户端通用 |
| 发现机制 | 代码 import，编译期确定 | 运行时 `tools/list` 动态发现 |
| 传输 | 进程内函数调用 | 跨进程（stdio/SSE/HTTP），Server 可独立部署 |
| 权限边界 | 跟着主程序跑，工具权限=程序权限 | Server 是独立进程，可隔离环境、用只读账号 |
| 生态 | 各家自建插件，互不相通 | 统一生态，filesystem/GitHub/数据库开箱即用 |
| 代价 | 简单直接，无序列化开销 | 多一层协议与进程管理，排障链路变短变长要看场景 |

### 1.2 架构三角：Host / Client / Server

MCP 的三个角色必须分清，面试时画错这张图会直接暴露没亲手搭过：

```
┌──────────────────────────────────────────────────────────┐
│  Host（宿主应用）                                         │
│  Claude Desktop / VS Code / 你的 Agent 服务               │
│  ┌──────────────┐ ┌──────────────┐ ┌──────────────┐     │
│  │ 业务逻辑/UI   │ │ 会话历史      │ │ 权限与人工确认 │     │
│  └──────┬───────┘ └──────────────┘ └──────────────┘     │
└─────────┼────────────────────────────────────────────────┘
          │ 一个 Host 可同时挂多个 Client（每个 Server 一个）
   ┌──────▼───────┐   ┌──────────────┐   ┌──────────────┐
   │ MCP Client A │   │ MCP Client B │   │ MCP Client C │
   │(协议连接器)   │   │(协议连接器)   │   │(协议连接器)   │
   └──────┬───────┘   └──────┬───────┘   └──────┬───────┘
          │ JSON-RPC over stdio / SSE / HTTP   │
   ┌──────▼───────┐   ┌──────▼───────┐   ┌──────▼───────┐
   │ MCP Server   │   │ MCP Server   │   │ MCP Server   │
   │ 内部数据库    │   │ filesystem   │   │ GitHub       │
   │(只读, Tool/  │   │(目录白名单)  │   │(API, Token   │
   │ Resource)    │   │              │   │ 在 Server 侧)│
   └──────────────┘   └──────────────┘   └──────────────┘
```

三个角色的职责边界：

| 角色 | 是什么 | 核心职责 | 本教程对应 |
|------|--------|----------|------------|
| Host | 用户直接使用的应用 | 决定挂哪些 Server、管会话、做人工确认、渲染 UI | Claude Desktop、你的 FastAPI 服务 |
| Client | Host 内的协议连接器 | 与 Server 握手、拉取工具清单、转发 call、把结果回传模型 | `MultiServerMCPClient` |
| Server | 能力提供方 | 实现 Tool/Resource/Prompt，守住自己的权限边界 | `weather_server.py` |

关键认知：**权限和确认发生在 Host/Client 侧，能力在 Server 侧**。Server 不知道自己被谁调用，所以 Server 自身也要做参数校验——双层防御，详见第三节。

**一次会话的生命周期**（排障时按这个顺序定位问题）：

1. Client 拉起 Server 子进程（或建立 HTTP 连接），发送 `initialize`，携带协议版本与自身能力声明；
2. Server 回复 `initialize` 结果与自身能力（支持哪些原语、哪些传输特性）；
3. Client 发送 `notifications/initialized`，握手完成；
4. 之后才是 `tools/list` → `tools/call` 这类常规请求；
5. 连接断开时 Server 收到通知，清理资源退出。

「Server 秒退」「连不上」类问题，八成卡在第 1-3 步：解释器路径错、依赖没装、协议版本不匹配。而「工具调了没反应」才是第 4 步之后的问题——先定位阶段，再动手，能省一半排障时间。

### 1.3 三类原语：Tool / Resource / Prompt

| 原语 | 类比 | 谁发起 | 典型用途 | 装饰器 |
|------|------|--------|----------|--------|
| Tool | POST 接口（有动作） | **模型**决定调用 | 查订单、发通知、写文件 | `@mcp.tool()` |
| Resource | GET 接口 / 文件（只读） | **应用或人**决定读取 | 配置、文档、日志、数据库记录 | `@mcp.resource(uri)` |
| Prompt | 提示词模板函数 | **用户**选择（斜杠命令） | 固定流程提示词，如「生成周报」 | `@mcp.prompt()` |

三者的本质区别是**控制权归谁**，这直接决定安全设计：

- Tool 由模型控制，天然有副作用风险（模型被注入就可能乱调），所以写操作必须配审批；
- Resource 由应用/人控制，只读语义，适合把「喂给模型参考的数据」显式化管理，URI 带参数就是动态资源；
- Prompt 由人触发，把团队验证过的提示词沉淀成模板，避免每个人在对话框里各写各的。

选型口诀：**要改变外部世界 → Tool；要给模型看数据 → Resource；要复用提示词 → Prompt**。一个常见错误是把所有东西都塞成 Tool——那等于把「读配置」这种安全操作升级成了「可执行动作」，平白扩大攻击面。

**反模式警示**：① 把「读配置」也做成 Tool——模型每次都要决定读不读，多一轮调用、多一分注入面；② 一个 Tool 塞十个参数——Schema 越长模型越容易填错，拆成多个语义单一的工具；③ 用 Resource 返回 MB 级数据——Resource 是给人/应用按需读取的口子，大块语料应该走检索管线（见 M3 RAG），而不是让模型整本吞。

### 1.4 三种传输：stdio / SSE / Streamable HTTP

| 传输 | 机制 | 适用场景 | 优点 | 缺点 |
|------|------|----------|------|------|
| stdio | Client 把 Server 作为子进程拉起，走 stdin/stdout 传 JSON-RPC | 本地开发、桌面客户端 | 零网络配置、最低延迟、随客户端启停 | 只能本机；一个客户端拉起一个进程，无法多方共享 |
| SSE | HTTP 长连接：Client GET `/sse` 收事件，POST `/messages` 发消息 | 远程 Server、多客户端共享 | 可跨机、可过网关、多客户端复用同一进程 | 要维护长连接；旧规范，官方已建议新部署用 Streamable HTTP |
| Streamable HTTP | 单一 HTTP 端点：POST 发 JSON-RPC，响应可以是流式 | 生产部署、网关/Serverless 友好 | 无状态友好、兼容现有 HTTP 基础设施（鉴权、LB、日志） | 需要反代支持流式与关缓冲 |

选型决策：**本地开发 stdio；要远程共享先试 Streamable HTTP；只有对端是旧实现时才用 SSE**。本模块动手部分以 stdio 为主（开发首选），第二节末尾给出改造成 SSE 的最小改动。

**传输选择还决定运维形态**：stdio 的 Server 跟着客户端进程生灭，没有独立「部署」概念，也就不需要单独的监控与发布流程——适合内部工具；SSE / Streamable HTTP 的 Server 是独立服务，要按普通微服务对待：健康检查、访问日志、限流、版本发布、密钥轮换，这些在 M12 展开。选传输不只是选协议，是选这套运维包袱要不要背。

### 1.5 关键取舍与版本差异

- **mcp 1.x（FastMCP）**：官方 Python SDK 已内置 FastMCP（`from mcp.server.fastmcp import FastMCP`），装饰器写法是当前主流。另有一个第三方同名包 `fastmcp`，API 相似但版本号独立、发布节奏不同——**两个不要混装**，本教程一律用官方 SDK 的 FastMCP。装 CLI 工具（Inspector）用 `pip install "mcp[cli]"`。
- **langchain-mcp-adapters**：LangChain 生态的 MCP 客户端适配器，`MultiServerMCPClient` 是核心类。0.7+ 支持 `async with` 托管生命周期；更旧的版本需要手动创建、手动保持事件循环存活。它与 `mcp` 包的版本有配套关系，遇到 anyio 相关报错先升级这对组合（以官网最新文档为准）。
- **Agent 入口**：`langgraph.prebuilt.create_react_agent` 在 langgraph 0.2+ 与 1.x 都可用，且和 M6 的 checkpointer / interrupt 代码一脉相承；langchain 1.x 起官方推荐 `langchain.agents.create_agent`（内部同为 ReAct 范式）。本模块用前者，减少心智负担；两条路得到的工具调用行为一致。

---

## 二、动手实践

### 2.0 环境准备

**安装依赖**（阿里云镜像，Windows Git Bash 与 macOS/Linux 通用）：

```bash
python -m venv .venv
# Windows Git Bash:
source .venv/Scripts/activate
# macOS / Linux:
# source .venv/bin/activate

pip install -i https://mirrors.aliyun.com/pypi/simple/ "mcp[cli]" langchain-mcp-adapters langgraph langchain-openai python-dotenv
```

**项目结构**：

```
m11-mcp-demo/
├── .env                 # 密钥（不进 git）
├── .gitignore
├── mini_server.py       # 步骤 1：冒烟 Server
├── weather_server.py    # 步骤 2：完整工程
├── agent_client.py      # 步骤 3：接入 LangGraph Agent
└── sandbox_logs/        # 步骤 4：现成 Server 演示目录
```

**`.env` 样板与 `.gitignore`**：

```
# .env
OPENAI_API_KEY=sk-...
OPENAI_BASE_URL=                 # 留空走官方；国产模型填兼容地址
MODEL_NAME=gpt-4o-mini
```

```
# .gitignore
.env
.venv/
__pycache__/
audit.jsonl
```

换国产模型只改 `.env`，代码不动（OpenAI 兼容协议）：

| 提供商 | `OPENAI_BASE_URL` | `MODEL_NAME` |
|--------|-------------------|--------------|
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| GLM | `https://open.bigmodel.cn/api/paas/v4` | `glm-4-flash`（型号以官网为准） |
| 通义千问 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| 本地 Ollama | `http://localhost:11434/v1` | `qwen3:8b`（`OPENAI_API_KEY` 随便填个非空值） |

### 步骤 1：冒烟——30 行最小 Server + MCP Inspector

**目标**：用最小样例验证「装饰器 → 工具 Schema → 客户端发现」的链路，并认识官方调试工具 Inspector。

**操作**：新建 `mini_server.py`：

```python
# mini_server.py — 冒烟样例：一个 Tool + 一条 Resource
from mcp.server.fastmcp import FastMCP

mcp = FastMCP("smoke")

@mcp.tool()
def add(a: int, b: int) -> int:
    """两数相加。用于验证工具调用链路是否通畅。"""
    return a + b

@mcp.resource("smoke://version")
def version() -> str:
    """Server 版本信息。"""
    return '{"name": "smoke", "version": "0.1.0"}'

if __name__ == "__main__":
    mcp.run()  # 默认 stdio 传输
```

运行 Inspector（会拉起 server 并在浏览器打开调试界面）：

```bash
mcp dev mini_server.py
```

**预期输出**（终端，不同版本措辞略有差异，以实际为准）：

```
Starting MCP inspector...
Proxy server listening on localhost:6277
Session token: 9f3c1d...（浏览器自动带上，无需手填）
MCP Inspector is up and running at http://localhost:5173
```

浏览器里依次操作：Connect → Tools 页签看到 `add`，参数填 `{"a": 2, "b": 40}` 点 Run；Resources 页签看到 `smoke://version`，点 Read。

**预期输出**（Inspector 界面）：

```
Tools:  add(a: int, b: int) -> int
        "两数相加。用于验证工具调用链路是否通畅。"
调用 add {"a": 2, "b": 40} 返回: 42

Resources: smoke://version
Read 返回: {"name": "smoke", "version": "0.1.0"}
```

**输出解读**：两个关键机制在这一步就暴露了——第一，**工具的 JSON Schema 是 FastMCP 从「函数签名 + docstring」自动生成的**，docstring 就是模型眼里的工具说明书，写不清楚模型就不会用；第二，stdio 模式下 server 的 stdout 只走协议消息，所以任何日志都必须走 stderr（`logging` 默认就是 stderr）。

**常见错误**：
- server 里用了 `print` 做调试，客户端报 `Failed to parse JSON-RPC message`——协议通道被污染，改用 `logging`；
- 函数不写 docstring，Inspector 里工具描述为空，模型调用时瞎传参。

### 步骤 2：完整 weather_server.py 工程

**目标**：写出生产可用的 Server：三类原语齐备，参数校验失败返回结构化错误而不是炸掉整个调用。

**操作**：新建 `weather_server.py`：

```python
# weather_server.py — 天气查询 MCP Server：Tool ×2 + Resource ×2 + Prompt ×1
# 调试：mcp dev weather_server.py ｜ 直接运行：python weather_server.py（stdio）
from __future__ import annotations

import json
import logging
from typing import Literal

from mcp.server.fastmcp import FastMCP

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("weather_server")  # 日志走 stderr，绝不 print 到 stdout

mcp = FastMCP(
    "weather",
    instructions="提供城市天气与预警查询；数据为演示用静态数据集，生产环境请替换为真实气象 API。",
)

# ---- 数据层：真实项目里换成数据库只读账号或内部 API ----
WEATHER_DB: dict[str, dict] = {
    "beijing":  {"temp_c": 26, "condition": "晴",     "humidity": 40},
    "shanghai": {"temp_c": 31, "condition": "多云",   "humidity": 65},
    "shenzhen": {"temp_c": 33, "condition": "雷阵雨", "humidity": 80},
}
ALERTS_DB: dict[str, list[dict]] = {
    "guangdong": [{"event": "暴雨橙色预警", "area": "深圳、惠州", "until": "今日 20:00"}],
    "beijing":   [],
}
ALLOWED_STATES = ("beijing", "guangdong")

Unit = Literal["celsius", "fahrenheit"]


def _celsius_to_fahrenheit(c: float) -> float:
    return round(c * 9 / 5 + 32, 1)


# ---- 原语一：Tool（模型决定调用，有副作用风险，参数必须白名单化）----
@mcp.tool()
def get_weather(city: str, unit: Unit = "celsius") -> dict:
    """查询指定城市的实时天气。

    Args:
        city: 城市拼音，仅支持 beijing / shanghai / shenzhen
        unit: 温度单位，celsius（默认）或 fahrenheit
    """
    key = city.strip().lower()
    if key not in WEATHER_DB:
        # 参数校验失败：返回结构化错误，让模型能自我纠正，而不是把调用炸掉
        return {"error": "unknown_city",
                "message": f"不支持的城市: {city}",
                "supported": sorted(WEATHER_DB)}
    data = WEATHER_DB[key]
    temp = data["temp_c"] if unit == "celsius" else _celsius_to_fahrenheit(data["temp_c"])
    return {"city": key, "temp": temp, "unit": unit,
            "condition": data["condition"], "humidity": data["humidity"]}


@mcp.tool()
def get_alerts(state: str) -> dict:
    """查询指定地区生效中的天气预警。

    Args:
        state: 地区名，仅支持 beijing / guangdong
    """
    key = state.strip().lower()
    if key not in ALLOWED_STATES:
        return {"error": "unknown_state",
                "message": f"不支持的地区: {state}",
                "supported": list(ALLOWED_STATES)}
    alerts = ALERTS_DB.get(key, [])
    if not alerts:
        return {"state": key, "alerts": [], "message": "当前无生效预警"}
    return {"state": key, "alerts": alerts}


# ---- 原语二：Resource（应用/人决定读取，只读语义）----
@mcp.resource("weather://alerts/{state}")
def alerts_resource(state: str) -> str:
    """动态资源：URI 模板参数绑定，按地区返回预警 JSON。"""
    key = state.strip().lower()
    if key not in ALLOWED_STATES:
        return json.dumps({"error": "unknown_state", "supported": list(ALLOWED_STATES)},
                          ensure_ascii=False)
    return json.dumps({"state": key, "alerts": ALERTS_DB.get(key, [])}, ensure_ascii=False)


@mcp.resource("config://units")
def units_config() -> str:
    """静态资源：单位配置，供模型与客户端参考。"""
    return json.dumps({"default_unit": "celsius",
                       "supported_units": ["celsius", "fahrenheit"]}, ensure_ascii=False)


# ---- 原语三：Prompt（用户触发的提示词模板）----
@mcp.prompt()
def weather_broadcast(city: str) -> str:
    """生成「天气播报」提示词模板，在 Host UI 中以斜杠命令形式出现。"""
    return (f"请调用 get_weather 查询 {city} 的天气，然后用一句话播报："
            f"先温度后天气状况，末尾给一条出行建议。")


if __name__ == "__main__":
    # transport: "stdio"（默认，本地子进程）｜ "sse" ｜ "streamable-http"
    # 远程部署：FastMCP("weather", host="0.0.0.0", port=8000) 后 mcp.run(transport="sse")
    logger.info("weather_server 启动，transport=stdio")
    mcp.run()
```

**预期输出**（`mcp dev weather_server.py` 后）：

```
Inspector → Tools:  get_weather(city: str, unit: "celsius"|"fahrenheit") -> object
                   get_alerts(state: str) -> object
Inspector → Resources: weather://alerts/{state}  config://units
Inspector → Prompts:  weather_broadcast(city: str)

调用 get_weather {"city": "tokyo"}：
{"error": "unknown_city", "message": "不支持的城市: tokyo",
 "supported": ["beijing", "shanghai", "shenzhen"]}

调用 get_weather {"city": "shenzhen", "unit": "fahrenheit"}：
{"city": "shenzhen", "temp": 91.4, "unit": "fahrenheit",
 "condition": "雷阵雨", "humidity": 80}
```

**输出解读**：`unit` 的取值被 `Literal` 约束成枚举，Inspector 里显示为下拉候选——这就是参数白名单的落地形态，模型无法传 `"unit": "开尔文"` 这种值（传了也会被校验挡下）。未知城市不抛异常、返回 `error + supported`，模型拿到后能自己改对城市重试，这就是「对模型友好的错误处理」。

**常见错误**：
- 把校验失败写成 `raise ValueError`：调用直接以 error 结束，模型看不到支持列表，无法自愈；
- docstring 只写一行不写 Args：`city` 的合法取值不进 Schema，模型只能靠猜。

### 步骤 3：接入 LangGraph Agent（async 生命周期管理）

**目标**：把 weather_server 挂进 LangGraph Agent，跑通「模型自主决定调工具」全链路。

**操作**：新建 `agent_client.py`：

```python
# agent_client.py — 把 weather_server 接入 LangGraph Agent
# 运行：python agent_client.py
from __future__ import annotations

import asyncio
import os
import sys

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_mcp_adapters.client import MultiServerMCPClient
from langgraph.prebuilt import create_react_agent

load_dotenv()

SERVER_SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "weather_server.py")


async def main() -> None:
    # async with 托管生命周期：进入时拉起 stdio 子进程并 initialize，退出时优雅关闭
    # （langchain-mcp-adapters 0.7+ 支持；旧版本改为手动创建 client 并保持事件循环存活）
    async with MultiServerMCPClient({
        "weather": {
            "command": sys.executable,      # 用当前解释器，避开 Windows "python" 指向问题
            "args": [SERVER_SCRIPT],
            "transport": "stdio",
        },
    }) as client:
        tools = await client.get_tools()
        print(f"[client] 获取到 {len(tools)} 个工具: {[t.name for t in tools]}")

        llm = ChatOpenAI(
            model=os.getenv("MODEL_NAME", "gpt-4o-mini"),
            temperature=0,
            base_url=os.getenv("OPENAI_BASE_URL") or None,   # 留空走官方
            api_key=os.getenv("OPENAI_API_KEY"),
        )
        agent = create_react_agent(llm, tools)

        result = await agent.ainvoke({
            "messages": [{"role": "user",
                          "content": "深圳现在天气怎么样？有没有预警？适合出门吗？"}],
        })
        print("=" * 40)
        for msg in result["messages"]:
            msg.pretty_print()


if __name__ == "__main__":
    asyncio.run(main())
```

**预期输出**：

```
[client] 获取到 2 个工具: ['get_weather', 'get_alerts']
========================================
================================== Ai Message ==================================
Tool Calls:
  get_weather (call_abc123)
  Call ID: call_abc123
  Args:
    city: shenzhen
    unit: celsius
================================= Tool Message ==================================
Name: get_weather
{"city": "shenzhen", "temp": 33, "unit": "celsius", "condition": "雷阵雨", "humidity": 80}
================================== Ai Message ==================================
Tool Calls:
  get_alerts (call_def456)
  Call ID: call_def456
  Args:
    state: guangdong
================================= Tool Message ==================================
Name: get_alerts
{"state": "guangdong", "alerts": [{"event": "暴雨橙色预警", "area": "深圳、惠州", "until": "今日 20:00"}]}
================================== Ai Message ==================================
深圳当前 33°C、雷阵雨、湿度 80%，且佛山方向有暴雨橙色预警（持续到今日 20:00），
不建议户外活动；如必须出门请带雨具、避开低洼路段，注意防雷。
```

**输出解读**：完整走了一遍 MCP 链路——`MultiServerMCPClient` 拉起 server 子进程并 `tools/list` 拿到 2 个工具（Resource/Prompt 不会进来，见常见坑第 6 条）；模型分两轮调用（先天气后预警）体现 ReAct 的「观察→再决策」；`sys.executable` 保证子进程用的是同一个 venv 解释器。

**常见错误**：
- 在同步函数里直接 `client.get_tools()`：报 `coroutine was never awaited` 或 `no running event loop`——所有 MCP 调用必须包在 `async def` 里，入口 `asyncio.run(main())`；
- `.env` 没配 key：`AuthenticationError`——先 `python -c "from dotenv import load_dotenv; load_dotenv(); import os; print(os.getenv('OPENAI_API_KEY')[:6])"` 验证；
- 把 client 创建在 `asyncio.run` 外面再在里层用：anyio 报 `cancel scope in a different task`——client 的创建与使用必须在同一事件循环内。

### 步骤 4：体验现成 Server 生态

**目标**：零代码获得文件系统能力，直观体会「即插即用」和「目录白名单=权限边界」。

**操作**：

```bash
# 1. 准备演示目录与三份日志（Windows Git Bash 可用）
mkdir -p sandbox_logs
printf '10:01 INFO  service start\n10:02 ERROR db connection refused\n' > sandbox_logs/app.log
printf '10:05 ERROR redis timeout\n10:06 INFO  redis reconnected\n' > sandbox_logs/error.log
printf '10:00 GET /api/users 200\n10:03 GET /api/orders 500\n' > sandbox_logs/access.log

# 2. 确认 Node.js ≥ 18（filesystem server 通过 npx 运行）
node -v

# 3. 直接把现成 Server 加进 agent_client.py 的配置（MultiServerMCPClient 支持多 Server）：
#    "logs": {
#        "command": "npx",
#        "args": ["-y", "@modelcontextprotocol/server-filesystem",
#                 "./sandbox_logs"],          # 这个参数就是权限边界
#        "transport": "stdio",
#    },
```

也可以只调试不写代码——`mcp dev npx -- -y @modelcontextprotocol/server-filesystem ./sandbox_logs`（以官网最新文档为准）。接入 Claude Desktop 等 Host 则是改配置文件：

```json
{
  "mcpServers": {
    "logs": {
      "command": "npx",
      "args": ["-y", "@modelcontextprotocol/server-filesystem", "C:/your/path/sandbox_logs"]
    }
  }
}
```

然后把提问改成：「读取 sandbox_logs 下三份日志，汇总所有 ERROR 行」。

**预期输出**：

```
[client] 获取到 5 个工具: ['get_weather', 'get_alerts', 'list_directory', 'read_file', ...]
================================== Ai Message ==================================
Tool Calls:
  list_directory (call_111)  Args: {"path": "sandbox_logs"}
  read_file (call_222)       Args: {"path": "sandbox_logs/app.log"}
  read_file (call_333)       Args: {"path": "sandbox_logs/error.log"}
  read_file (call_444)       Args: {"path": "sandbox_logs/access.log"}
================================== Ai Message ==================================
三份日志共 3 条 ERROR：① 10:02 数据库连接被拒（app.log）；② 10:05 Redis 超时后已
自动重连（error.log）；③ 10:03 /api/orders 返回 500（access.log）。建议优先排查
数据库连接与订单接口。
```

**输出解读**：一行代码没写就获得了文件读取能力——这就是 N+M 的价值。注意 server 启动参数里的 `./sandbox_logs`：**它访问不了这个目录之外的任何路径**，试着让它读 `../.env` 会被服务端拒绝。这就是最小权限的活例子，比任何口头承诺都可靠。

---

## 三、安全守则：四条红线与落地做法

MCP 把「模型能调用的外部能力」标准化了，也把攻击面标准化了。四条守则，每条给出可落地的做法。

### 3.1 最小权限

- **Server 只暴露必要工具**：一个 Server 3-5 个工具为宜；查询类 Server 不放任何写工具。
- **凭据用最小权限账号**：数据库给只读账号；API Token 按 scope 申请；文件系统只挂指定目录。
- **客户端按场景挂载**：面向终端用户的 Agent 不挂 filesystem 全盘 Server；生产 Agent 与调试 Agent 用不同配置。
- 落地检查：`tools/list` 出来的清单，逐个问「这个工具被滥用会怎样」，答不上来的删掉。

### 3.2 敏感操作二次确认

Tool 由模型调用，模型可能被提示词注入操纵，所以**写操作不能全自动**：

```python
# 危险工具分级 + LangGraph 人工审批（承接 M6 的 interrupt）
DANGEROUS_TOOLS = {"send_email", "refund_order", "delete_file"}

@mcp.tool()
def refund_order(order_id: str, amount: float) -> dict:
    """订单退款。敏感操作：调用前必须经人工审批。"""
    if amount > 500:
        return {"error": "amount_exceeds_limit", "message": "超限额退款需人工处理"}
    # ... 真实退款逻辑
    return {"order_id": order_id, "status": "refunded"}
```

客户端侧把命中 `DANGEROUS_TOOLS` 的调用路由到 `interrupt` 节点，人工点同意后才真正执行（M6 已实现的模式，把工具名单换成 MCP 工具即可）。MCP 协议本身的 elicitation 能力也允许 Server 向用户索要确认，以官网最新文档为准。

### 3.3 来源审查

第三方 MCP Server 是一段运行在你机器上、拿着你环境变量的代码——**供应链风险和装一个来路不明的 pip 包等价**：

- 只装官方组织或知名团队发布的 Server，装前读一遍源码，重点看：有没有往境外地址发数据、读取 `~/.ssh` 或环境变量、`eval`/`subprocess` 执行动态字符串；
- 锁版本：`npx -y pkg@1.2.3` 而不是裸 `pkg`（防 typosquatting 与静默升级）；
- 企业内部 Server 走代码评审 + 私服托管，不让开发者随手 `npx` 外网包；
- 关注安全通告（GitHub 搜 awesome-mcp-servers 找生态，CVE 数据库查漏洞）。

### 3.4 参数白名单

永远不信任模型生成的参数，Server 侧二次校验：

```python
from typing import Literal
from pydantic import Field

# 方式一：枚举白名单（步骤 2 已用）
Unit = Literal["celsius", "fahrenheit"]

# 方式二：数值/格式约束
@mcp.tool()
def query_orders(status: Literal["pending", "paid", "shipped"],
                 limit: int = Field(default=20, ge=1, le=100)) -> list[dict]:
    """查询订单。status 与 limit 均受白名单约束。"""
    # 真实场景：SQL 必须参数化，禁止字符串拼接
    return db.query("SELECT id, amount FROM orders WHERE status = ? LIMIT ?",
                    (status, limit))
```

配套红线（与 M0 一致）：密钥只进 `.env` 并写进 `.gitignore`；命令类工具的参数用枚举映射到固定命令，绝不拼接 shell；所有工具执行前过一遍校验函数，校验不过返回结构化错误。

---

## 四、项目案例：内部数据查询 MCP Server

把公司数据库（只读账号）封装为 MCP Server：3-5 个查询工具（订单/用户/库存，全部参数化 SQL）+ 1 条阈值配置 Resource + 1 个报表生成 Prompt，同时接入桌面客户端（Cursor/Claude）与团队的 LangGraph Agent 双端使用。这是把 Agent 能力沉淀为团队基础设施的典型做法——新同事的 Agent 不用写任何工具代码，`MultiServerMCPClient` 指过来就能用。进阶方向：加审计日志（谁调了哪个工具、传了什么参数）、按团队分 namespace、用 Streamable HTTP 部署成内部服务。

---

## 五、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| `RuntimeError: no running event loop` 或 `coroutine 'get_tools' was never awaited` | 在同步代码里直接 `await`/调用协程，或在 `asyncio.run` 外创建 client | 所有 MCP 调用包进 `async def main()`，入口 `asyncio.run(main())`；client 创建与使用在同一事件循环内 |
| 客户端报 `Failed to parse JSON-RPC message`，server 秒退 | stdio Server 里 `print` 污染了 stdout 协议通道 | 日志一律 `logging`（默认 stderr），stdout 只留协议 |
| Windows 上 server 拉不起来，或拉起微软商店 stub | `command: "python"` 解析到错误解释器 | 用 `sys.executable` 或 venv 内 python 绝对路径 |
| 模型不调工具 / 乱传参 | 工具缺 docstring、参数没类型注解、枚举没约束 | docstring 写清 Args 与合法取值 + 全量类型注解，枚举用 `Literal` |
| `Attempted to exit cancel scope in a different task than it was entered in` | langchain-mcp-adapters 与 mcp 版本不配套，或 client 跨事件循环复用 | 对齐升级两包；一次 `asyncio.run` 内完成创建→调用→退出（以官网最新文档为准） |
| Agent 里「看不到」Resource/Prompt | `create_react_agent` 只消费 tools；Resource 不会自动变工具 | 需要 Agent 读资源时自己包一个 tool 去读，或换原生支持 Resource 的 Host |
| SSE 部署后空闲几分钟断连 | nginx/网关默认超时掐断长连接 | 反代关缓冲、放大 `proxy_read_timeout`；客户端加重连（详见 M12 常见坑） |

---

## 六、自检清单

- [ ] `mcp dev weather_server.py` 能连上，Tools 页签用 `{"city": "tokyo"}` 调 `get_weather` 返回结构化错误而不是崩溃
- [ ] `python weather_server.py` 直接跑，stdin 未关闭时期码卡住等待（正常行为），且终端无任何 `print` 输出
- [ ] `python agent_client.py` 一次跑通：打印工具清单 → 模型发起 tool call → 返回中文结论，全程无 cancel scope 报错
- [ ] 把 `.env` 改成 DeepSeek 的 `base_url` + 模型名，`agent_client.py` 不改一行代码跑通
- [ ] 给 `weather_server.py` 新增工具 `get_humidity(city)`（复用校验逻辑），Inspector 里能看到并调用成功
- [ ] 审查暴露面：`tools/list` 只有 2 个工具、无写操作；`refund_order` 式危险工具不在面向用户的 Server 里
- [ ] 向同事（或录音）用 60 秒讲清架构三角与三层职责，画错一处就重画

---

## 七、延伸练习

1. **写操作 + 人工审批**：给 `weather_server.py` 加一个「订阅预警」Tool（写操作，落盘到本地 JSON），客户端侧把对该工具的调用路由到 LangGraph `interrupt`，人工 approve 后才真正执行——体会「Tool 有副作用就必须有确认」。
2. **改造 SSE 传输**：把 server 改成 `mcp.run(transport="sse")`（构造函数加 `host`/`port`），`agent_client.py` 里对应配置改为 `{"url": "http://127.0.0.1:8000/sse", "transport": "sse"}`，对比与 stdio 在启动时序、生命周期上的差异。
3. **真实数据源**：用 SQLAlchemy + 只读账号把一张 MySQL/Postgres 表封装成 Server，只暴露 3 个查询工具，所有 SQL 参数化，写 5 条越权测试用例（如 `status` 传 `pending'; DROP TABLE`）验证白名单生效。

---

## 八、面试考点

**Q1：MCP 和 OpenAI Function Calling 是什么关系？会互相取代吗？**
30 秒骨架：不同层次，互补不互斥。Function Calling 是「模型如何表达想调哪个函数」的模型能力；MCP 是「函数从哪里来、怎么发现、怎么传输」的工程协议。MCP 的 `tools/list` 最终仍要通过具体模型的 Function Calling 能力去执行。现在主流模型厂商都在同时支持两者。

**Q2：为什么本地场景首选 stdio？代价是什么？**
30 秒骨架：零网络配置、随客户端启停、延迟最低。代价：只能本机、一个客户端拉起一个独立进程、无法多方共享。所以本地开发用 stdio，远程共享用 Streamable HTTP——选传输就是选部署形态。

**Q3：Resource 和 Tool 的本质区别？什么数据该做成 Resource？**
30 秒骨架：控制权归属不同——Tool 由模型决定调用（有副作用风险），Resource 由应用/人决定读取（只读语义）。配置、文档、日志这类「喂给模型参考的数据」做 Resource；「要改变外部世界的动作」做 Tool 并配审批。把读操作也塞成 Tool 会无谓扩大攻击面。

**Q4：企业引入 MCP Server 有哪些安全风险？怎么防？**
30 秒骨架：三类风险四种对策——供应链（第三方 Server 偷数据/偷密钥）→ 来源审查 + 锁版本 + 内网私服；权限过大 → 最小权限（只读账号、目录白名单）；提示词注入借工具扩权 → 参数白名单 + 危险操作二次确认 + 审计日志。核心原则：Server 自身也要校验，不信任任何上游。

**Q5：Streamable HTTP 相比 SSE 解决了什么问题？**
30 秒骨架：SSE 需要两个端点（GET 长连接收 + POST 回传发）且连接有状态；Streamable HTTP 单端点，POST 即可流式返回，天然适配无状态网关、负载均衡和 Serverless，运维模型和普通 HTTP 服务一致。旧对端只有 SSE 时才兼容旧规范。
