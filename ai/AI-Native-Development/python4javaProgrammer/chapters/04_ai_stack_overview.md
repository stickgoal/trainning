# 第四章：Python AI 开发技术栈速览

> **本章目标**：建立 AI 应用的**全局认知**——技术栈分几层、八个基础术语是什么、一次提问背后发生了什么。
>
> 本章**不写业务代码**，只画地图。看完你应该能向同事讲清："我们的 AI 应用由哪些部分组成？用户问一句话，系统里谁调了谁？"
>
> 前置：能读 Python（第二章）、会装环境（第一章）。

---

## 导读

Java 工程师第一次接触 AI 项目，通常有三个疑问：

1. 为什么公司的 AI 后端都用 Python 写，不用 Java？
2. 项目里 `import` 的那堆陌生库（`langchain`、`chromadb`、`mcp`）到底是什么？
3. 我要参与进去，最少得懂哪些东西？

本章依次回答。**不涉及机器学习原理**——我们把 LLM 当成"一个通过 HTTP 调用、会推理的外部服务"，从工程视角看整个生态。

| 节 | 解决什么 |
|---|---|
| 4.1 | 为什么是 Python |
| 4.2 | 技术栈分几层，每层放什么 |
| 4.3 | 八个必须会用的术语 |
| 4.4 | 一次请求的完整调用链路 |
| 4.5 | 拿到需求怎么选型 |
| 4.6 | 本教程各章落在这张地图的哪里 |

---

## 4.1 为什么 AI 应用开发主流是 Python

Java 工程师的第一反应常是："Python 连类型都不严格，凭什么 AI 用它？"

答案不是语法优雅，而是**工具链的原生地**。四个具体原因：

### 4.1.1 原因一：AI SDK 官方优先

OpenAI、Anthropic、Google、Meta 发布新模型时，**官方 SDK 几乎都是 Python 优先**。Java SDK 要么是社区翻译、要么滞后半年以上。

```python
# 调用 DeepSeek（OpenAI 兼容接口），完整代码就这几行
import os
from openai import OpenAI

client = OpenAI(
    api_key=os.getenv("DEEPSEEK_API_KEY"),
    base_url="https://api.deepseek.com",
)
resp = client.chat.completions.create(
    model="deepseek-chat",
    messages=[{"role": "user", "content": "你好"}],
)
print(resp.choices[0].message.content)
```

AI 领域半年就是一两个大版本。滞后意味着你永远在追官方文档的旧版。

### 4.1.2 原因二：快速实验能力

Python 有 REPL（交互式命令行）和 Jupyter，**改一行立刻看结果**，不用重启容器、不用重新编译。

AI 开发的本质是大量试错——换 Prompt、调参数、看效果。快速反馈循环在这里格外重要。

> Java 类比：Python REPL 像一个永远不关的 `main` 方法，敲一行执行一行。

### 4.1.3 原因三：数据处理生态

AI 应用离不开数据处理：清洗文档、生成 Embedding、做向量计算。

- 训练/微调模型 → PyTorch、TensorFlow
- 数据清洗 → Pandas
- 数值计算 → NumPy

这些是数据科学的事实标准，**Java 没有等价物**。模型侧在 Python，应用侧自然也用 Python，避免跨语言序列化开销。

### 4.1.4 原因四：LLM 工具链成熟

围绕 LLM 的编排框架，**Python 版是一等公民**，其他语言版是社区翻译：

| 框架 | Python 版 | Java 版 |
|---|---|---|
| LangChain | 一等公民 | langchain4j（社区，滞后） |
| LangGraph | 一等公民 | 无 |
| LlamaIndex | 一等公民 | llamaindex4j（早期） |
| MCP SDK | 官方 Python | 官方 Java（滞后） |

> **一句话**：AI 的工具链原生长在 Python 里。这不是语言优劣，是生态惯性。
>
> **对 Java 工程师的结论**：不是"Java 做不了"，而是"用 Java 做要自己补很多轮子，且永远慢半拍"。务实的选择是——**Java 管业务与网关，Python 管 AI 能力**，两者用 HTTP/RPC 对接。

---

## 4.2 技术栈五层地图

Python AI 应用可以分成五层。**从下往上读，就是一个请求被处理的顺序**：

```
┌─────────────────────────────────────────────────────┐
│  Web 层        FastAPI · Pydantic · asyncio          │  对外暴露 HTTP 接口
├─────────────────────────────────────────────────────┤
│  编排层        LangChain · LangGraph · LlamaIndex     │  把零件拼成应用 ← 本教程主体
│                AutoGen · CrewAI                       │
├─────────────────────────────────────────────────────┤
│  能力层        LLM SDK · Tool · Skill · MCP · A2A     │  具体能力，被编排层调用
├─────────────────────────────────────────────────────┤
│  知识层        RAG · Embedding · Vector DB            │  让模型用上私有知识
├─────────────────────────────────────────────────────┤
│  运行时        Context · Memory · Permission          │  让 Agent 稳定上生产的工程设施
│  (Harness)     Evaluation · Monitoring                │
└─────────────────────────────────────────────────────┘
```

### 4.2.1 各层职责与代表库

| 层 | 职责 | 代表库 | Java 类比 |
|---|---|---|---|
| **Web 层** | 把 AI 能力暴露成 HTTP API | FastAPI、Pydantic、asyncio | Spring Boot + Bean Validation + WebFlux |
| **编排层** | 把 LLM、检索、工具拼成应用 | LangChain、LangGraph、LlamaIndex | Spring AI、Langchain4j |
| **能力层** | 提供具体能力供编排层调用 | OpenAI 兼容 SDK、`@tool`、MCP、A2A | sdk-java、spring-ai-alibaba-mcp-gateway |
| **知识层** | 让模型用上私有知识 | RAG、Embedding、Chroma/Milvus/FAISS | 带向量索引的 Elasticsearch |
| **运行时** | 上下文管理、记忆、权限、评估、监控 | Harness（工程实践集合） | 暂无 |

### 4.2.2 逐层说明

**Web 层**——对外接口

- `FastAPI`：现代 Python Web 框架，基于类型提示**自动生成 OpenAPI 文档**（≈ Spring Boot + Swagger 一体）
- `Pydantic`：用类型注解定义数据模型并自动校验（≈ DTO + Bean Validation）
- `asyncio`：异步运行时。LLM 调用是 IO 密集型，异步能大幅提吞吐（≈ Reactor）

**编排层**——本教程主体

- `LangChain`：组件化编排 Prompt / 检索 / 记忆 / 工具（第六章）
- `LangGraph`：状态机式编排，处理循环、分支、人工介入（第六章）
- `LlamaIndex`：RAG 专用，检索侧更精细（第六章）
- `AutoGen` / `CrewAI`：多 Agent 协作框架

**能力层**——被调用的零件

- LLM SDK：DeepSeek / 通义 / 智谱，均 OpenAI 兼容
- `@tool`：把普通 Python 函数变成 LLM 可调用的工具
- `MCP`：标准化地对外暴露工具（一次封装，多 Agent 复用）
- `A2A`：Agent 之间的通信协议

**知识层**——私有知识

- `RAG`：先检索、再生成（第六、七章主线）
- `Embedding`：把文本转成向量
- `Vector DB`：Chroma（轻量本地）/ Milvus（大规模）/ pgvector

**运行时（Harness）**——上生产的保障

Context 压缩、Memory 持久化、Permission 权限、Evaluation 评测、Monitoring 监控。这些不是某个库，而是一套工程实践。

### 4.2.3 关于微调（本教程不展开）

前面五层都是**"用现成 LLM 做应用"**。还有一类工作是**微调 / 后训练**：在基座模型上用自有数据继续训练，把风格或领域知识"烧"进权重。主流工具：LoRA/PEFT、Unsloth、TRL。

**本教程边界**：绝大多数业务用 **RAG + Prompt** 就能解决私有知识问题，不必微调。只有"风格必须固化进权重"或"数据极敏感不能外发"时才考虑。知道有这门技术、何时该用它即可。

---

## 4.3 八个基础术语

这八个词会反复出现在文档、评审、面试里。**不理解它们，后面每章都会卡。**

| # | 术语 | 一句话定义 | Java 类比 |
|---|---|---|---|
| 1 | **Prompt** | 给 LLM 的输入文本，含系统设定、上下文、示例、问题 | HTTP 请求体 |
| 2 | **Token** | LLM 处理文本的最小单元（不是字符，也不是单词） | 字节 |
| 3 | **Context** | 单次请求 LLM 能"看见"的最大 token 数 | 方法栈大小 |
| 4 | **Embedding** | 把文本转成向量，让机器能算语义相似度 | 特征提取 |
| 5 | **Retrieval** | 从向量库里召回最相似的 Top-K 片段 | ES search |
| 6 | **Tool Calling** | LLM 决定"要调哪个函数"，应用层执行后把结果回灌 | 反射调用 |
| 7 | **Memory** | 跨轮次的会话状态（LLM 本身无状态） | HttpSession |
| 8 | **Agent** | LLM + 工具 + 循环决策 | 会自己选 API 的 Service |

### 4.3.1 Prompt

不只是用户问题，还包含系统设定、上下文、示例。工程化 Prompt 通常长这样：

```
[系统设定] 你是企业知识库助手，只根据提供的上下文回答。
[上下文]   {检索到的文档片段}
[示例]     问：xxx 答：xxx
[用户问题] {当前问题}
```

核心：**把期望的输出格式、约束、示例都写清楚**，输出才稳定。

### 4.3.2 Token

LLM 计费和上下文窗口的基本单位。粗略换算：

- 英文：1 个单词 ≈ 1.3 token
- 中文：1 个汉字 ≈ 2 token

```python
print(response.usage)
# {prompt_tokens: 32, completion_tokens: 26, total_tokens: 58}
```

`prompt_tokens` 是输入消耗，`completion_tokens` 是输出消耗。**输出 token 通常比输入贵 3–5 倍**——这直接影响你的成本设计（长输出慎用）。

### 4.3.3 Context

单次请求能"看见"的最大 token 数：GPT-4o 约 128K、Claude 3.5 约 200K。

**关键认知**：这是硬上限。超了就必须**截断、压缩或分块**。长对话不是无限制的，到点必须压缩——这就是运行时层要解决的问题。

### 4.3.4 Embedding

把文本变成一串数字，语义相近的文本向量也相近：

```
"今天天气很好" → [0.12, -0.45, 0.78, ..., 0.03]   # 比如 512 维
"今日气候不错" → [0.11, -0.44, 0.80, ..., 0.05]   # 相似度高
"我想吃火锅"   → [-0.33, 0.67, 0.12, ..., -0.89]  # 相似度低
```

两个向量算**余弦相似度**，越接近 1 越相似。这是 RAG 的地基。

### 4.3.5 Retrieval

用户问题 → Embedding → 向量库近邻搜索 → 返回 Top-K 片段。

注意它是**近似**的：找的是"最接近的 K 个"，不是精确匹配，所以可能不准，需要 Rerank 精排（第六章详讲）。

### 4.3.6 Tool Calling

四步闭环：

```
1. 应用把"可用工具的 schema"和用户问题一起发给 LLM
2. LLM 返回"我要调 get_weather('北京')"
3. 应用执行 get_weather('北京')，得到 {"temp": 25}
4. 应用把结果回灌给 LLM，LLM 生成自然语言"北京今天 25 度"
```

**关键安全认知**：LLM 不直接执行代码，它只返回"要调什么、参数是什么"。真正执行的是应用层。LLM 不可信，不能让它可以随便操作文件系统。

### 4.3.7 Memory

LLM 本身无状态——每次调用都是独立的。多轮对话靠的是**把历史消息每次带上**：

```python
history = [
    {"role": "user", "content": "我叫张三"},
    {"role": "assistant", "content": "你好张三"},
]
# 下一轮把 history 全带上
client.chat.completions.create(messages=history + [{"role": "user", "content": "我叫什么"}])
# LLM 能答出"张三"，因为它在 history 里看到了
```

历史越长 token 越多，超窗口就要压缩或落库。

### 4.3.8 Agent

不是单次 API 调用，而是**循环**：

```
while 未完成:
    LLM 思考 → 决定调工具 → 执行工具 → 看结果 → 再思考 → ...
    直到 LLM 认为可以给出最终答案
```

这是 Agent 与普通 LLM 调用的本质区别：**自主多步推理**。

---

## 4.4 一次请求的完整调用链路

把五层和八个术语合起来，看用户问一句话之后发生了什么。以本教程第七章的 `ai_cs` 项目为例：

```
用户（员工）："年假满 3 年有几天？"
   │
   │ ① HTTP POST /api/chat                              [Web 层]
   ▼
FastAPI 路由 → Pydantic 校验请求体
   │
   │ ② 交给 Agent                                      [编排层]
   ▼
LangChain create_agent（内部是一个 LangGraph 状态图）
   │
   │ ③ LLM 判断：这是制度问题，该调 search_policy       [能力层 · Tool Calling]
   ▼
检索工具 search_policy(query)
   │
   │ ④ 多路召回：向量检索 + BM25 各召回 20 条            [知识层]
   │ ⑤ RRF 融合 → Cross-Encoder Rerank 精排 → Top 4
   ▼
Chroma 向量库（企业制度文档已切分入库）
   │
   │ ⑥ 检索结果回灌给 LLM，LLM 基于片段生成回答         [能力层 → 编排层]
   ▼
回答文本 + 来源引用 + 调用过的工具名
   │
   │ ⑦ 组装响应、记日志、返回                            [Web 层]
   ▼
用户看到："入职满 3 年享 10 天年假/年（来源：leave_policy.txt）"
```

**七个步骤对应的层与术语**：

| 步 | 动作 | 所在层 | 涉及术语 |
|---|---|---|---|
| ① | HTTP 接口接收与校验 | Web 层 | — |
| ② | 进入 Agent 编排 | 编排层 | Agent |
| ③ | LLM 决定调用哪个工具 | 能力层 | Tool Calling、Prompt |
| ④ | 向量 + 关键词多路召回 | 知识层 | Embedding、Retrieval |
| ⑤ | 融合与精排 | 知识层 | Retrieval（Rerank） |
| ⑥ | 基于片段生成回答 | 编排层 | Prompt、Context、Token |
| ⑦ | 组装响应、日志、返回 | Web 层 | — |

**三个要点**：

1. **一次提问可能调多次 LLM**。第 ③ 步判断要调工具、第 ⑥ 步生成答案，是两次独立调用——这直接决定延迟和成本。
2. **知识层解决"模型不知道"**，能力层解决"模型做不到"。前者给模型喂资料，后者让模型能动手。
3. **整条链路里，Java 那套工程经验全部适用**：分层、依赖注入、异常处理、幂等、可观测性——只是换了库名。

---

## 4.5 技术选型速查

拿到需求时，按这张表定位该用什么：

| 你的需求 | 选它 | 一句话理由 |
|---|---|---|
| 写个 API 给前端/其他服务调用 | **FastAPI** | 类型驱动 + 自动文档，最接近 Spring Boot 的体验 |
| 让模型基于公司文档回答 | **LlamaIndex / LangChain + Chroma** | RAG 全流程有封装，检索质量可调 |
| 让模型按固定流程办事（带循环/人工介入） | **LangGraph** | 状态机式编排，流程可控、可恢复 |
| 让模型能查数据库、调内部 API | **Tool Calling**（`@tool`） | 模型决定调什么，应用层执行 |
| 把内部系统标准化暴露给多个 Agent | **MCP** | 一次封装，多 Agent 复用 |
| 处理表格数据 | **Pandas** | 类 SQL 操作，替代手写循环 |
| 写个定时跑的小工具 | **标准库就够了** | 第二章 2.8–2.9 那套，零依赖，不用引框架 |
| 就要个能对话的界面 | 别自己写 | 先用现成产品验证需求，再谈自研 |

> **两条选型纪律**：
> ① **别急着上框架**——能用一个脚本解决的，不要引 LangChain。
> ② **别被框架营销带偏**——先想清楚"我的瓶颈是检索质量还是流程控制"，再选工具。

---

## 4.6 课程地图：后面各章落在这张图的哪里

```
第一章 安装与配置        ── 工具准备（不属于五层里任何一层）
第二章 语法与脚本        ── 语言基础 + 单文件脚本能力
第三章 工程化            ── 项目组织能力
第四章 技术栈速览        ── 就是这张地图本身    ← 你在这里
第五章 FastAPI           ── Web 层             → taskflow 项目
第六章 LangChain 与 RAG  ── 编排层 + 知识层     → 多路召回 / Rerank / 评估
第七章 实战项目 ai-cs    ── 全部五层串起来      → 可运行的企业客服系统
```

**学完本章你应该能回答**：

1. AI 应用分成哪五层？各层的代表库是什么？
2. Prompt / Token / Context / Embedding / Retrieval / Tool Calling / Memory / Agent 分别是什么？
3. 用户问一句话，系统里经历了哪七步？哪几步会消耗 token？
4. 拿到"做个企业知识库问答"的需求，从哪一层开始动手？

---

## 本章小结

**三句话**：

1. **Python 是 AI 工具链的原生地**——SDK 官方优先、实验快、数据生态全、框架一等公民。Java 不必替换，负责业务与网关即可。
2. **五层地图是本章最该记住的东西**：Web 层（暴露接口）→ 编排层（拼装应用）→ 能力层（提供零件）→ 知识层（喂私有知识）→ 运行时（保稳定）。
3. **八个术语是通用词汇**，尤其要分清三组：Embedding（文本→向量）vs Retrieval（取回片段）；Prompt（给模型的输入）vs Context（模型能看见的总量）；Tool Calling（模型要动手）vs Agent（模型自主多轮决策）。

**下一步**：

| 你的目标 | 去看 |
|---|---|
| 把能力暴露成 HTTP 接口 | 第五章 FastAPI |
| 用 LangChain 编排、做高质量 RAG | 第六章 |
| 看五层怎么串成一个真实系统 | 第七章 |
