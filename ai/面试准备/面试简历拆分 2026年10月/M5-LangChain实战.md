# M5 LangChain 实战：Chain 与 RAG 应用

> 上一模块：[M4 记忆与会话状态](M4-记忆与会话状态.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M6 LangGraph 实战](M6-LangGraph实战.md)

**模块目标**：学完你能独立完成以下事情——

1. 用 LCEL 的 `|` 拼出「检索 → 条件分支 → 生成」RAG 链，并说清 stream / batch / ainvoke / with_retry 四种能力从哪来
2. 写出一个带引用编号、无资料自动拒答的完整 RAG 工程文件
3. 用 `create_agent` 搭出工具调用 Agent，并讲清它与 [M2 手写最小 Agent 循环](M2-手写最小Agent循环.md) 的等价关系
4. 按 langchain 0.3.x 与 1.x 写出正确的 import 入口
5. 用决策表判断一个需求「用框架 vs 不用框架」

**前置依赖**：已完成 M3（有可用的 retriever）；环境与密钥管理见 M0。
**预计用时**：阅读约 30 分钟 + 动手约 3 小时。

## 一、知识点详解

### 1.1 LCEL：用 `|` 描述数据流

**是什么**：LCEL（LangChain Expression Language）把 prompt、模型、输出解析器、检索器这些「Runnable」组件，用 Unix 管道风格的 `|` 串成一条声明式数据流。写 `prompt | llm | parser`，你描述的是「数据怎么流」，不是「先调谁再调谁的过程」。

**解决什么问题**：手写调用链时，「调用、流式、批处理、异步、重试」五种诉求要各写一遍胶水代码；换模型、换检索器要改多处。

**不这样做的后果**：每加一个环节多一层 if/else；流式与批处理永远欠账；想换 embedding 提供商得翻遍业务代码。

**内部怎么运转**：`a | b` 的产物是 `RunnableSequence`，每个组件实现同一个 Runnable 协议，协议的核心抽象方法只有一个——`invoke(input) -> output`。`stream` / `batch` / `ainvoke` / `with_retry` 全部是协议层的默认实现：上游不需要知道下游怎么消费，组合时能力自动叠加。这就是「写三行链，白得四种能力」的根本原因。

```text
prompt ──|──► llm ──|──► StrOutputParser
   │           │            │
ChatPrompt   ChatModel      str
(填变量)     (调 API)    (取 .content)
```

### 1.2 `|` 免费送的四种能力：stream / batch / ainvoke / with_retry

四种能力分别对应四种真实生产诉求，逐个看。

#### stream：首 token 延迟

```python
for chunk in (prompt | llm | parser).stream({"topic": "向量数据库"}):
    print(chunk, end="", flush=True)
```

`RunnableSequence.stream` 逐段调用子组件的流式变换，第一个 token 到达就吐出，端到端首字延迟从「整段生成完」降到「首 token 到达」。Web 场景必须开——用户等待数秒无反馈就会刷新页面。

#### batch：并发吞吐

```python
results = chain.batch([{"topic": "LCEL"}, {"topic": "checkpointer"}])
```

默认线程池并发（`max_concurrency` 可调）。LLM 调用是纯 IO 等待，三倍输入通常接近线性加速。注意 batch 默认 fail-fast：一个输入抛异常整批失败，批量离线任务建议配 `return_exceptions=True`。

#### ainvoke：异步不阻塞

```python
answer = await chain.ainvoke({"topic": "RAG"})
```

异步版 invoke。同一进程同时服务多个请求（FastAPI、异步爬虫）时，同步 invoke 会阻塞事件循环，把并发打回串行。M12 部署篇会看到 ainvoke 与 SSE 的组合。

#### with_retry：链级重试

```python
import openai

robust = chain.with_retry(
    stop_after_attempt=3,
    retry_if_exception_type=(openai.RateLimitError, openai.APITimeoutError),
)
```

包一层 `RunnableRetry`，指数退避加抖动重试。关键细节：不指定 `retry_if_exception_type` 时它对所有异常重试——401 密钥错误也会重试三次，每次白等，还容易触发限流。重试必须按异常类型收窄。

### 1.3 组件生态与伙伴包

| 组件 | 职责 | 导入路径 |
|------|------|----------|
| `ChatPromptTemplate` | 消息模板与变量注入 | `langchain_core.prompts` |
| `BaseRetriever` / 具体检索器 | `invoke(query) -> List[Document]` | `langchain_core.retrievers` |
| `bind_tools` | 把工具 JSON Schema 绑给模型 | `ChatModel` 的方法 |
| `StrOutputParser` | `AIMessage -> str` | `langchain_core.output_parsers` |
| `RunnablePassthrough` | 原样透传并按需附加字段 | `langchain_core.runnables` |
| `RunnableBranch` | 链内条件分支 | `langchain_core.runnables` |

伙伴包与 langchain 主体解耦、独立发版：`langchain-openai`（`ChatOpenAI` / `OpenAIEmbeddings`）、`langchain-community`（社区集成）、`langchain-text-splitters`（M3 用的切分器）。1.x 之后不少 community 集成迁到了各模型厂商自有包，装包清单以官网最新文档为准。

### 1.4 create_agent：框架内部 vs M2 手写循环

LangChain 1.x 的统一 Agent 入口是 `create_agent`，它内部就是一张 [M6](M6-LangGraph实战.md) 会细讲的 LangGraph 图。把它的内部与 M2 手写循环逐行对照：

| 循环环节 | M2 手写循环 | create_react_agent 内部 |
|----------|-------------|--------------------------|
| 消息历史 | 自己维护 `messages: list` | `State.messages`，由 `add_messages` reducer 合并 |
| 调模型 | `openai.chat.completions.create` | `model` 节点 = `llm.bind_tools(tools).invoke` |
| 发现工具调用 | `if msg.tool_calls:` | 条件边：`last.tool_calls` 非空 → 去 `tools` 节点 |
| 执行工具 | 自己 `for call in ...` dispatch | `tools` 节点（`ToolNode`）统一调度 |
| 回填结果 | `messages.append(ToolMessage(...))` | 节点 `return {"messages": [...]}`，reducer 追加 |
| 循环 / 退出 | `while True` + `break` | 固定边 `tools -> model`；无 tool_calls → `END` |
| 状态与恢复 | 无，进程内存 | 可选 checkpointer 持久化，支持断点恢复 |

结论：预构建 Agent 不是黑魔法，只是把手写循环的每个环节换成了图的节点与边。好处是 `create_agent(...)` 返回的是 `CompiledGraph`——checkpointer、interrupt、流式、子图这些 M6 的能力可以直接往上接。

### 1.5 版本差异：LangChain 1.x 与 0.3.x 入口对照

| 场景 | 0.3.x 写法 | 1.x 写法 |
|------|------------|----------|
| 预构建 Agent | `from langgraph.prebuilt import create_react_agent` | `from langchain.agents import create_agent` |
| 旧 `AgentExecutor` | `from langchain.agents import AgentExecutor`（0.3 可用，已弃用） | 已移除，import 即报错 |
| `initialize_agent` | 0.3 已弃用 | 已移除 |
| 模型 / 提示词 / 解析器 | `langchain_openai` / `langchain_core.prompts` / `langchain_core.output_parsers` | 完全相同 |
| LCEL `\|` 与 Runnable 协议 | `langchain_core.runnables` | 完全相同 |
| 伙伴包 | `langchain-openai` 等独立版本 | 完全相同 |
| 返回值 | `AgentExecutor` 自定义封装 | `CompiledGraph`，可 `get_state` / 接 checkpointer |

迁移要点：0.3 → 1.x 的主体破坏只有「Agent 入口收编」这一处，LCEL 与伙伴包用法不动。老项目升级时全局搜 `AgentExecutor` 与 `initialize_agent` 逐个替换即可。

### 1.6 选型判断：用框架 vs 不用框架

| 场景 | 建议 | 理由 |
|------|------|------|
| 一次性脚本、固定两三步流程 | 不用框架，直接 SDK | 框架传递依赖上百 MB，脚本场景纯负担 |
| 需要 RAG 组件生态（加载器 / 切分器 / 向量库适配） | 用 LangChain | 生态适配器省掉大量胶水 |
| 快速原型验证想法 | 用 LangChain LCEL | 管道组合快，改一行换一个组件 |
| 精细控制 prompt 结构、协议细节、流式分片 | 不用或浅用 | 抽象泄漏时绕开，直接 SDK 更可控 |
| 需要循环、人工审批、状态持久化 | 直接上 LangGraph（M6） | LCEL 是有向无环图，表达不了循环 |
| 团队要统一可观测（Langfuse 等） | 用框架 | callback 体系成熟，M12 细讲 |
| 生产关键路径、极致性能与最小依赖面 | 浅用或不用 | 少一层抽象少一类升级事故 |

一句话决策：**调用少于三次、流程无分支无循环 → 不上框架；组件拼装与生态是刚需 → LCEL；出现循环 / 持久化 / 人工介入任一 → LangGraph。**

## 二、动手实践

### 2.0 环境准备

```bash
# 1) 建虚拟环境（Windows 与 macOS/Linux 同样适用）
python -m venv venv

# Windows（CMD / PowerShell）
venv\Scripts\activate
# Windows（Git Bash）/ macOS / Linux
source venv/Scripts/activate 2>/dev/null || source venv/bin/activate

# 2) 安装依赖（LangChain 1.x 线，本文默认）
pip install -i https://mirrors.aliyun.com/pypi/simple/ "langchain>=1.0,<2.0" langchain-openai python-dotenv

# 若你的项目必须留在 0.3.x：
pip install -i https://mirrors.aliyun.com/pypi/simple/ "langchain>=0.3,<0.4" langchain-openai langgraph python-dotenv
```

项目目录：

```text
m5-langchain/
├── .env                # 密钥，进 .gitignore
├── .gitignore
├── lcel_basics.py      # 步骤 1：三行链 + 四种能力
├── rag_chain.py        # 步骤 2：完整 RAG 链
├── react_demo.py       # 步骤 3：create_agent
└── direct_sdk.py       # 步骤 4：不用框架对照组
```

`.env` 样板（密钥只进这里）：

```text
OPENAI_API_KEY=sk-你的key
OPENAI_BASE_URL=https://api.openai.com/v1
```

`.gitignore`：

```text
venv/
.env
__pycache__/
```

国产模型替换（OpenAI 兼容，改 `base_url` + 模型名，其余代码不动）：

```python
# DeepSeek
llm = ChatOpenAI(model="deepseek-chat", base_url="https://api.deepseek.com", api_key=DEEPSEEK_KEY)
# 智谱 GLM
llm = ChatOpenAI(model="glm-4-plus", base_url="https://open.bigmodel.cn/api/paas/v4", api_key=GLM_KEY)
# 阿里 Qwen（百炼）
llm = ChatOpenAI(model="qwen-plus", base_url="https://dashscope.aliyuncs.com/compatible-mode/v1", api_key=DASHSCOPE_KEY)
# 本地 Ollama 零成本备选（本机已有 qwen3 系列）
llm = ChatOpenAI(model="qwen3:8b", base_url="http://localhost:11434/v1", api_key="ollama")
```

注意：工具调用（function calling）需要模型本身支持，Ollama 上的 qwen3 系列支持；换模型后若 Agent 不调工具，先怀疑模型能力而非代码。

### 步骤 1：三行链 + 四种内置能力

**目标**：跑通 `prompt | llm | parser`，分别触发 stream / batch / ainvoke / with_retry，亲眼看到「白得的能力」。

**操作**：新建 `lcel_basics.py`。

```python
"""M5 步骤 1：LCEL 三行链与四种内置能力"""
import asyncio
import time

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.prompts import ChatPromptTemplate
from langchain_core.output_parsers import StrOutputParser
from langchain_core.runnables import RunnableLambda

load_dotenv()


def get_llm():
    # 默认 gpt-4o-mini；国产模型改 base_url + 模型名，见 2.0 节
    return ChatOpenAI(model="gpt-4o-mini", temperature=0.7)


prompt = ChatPromptTemplate.from_template("用两句话向有经验的工程师解释：{topic}")
llm = get_llm()
parser = StrOutputParser()
chain = prompt | llm | parser  # 这就是全部：一条 RunnableSequence


def demo_stream():
    print("=== 1) stream：首 token 延迟 ===")
    for chunk in chain.stream({"topic": "向量数据库"}):
        print(chunk, end="", flush=True)
    print("\n")


def demo_batch():
    print("=== 2) batch：并发三输入 ===")
    topics = [{"topic": "LCEL"}, {"topic": "checkpointer"}, {"topic": "重试退避"}]
    t0 = time.time()
    results = chain.batch(topics)
    print(f"batch 3 个输入耗时 {time.time() - t0:.2f}s")
    t0 = time.time()
    for t in topics:
        chain.invoke(t)
    print(f"串行 3 个输入耗时 {time.time() - t0:.2f}s")
    print("第一条结果：", results[0][:60], "...")


async def demo_ainvoke():
    print("=== 3) ainvoke：异步调用 ===")
    answer = await chain.ainvoke({"topic": "RAG 的六个阶段"})
    print(answer[:80], "...")


def demo_retry():
    print("=== 4) with_retry：前两次失败第三次成功 ===")
    state = {"n": 0}

    def flaky(x):
        state["n"] += 1
        if state["n"] < 3:
            raise TimeoutError(f"模拟第 {state['n']} 次网络超时")
        return "第三次调用成功"

    flaky_chain = RunnableLambda(flaky).with_retry(
        stop_after_attempt=3,
        wait_exponential_jitter=False,  # 演示不等退避；生产保留默认抖动
    )
    print(flaky_chain.invoke({}))
    print("生产写法：chain.with_retry(stop_after_attempt=3, retry_if_exception_type=(RateLimitError, Timeout))")


if __name__ == "__main__":
    demo_stream()
    demo_batch()
    asyncio.run(demo_ainvoke())
    demo_retry()
```

**预期输出**：

```text
=== 1) stream：首 token 延迟 ===
向量数据库把文本转向量存储，用近似最近邻检索替代精确匹配……
=== 2) batch：并发三输入 ===
batch 3 个输入耗时 2.31s
串行 3 个输入耗时 6.12s
第一条结果： LCEL 是 LangChain 的表达式语言，用管道运算符组合组件……
=== 3) ainvoke：异步调用 ===
RAG 链路分为加载、切分、向量化、检索、重排与生成六个阶段……
=== 4) with_retry：前两次失败第三次成功 ===
第三次调用成功
生产写法：chain.with_retry(stop_after_attempt=3, retry_if_exception_type=(RateLimitError, Timeout))
```

**输出解读**：stream 段证明首 token 即输出，无需等整段生成完；batch 与串行耗时对比（约 1:3）证明默认线程池并发生效；retry 段证明重试逻辑挂在链外层，业务代码零改动。四种能力都不是 `chain` 自己实现的，是 Runnable 协议默认实现的自动叠加——这正是 1.2 节「免费能力」说法的落地。

**常见错误**：
- `chain.stream()` 抛 `KeyError`：prompt 占位符 `{topic}` 与传入字典的 key 必须逐字一致。
- batch 报 `KeyError`：batch 入参是「字典的列表」，每个字典键要齐全；直接传单个 dict 会被按字符迭代后直接报错。

### 步骤 2：完整 RAG 链工程（引用编号 + 拒答分支）

**目标**：写一个生产结构的 `rag_chain.py`：检索结果编号 → prompt 要求引用标注 → 检索为空走拒答分支 → 支持流式。

**操作**：新建 `rag_chain.py`。检索器用零成本关键词实现（接口与 M3 的 FAISS retriever 完全一致，可原地替换）。

```python
"""M5 步骤 2：完整 RAG 链——引用编号 + 无资料拒答分支"""
import re
from typing import List

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.documents import Document
from langchain_core.prompts import ChatPromptTemplate
from langchain_core.output_parsers import StrOutputParser
from langchain_core.retrievers import BaseRetriever
from langchain_core.runnables import RunnableBranch, RunnablePassthrough

load_dotenv()

DOCS = [
    Document(page_content="LangChain 1.x 用 create_agent 作为统一 Agent 入口，内部基于 LangGraph 的 StateGraph 实现 ReAct 循环。", metadata={"source": "docs/langchain-1x.md"}),
    Document(page_content="LCEL 使用管道运算符 | 组合 Runnable 组件，自动获得流式、批处理、异步与重试四种能力。", metadata={"source": "docs/lcel.md"}),
    Document(page_content="LangGraph 的 checkpointer 把图状态持久化，配合 thread_id 实现跨进程重启的会话恢复。", metadata={"source": "docs/langgraph.md"}),
    Document(page_content="RAG 标准链路包含文档加载、切分、向量化、检索、重排、生成六个阶段，评估可用 RAGAS。", metadata={"source": "docs/rag.md"}),
]


class KeywordRetriever(BaseRetriever):
    """零成本关键词检索器。生产环境把 docs 换成 M3 的 FAISS retriever 即可，
    对链来说只有 invoke(query) -> List[Document] 一个契约。"""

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


def format_docs_with_ids(docs: List[Document]) -> str:
    """给每篇资料编号，引用标注的锚点"""
    return "\n\n".join(
        f"[{i + 1}] {d.page_content}（来源：{d.metadata['source']}）"
        for i, d in enumerate(docs)
    )


RAG_PROMPT = ChatPromptTemplate.from_template(
    """你是严谨的技术文档助手。只依据下方资料回答，资料里没有的信息不要编造。

要求：
1. 引用资料时在句末标注编号，如 [1]、[2]
2. 资料不足以回答时，明确说缺什么

资料：
{context}

问题：{question}
"""
)

NO_ANSWER_PROMPT = ChatPromptTemplate.from_template(
    "知识库没有检索到与问题「{question}」相关的资料。"
    "请礼貌拒答：说明未找到相关资料，并建议用户更换关键词或补充知识库。"
)

# 正常 RAG 子链：上游已检索，这里只做编号与拼装
rag_chain = (
    RunnablePassthrough.assign(context=lambda x: format_docs_with_ids(x["docs"]))
    | RAG_PROMPT
    | llm
    | StrOutputParser()
)

# 拒答子链：不进 RAG prompt，直接生成拒答话术
no_answer_chain = NO_ANSWER_PROMPT | llm | StrOutputParser()

# 总链：先检索，按结果有无走分支——「先检索后条件分支」写法
full_chain = (
    RunnablePassthrough.assign(docs=lambda x: retriever.invoke(x["question"]))
    | RunnableBranch(
        (lambda x: len(x["docs"]) == 0, no_answer_chain),  # 无资料 → 拒答
        (lambda x: True, rag_chain),                        # 有资料 → 正常 RAG
    )
)

if __name__ == "__main__":
    questions = [
        "LangChain 1.x 的 create_agent 和 LCEL 是什么关系？",
        "checkpointer 怎么实现会话恢复？",
        "今天中午吃什么比较好？",
    ]
    for q in questions:
        print(f"\nQ: {q}")
        print(full_chain.invoke({"question": q}))

    print("\n=== 流式输出同一问题 ===")
    for chunk in full_chain.stream({"question": "RAG 的链路有哪些阶段？"}):
        print(chunk, end="", flush=True)
    print()
```

**预期输出**：

```text
Q: LangChain 1.x 的 create_agent 和 LCEL 是什么关系？
create_agent 是 LangChain 1.x 的统一 Agent 入口，内部基于 LangGraph 的 StateGraph 实现 ReAct 循环 [1]；而 LCEL 是用管道运算符 | 组合 Runnable 组件的表达式语言，两者处于不同抽象层 [2]。

Q: checkpointer 怎么实现会话恢复？
checkpointer 把图状态持久化，配合 thread_id 实现跨进程重启的会话恢复 [3]。

Q: 今天中午吃什么比较好？
抱歉，知识库中未检索到与「今天中午吃什么比较好？」相关的资料。建议您更换关键词，或向知识库补充相关文档后重试。

=== 流式输出同一问题 ===
RAG 的标准链路包含加载、切分、向量化、检索、重排与生成六个阶段 [4]。
```

**输出解读**：前两问句末的 `[1]` `[3]` 证明引用编号生效——编号由 `format_docs_with_ids` 生成、由 prompt 约束模型标注，审计时可对照编号回溯到 `metadata["source"]`；第三问命中拒答分支，证明「无资料不硬答」是工程结构保证的，不靠模型自觉；流式段证明分支链同样支持 stream，拒答与 RAG 两条子链对流式透明。

**常见错误**：
- 回答里没有 `[n]`：模型没遵守标注要求。把 temperature 调到 0，并在 prompt 里补一个 few-shot 示例句。
- 拒答分支不生效、模型照样编：检查 `RunnableBranch` 的条件顺序，第一个为 True 的分支胜出；`(lambda x: True, ...)` 必须放最后。

第二种写法（简单问题直接答，复杂问题才检索）把路由前移，省掉闲聊问题的检索成本：

```python
TECH_WORDS = ("langchain", "langgraph", "rag", "lcel", "checkpointer", "向量", "检索")

def route_by_complexity(x):
    q = x["question"].lower()
    is_tech = any(w in q for w in TECH_WORDS)
    return "rag" if (is_tech or len(x["question"]) > 12) else "direct"

routed_chain = RunnableBranch(
    (lambda x: route_by_complexity(x) == "direct", direct_chain),  # 短闲聊 → 直答
    (lambda x: True, full_chain),                                   # 技术问题 → 检索增强
)
```

与主写法的差别只在判断依据：主写法按「检索结果」分支（结果驱动），本写法按「查询特征」分支（成本驱动）。生产上两者常叠加：先按特征挡掉闲聊，再按结果兜底拒答。

### 步骤 3：create_react_agent 预构建 Agent

**目标**：用 1.x 入口 `create_agent` 搭出多工具 Agent，并与 M2 手写循环结构对照。

**操作**：新建 `react_demo.py`。

```python
"""M5 步骤 3：create_agent 预构建 ReAct Agent（LangChain 1.x 入口）"""
import ast
import operator
import re

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI
from langchain_core.tools import tool
from langchain.agents import create_agent

load_dotenv()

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


# 1.x 统一入口；内部即 LangGraph 的 create_react_agent
agent = create_agent(model="gpt-4o-mini", tools=[get_weather, calculator])

if __name__ == "__main__":
    result = agent.invoke(
        {"messages": [{"role": "user", "content": "上海天气怎么样？顺便帮我算一下 99*99"}]}
    )
    for m in result["messages"]:
        calls = getattr(m, "tool_calls", None)
        if calls:
            print(f"[{m.type}] tool_calls={[(c['name'], c['args']) for c in calls]}")
        else:
            print(f"[{m.type}] {m.content}")
```

**预期输出**：

```text
[human] 上海天气怎么样？顺便帮我算一下 99*99
[ai] tool_calls=[('get_weather', {'city': '上海'}), ('calculator', {'expression': '99*99'})]
[tool] 多云，29°C
[tool] 9801
[ai] 上海现在多云，气温 29°C；99*99 等于 9801。
```

**输出解读**：消息序列 `human → ai(tool_calls) → tool → tool → ai` 就是 M2 手写循环一次完整迭代的展开。本轮模型一次并行发出两个 tool_call——M2 讲过并行调用，框架侧由 tools 节点批量执行后一次性回填。`create_agent` 的返回值是 `CompiledGraph`，所以 M6 的 checkpointer、interrupt 可以直接接到这个 agent 上，无需重写。

**常见错误**：
- `ImportError: cannot import name 'create_agent' from 'langchain.agents'`：你装的是 0.3.x，该入口在 0.3.x 不存在，改用 `from langgraph.prebuilt import create_react_agent`（见文件末替代写法）。
- 模型不调工具直接瞎编：确认模型支持 function calling；Ollama 本地模型需较新版本；也可在提问里显式要求「需要实时数据必须调用工具」。

0.3.x 项目的替代写法（追加到同一文件末尾即可切换）：

```python
# 若你的项目锁在 langchain 0.3.x：
# from langgraph.prebuilt import create_react_agent
# llm = ChatOpenAI(model="gpt-4o-mini", temperature=0)
# agent = create_react_agent(llm, tools=[get_weather, calculator])
```

### 步骤 4：对照实验——同一需求，用框架 vs 不用框架

**目标**：把「天气查询 + 循环」用 OpenAI SDK 裸写一遍，量化框架到底帮你做了什么。

**操作**：新建 `direct_sdk.py`（不 import 任何 langchain 包）。

```python
"""M5 步骤 4：对照组——不用框架，OpenAI SDK 裸写 Agent 循环"""
import json

import openai
from dotenv import load_dotenv

load_dotenv()
client = openai.OpenAI()  # 自动读取 OPENAI_API_KEY / OPENAI_BASE_URL

WEATHER_DB = {"北京": "晴，26°C", "上海": "多云，29°C", "深圳": "阵雨，31°C"}

# 工具 schema 全部手写：框架里 @tool 一句话搞定
TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "get_weather",
            "description": "查询指定城市的实时天气。city 为中文城市名，例如：上海。",
            "parameters": {
                "type": "object",
                "properties": {"city": {"type": "string", "description": "中文城市名"}},
                "required": ["city"],
            },
        },
    }
]


def run_tool(name: str, args: dict) -> str:
    if name != "get_weather":
        return f"未知工具：{name}"
    city = args.get("city", "")
    return WEATHER_DB.get(city, f"未收录城市「{city}」")


def main():
    messages = [{"role": "user", "content": "上海天气怎么样？"}]
    while True:  # 循环控制也全部手写：框架里是条件边
        resp = client.chat.completions.create(
            model="gpt-4o-mini", messages=messages, tools=TOOLS
        )
        msg = resp.choices[0].message
        messages.append(msg)
        if not msg.tool_calls:
            print(msg.content)
            return
        for call in msg.tool_calls:  # 分发与回填也手写
            result = run_tool(call.function.name, json.loads(call.function.arguments))
            messages.append(
                {"role": "tool", "tool_call_id": call.id, "content": result}
            )


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
上海现在多云，气温 29°C。
```

**输出解读**：功能与步骤 3 等价，但没有 `create_agent` 时，工具 schema（约 15 行 JSON）、循环控制、tool_calls 分发、ToolMessage 回填全部要手写——这正是 M2 手写循环的成本，也是框架的价值所在。同时注意：裸写版本对 prompt 结构、消息格式有 100% 控制权，没有抽象泄漏。

| 维度 | 不用框架（direct_sdk.py） | 用框架（react_demo.py） |
|------|---------------------------|--------------------------|
| 代码量 | 约 70 行（单工具） | 约 55 行（双工具 + 安全求值） |
| 传递依赖 | openai + python-dotenv | langchain + langgraph 全树 |
| 工具 schema | 手写 JSON | `@tool` 自动生成 |
| 循环控制 / 回填 | 手写 | 图的节点与边 |
| 重试 / 流式 / 可观测 | 自己接 | `with_retry` / `stream` / callback 开箱即用 |
| 精细控制 | 最高 | 抽象泄漏时要敢绕开 |

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| `chain.invoke()` 返回 `AIMessage` 而不是字符串 | 链尾没接 `StrOutputParser` | 链尾接 `StrOutputParser()`，或自己取 `.content` |
| `with_retry` 对 401 密钥错误也重试三次，每次白等 | 不指定异常类型时默认对所有异常重试 | 配 `retry_if_exception_type=(RateLimitError, APITimeoutError)`，认证类错误直接失败 |
| `chain.batch([...])` 报 `KeyError` | 输入字典键不齐全，或把单个 dict 当成了 batch 输入 | batch 接收「字典的列表」，每个字典的键与 prompt 占位符一致 |
| 检索结果直接进 prompt 报「expected str, got list」 | `Document` 列表没转成字符串 | 加 `format_docs` 把 `List[Document]` 拼成编号文本 |
| 手工构造 `ToolMessage` 调 API 报 400：must have tool_call_id | 漏了 `tool_call_id` 字段 | `ToolMessage(content=..., tool_call_id=call["id"])` |
| 0.3.x 项目 `from langchain.agents import create_agent` 直接 ImportError | `create_agent` 是 1.x 才收编的入口 | 0.3.x 用 `from langgraph.prebuilt import create_react_agent` |
| 流式输出中文全部粘连 | chunk 无分隔且 `print` 默认换行 | `print(chunk, end="", flush=True)`，流式结束后补一个换行 |

## 四、自检清单

- [ ] 跑 `lcel_basics.py`，确认 batch 耗时明显低于串行（比例约 1:3），并能解释为什么
- [ ] 把 `rag_chain.py` 的 `DOCS` 临时清空，确认三个问题全部走拒答分支，再恢复
- [ ] 给 `rag_chain.py` 加第 4 个问题「checkpointer 和 thread_id 的关系」，确认答案句末带 `[3]`
- [ ] 把 `react_demo.py` 的模型换成 `deepseek-chat` + DeepSeek base_url，同一问题跑通
- [ ] 打印 `agent.get_graph().draw_mermaid()`，数出 model / tools 两个节点与一条条件边
- [ ] 把 `lcel_basics.py` 的 flaky 函数改为第 4 次才成功，确认抛 `RetryError` 而不是静默吞掉
- [ ] 断网跑一次 `rag_chain.py`，确认报错信息可读（能看出是连接问题而非语法问题）

## 五、延伸练习

1. **双路 RAG**：把步骤 2 扩展成「短问题直答、长问题检索」的双路结构（用 `RunnableBranch` + 查询长度路由），并用 10 个问题对比两路的平均耗时与答案质量。
2. **引用可点击**：修改 `format_docs_with_ids`，让最终回答末尾附带完整来源列表（提示：用 `RunnablePassthrough.assign` 把 `docs` 一路带到链尾，链尾用自定义 parser 拼接）。
3. **条件检索**：在检索后加一层「相关性阈值」分支——最高分文档低于阈值即拒答（提示：改造 `KeywordRetriever` 让 `_get_relevant_documents` 返回带分数的结果，分支条件读阈值）。

## 六、面试考点

**Q1：LCEL 的 `|` 本质是什么？为什么它能免费提供流式和重试？**
30 秒骨架：`a | b` 构造 `RunnableSequence`，本质是声明式 DAG 组合；Runnable 协议核心只有一个 `invoke`，`stream` / `batch` / `ainvoke` / `with_retry` 都是协议层默认实现，组合时自动叠加——所以写三行链就得到四种能力。

**Q2：`with_retry` 有什么使用禁忌？**
30 秒骨架：默认对所有异常重试，认证错误、参数错误也会白等；必须用 `retry_if_exception_type` 收窄到限流与超时；退避要加抖动防惊群。

**Q3：`create_agent` 内部是什么？和手写循环什么关系？**
30 秒骨架：内部是一张 LangGraph 图：model 节点 + tools 节点 + 条件边；与手写循环逐行等价——消息历史对应 `State.messages`，tool_calls 分发对应 tools 节点，while 退出条件对应条件边；返回 `CompiledGraph`，可继续接 checkpointer 与 interrupt。

**Q4：什么情况下不用 LangChain？**
30 秒骨架：一次性脚本、固定两三步流程、需要精细控制协议细节或抽象泄漏时；直接用 SDK 手写，依赖更少、控制更强。判断标准：调用少于三次且无分支无循环就不上框架。

**Q5：LangChain 1.x 相对 0.3.x 最大的变化是什么？**
30 秒骨架：Agent 入口收编——`AgentExecutor` / `initialize_agent` 移除，统一为 `langchain.agents.create_agent`，内部即 LangGraph 图；LCEL、伙伴包、Runnable 协议完全不变，老项目升级主要是替换 Agent 入口。
