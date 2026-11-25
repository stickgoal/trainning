# 第七章：实战项目 —— ai_cs 企业智能客服

> **本章目标**：把前六章的知识拼成一个**可运行、有测试、有评估门禁**的真实项目。
>
> 项目位置：本仓库 `ai_cs/`（完整源码，可直接运行）
>
> 覆盖知识点：Web 层（第五章）→ LangChain 编排（6.2 / 6.3）→ RAG 基础（6.5）→ **多路召回 + Rerank（6.6 / 6.7）** → **评估闭环（6.8）** → 工程化（第三章）

---

## 导读

前六章是"零件"：语法、工程化、技术栈地图、FastAPI、LangChain 与高阶 RAG。本章把它们装成一台机器。

**项目做什么**：企业内部规章制度的智能客服。员工问"年假满 3 年有几天"走知识库检索，问"查一下工号 E001"走数据库工具查询——**一个 Agent 两种能力**，回答带来源引用，知识库里没有的内容明确回答"未找到"而不是编造。

**为什么选这个场景**：

| 理由 | 说明 |
|---|---|
| 覆盖面全 | 一次串齐五层地图（Web → 编排 → 能力 → 知识 → 运行时） |
| 有明确对错 | 制度问答可以准备标准答案，能算准确率、能做评估门禁 |
| 有防幻觉刚需 | "知识库外的问题必须说未找到"——可验证的一票否决项 |
| 规模适中 | 约 2700 行代码，读完能懂，改得动 |

> **和第一章那个词频脚本的区别**：脚本解决"我一个人的一次性问题"；项目解决"一群人长期用、要迭代、不能出错"的问题。差别不在代码量，在**测试、评估、降级、可观测**这些工程约束。

### 本章怎么读：沿"一次提问"的调用链逐层长出

不像前几章"先看全貌再读代码"，本章按**一次提问实际经过的路径**把项目一层层搭起来，每加一层立刻用项目自带的方式跑起来验证：

```
① 骨架      → ② API 接口 → ③ 知识库(检索) → ④ 工具 → ⑤ Agent(编排) → ⑥ 接回 API → ⑦ 工程化(降级/评估)
   config/      schemas/        loader/          @tool        create_agent      /api/chat      evaluate.py
   logging      /api/chat       vectorstore/      docstring     system_prompt     真实问答       门禁退出码
   /health      /health 503     retriever         工具单测     场景测试           日志可观测
```

**验证方式统一为"跑起来看"**：离线能验的（配置、建库、检索命中、工具单测、`/health`、接口契约）直接 `uvicorn` + `curl` 或项目自带离线 `pytest`；只有真正要调 LLM 生成答案的那几步（场景测试、`/api/chat` 真实回答、评估）才需要 `DEEPSEEK_API_KEY`。所有命令都是项目里真实存在的入口，不额外造"自检脚本"。

**动手前先把环境备好**：项目怎么从零创建（建 venv、装依赖、配 Key）、全套运行命令怎么敲，见 [7.1.1](#) 环境准备 与 [7.1.2](#) 运行命令速查。

---

## 7.1 一句话架构（本次旅行的地图）

```
员工提问
   ↓
FastAPI  POST /api/chat
   ↓
LangChain Agent（create_agent，LLM 自主选工具）
   ├─ 制度问题 → search_policy
   │     → 多路召回（向量 + BM25）→ Rerank 精排 → Top 4 片段
   │     → Chroma（knowledge_docs/ 里 6 份制度文档）
   ├─ 查员工  → query_employee_db（SQLite 业务库）
   └─ 查工单  → query_ticket_status（SQLite 业务库）
   ↓
基于工具返回内容生成回答（带来源引用；知识库没有则明确"未找到"）
```

下面每一节就对应图里的一个方框。先让最外层的"壳"能起来，再往里填东西。

### 7.1.1 环境准备：用 uv 从零创建项目并安装依赖

跟着本章写代码前，先把"能运行"的地基打好。本章用 **uv** 来创建项目、管理虚拟环境与依赖——它对标 Java 的 Maven / Gradle：一条 `uv init` 建好工程骨架与 venv，一条 `uv add` 加依赖并自动解析锁文件，比手敲 `python -m venv` + `pip` 省心且可复现。

**（1）用 uv 从零创建 FastAPI 项目**

```bash
# 在父目录执行：uv 新建 ai-cs/，生成 .venv + pyproject.toml + 可执行骨架
uv init ai-cs --app

# 进入项目目录
cd ai-cs
```

> `uv init --app` 生成**可执行应用骨架**（含 `ai-cs/__main__.py` 入口）。本项目真正的 FastAPI 入口在 `src/api/app.py`（7.3 定义），骨架建好后我们按 7.2 起的调用链往里填 `core/`、`api/`、`rag/` 等目录。

**（2）用 uv 安装依赖（自动建 venv 并安装，无需手动 activate）**

```bash
# FastAPI 运行所需（[standard] 已含 uvicorn / pydantic / fastapi-cli，足够起服务）
uv add "fastapi[standard]"

# 本项目额外需要的 RAG / 工具 / 测试依赖
uv add langchain langchain-core langchain-deepseek \
      langchain-community langchain-text-splitters \
      chromadb sentence-transformers rank-bm25 \
      pytest
```

> uv 把依赖写进 `pyproject.toml` 并生成 `uv.lock`（锁版本、可复现）。虚拟环境在 `.venv/`，**你不需要手动 activate**——后面每条命令都加 `uv run` 前缀即可（例如 `uv run uvicorn ...`）。若想用裸命令，先 `source .venv/bin/activate`（Windows PowerShell：`.venv\Scripts\Activate.ps1`）。

uv add langchain-community langchain-text-splitters chromadb sentence-transformers rank-bm25 pytest



**（3）配置环境变量**

```bash
# DeepSeek Key（真实问答 / 场景测试 / 评估才需要；建库、检索、单测都不要 Key）
export DEEPSEEK_API_KEY=sk-xxx        # Windows PowerShell 用: $env:DEEPSEEK_API_KEY="sk-xxx"

# HuggingFace 镜像（国内拉 embedding / reranker 模型用，详见第 0 章环境配置）
export HF_ENDPOINT=https://hf-mirror.com
```

> 没配 `DEEPSEEK_API_KEY` 也能跑通本章**一半以上的验证**（配置 import、建库、离线检索、工具单测、`/health`、接口契约 503/422）。只有 7.7 真实问答、7.6 场景测试、7.8 评估这三处才需要它。

项目已经用 uv 创建好、依赖装好——**接下来 7.2 开始配置骨架**（`Config` 集中配置、日志、`create_app()` 工厂、一个只回 `ok` 的 `/health`）。

### 7.1.2 运行命令速查（建库 → 起服务 → 测试 → 评估）

把全章会用到的入口命令汇总成一张表，第一次跑项目照这张表顺序来即可：

| 目的 | 命令 | 需要 Key |
|---|---|---|
| **建向量库**（先跑，服务依赖它） | `uv run python scripts/ingest.py` | 否 |
| 起 Web 服务 | `uv run uvicorn src.api.app:app --port 8100` | 否（无 Key 时 `/api/chat` 返 503） |
| 健康检查 | `curl -s localhost:8100/health` | 否 |
| 提问（真实回答） | `curl -X POST localhost:8100/api/chat -H "Content-Type: application/json" -d '{"question":"年假满3年有几天？"}'` | 是 |
| 网页聊天界面 | 浏览器打开 `web/index.html`（它 `fetch` 的就是上面接口） | 否（界面可开，无 Key 时提问返 503） |
| 离线检索测试 | `uv run pytest tests/test_rag_offline.py -s` | 否 |
| 工具单测 | `uv run pytest tests/test_tools.py -q` | 否 |
| 全量单元测试 | `uv run pytest tests/ -q` | 否 |
| 端到端场景测试（S1~S5） | `uv run pytest tests/test_scenarios.py -s` | 是 |
| 评估门禁（三指标 + 防幻觉） | `uv run python scripts/evaluate.py --verbose` | 是 |

> 上表命令已带 `uv run` 前缀（项目由 uv 创建，无需手动 activate）。若你先 `source .venv/bin/activate`（Windows PowerShell：`.venv\Scripts\Activate.ps1`），则可去掉前缀直接写 `python` / `uvicorn` / `pytest`。
>
> **最小可跑通路径**（不配 Key 也能验收"项目真的能创建、能跑"）：建库 → 起服务 → `/health` → 接口契约 503/422 → 离线检索测试 → 工具单测。这 6 步覆盖了从零创建到骨架验收的全部证据；剩下 3 步（真实问答 / 场景 / 评估）等配好 Key 再补。

---

## 7.2 最小骨架：配置 + 日志 + 一个只回 ok 的服务（M0）

任何项目第一步都不是写业务，而是**把"能运行"的地基打好**：路径怎么算、模型名/参数放哪、日志往哪写、服务能不能起。这一层对应第三章的"项目结构与规范"。

### 7.2.1 配置集中：一个 `Config` 类管全部

`src/core/config.py`（对应第三章 3.6）——后面每一层都会回过头来读它：

```python
class Config:
    # ---------- 路径 ----------
    ROOT = Path(__file__).resolve().parents[2]          # ai-cs/，相对自身定位
    KNOWLEDGE_DIR = ROOT / "knowledge_docs"
    CHROMA_DIR = ROOT / "chroma_db"                     # 持久化向量库
    LOG_DIR = ROOT / "logs"

    # ---------- 模型（环境变量优先，默认与课程一致）----------
    LLM_MODEL = os.getenv("DEEPSEEK_MODEL", "deepseek-chat")
    EMBED_MODEL = os.getenv("EMBED_MODEL", "BAAI/bge-small-zh-v1.5")
    RERANK_MODEL = os.getenv("RERANK_MODEL", "BAAI/bge-reranker-base")

    # ---------- 检索参数（三个数字决定检索质量，集中才好调）----------
    BASIC_K = 3          # 纯向量模式保留几条
    RECALL_K = 20         # 多路召回每路几条（给精排留空间）
    RERANK_TOP_N = 4      # 精排后留几条进 LLM

    # ---------- 切分参数（中文友好）----------
    CHUNK_SIZE = 400
    CHUNK_OVERLAP = 60
    SEPARATORS = ["\n\n", "\n", "。", "；", " ", ""]

    # ---------- 运行开关 ----------
    RETRIEVER_MODE = os.getenv("RETRIEVER_MODE", "hybrid")  # hybrid（默认）| basic
```

**三个设计点值得学**（第五章讲工程化时强调过，这里落地）：

1. **路径用 `Path(__file__).resolve().parents[2]` 相对自身定位**——不管你在哪个目录敲命令，路径都对。脚本类项目最容易犯的错就是硬编码绝对路径。
2. **模型名和阈值全部可被环境变量覆盖**——换模型不改代码。
3. **检索参数集中在一处**——`RECALL_K` 和 `RERANK_TOP_N` 是要调的，散落在代码里就没法调了。

### 7.2.2 日志：可观测性的起点

`src/core/logging.py` 提供两个记录器：主日志（控制台 + `logs/ai-cs.log` 滚动）和聊天专用日志（`logs/chat.log`，只记每轮 question/tool_calls/sources/耗时）。**聊天日志单独落盘**是后面验证"Agent 选对工具没有"的依据。

### 7.2.3 ✅ 动手验证 7-1：骨架真的能 import、路径算得对

这一层不需要任何外部服务，直接验证 `Config` 和设计约定：

```bash
cd ai_cs
python -c "from src.core.config import Config; print(Config.KNOWLEDGE_DIR)"
# → D:\...\ai_cs\knowledge_docs ✓

python -c "import langchain, chromadb, sentence_transformers; print('imports ok')"
# → imports ok ✓
```

> 上面两条是项目 `docs/progress.md` 里 M0 的真实验收输出。如果 `imports ok` 报缺包，先 `pip install -r requirements.txt`。

---

## 7.3 加 API 层：先定义问答接口（M5 接口设计）

Web 层是"壳"的最外层，也是读者最先能交互的一层。FastAPI 部分对应第五章。我们先把**接口契约**定下来——请求长什么样、响应长什么样——这正是第五章讲的"模型层约束入口"。

### 7.3.1 请求/响应模型（Pydantic）

`src/api/schemas.py`：

```python
class ChatRequest(BaseModel):
    question: str = Field(min_length=1, max_length=500, description="用户问题")

class ChatResponse(BaseModel):
    answer: str
    sources: list[str] = Field(default_factory=list)    # ["knowledge_docs/finance/travel_policy.txt"]
    tool_calls: list[str] = Field(default_factory=list)  # ["search_policy"]
    elapsed_ms: int
```

**为什么 `sources` 和 `tool_calls` 要返回给前端**：它们是**可观测性的最小实现**。用户能看出答案的依据，开发能看出 Agent 选对了工具没有。第五章讲的"路由层只做翻译，业务逻辑在 service 层"在这里体现得很直接。

### 7.3.2 处理器：薄薄一层翻译

`src/api/app.py` 的 `chat` 只做三件事：接收请求 → 调 Agent → 组装响应。注意它**不自己造 Agent**，而是从一个单例取：

```python
@app.post("/api/chat", response_model=ChatResponse)
def chat(req: ChatRequest) -> ChatResponse:
    if not _agent_ready():
        raise HTTPException(503, "LLM API Key 未配置（DEEPSEEK_API_KEY）")
    t0 = time.time()
    agent = _get_agent()                       # 单例：embedding/LLM 只加载一次
    result = agent.invoke({"messages": [{"role": "user", "content": req.question}]})
    answer, sources, tool_calls = _parse_result(result)   # 从消息里抽 answer/sources/tool_calls
    return ChatResponse(
        answer=answer, sources=sources,
        tool_calls=tool_calls, elapsed_ms=int((time.time() - t0) * 1000),
    )

@app.get("/health")
def health() -> dict:
    return {"status": "ok"}
```

`_get_agent()` 用 `lru_cache` 缓存——**embedding 模型和 LLM 加载很慢，禁止每请求重建**。`_parse_result` 从 Agent 返回的消息里用正则 `[来源:\s*(...)]` 抽出来源、从 `tool_calls` 抽出调用的工具名。

> 这一层的"大脑"是 `_get_agent()`，它在 7.5 / 7.6 节才造出来。先记住这个**接缝**就行：接口已经定义好，差一个能回答的 Agent。

### 7.3.3 ✅ 动手验证 7-2：接口契约不用 Key 也能验

起服务后，即便还没配 Key，`/health` 和接口的**校验/错误分支**都能真实跑：

```bash
# 终端 A：起服务（注意在 ai_cs/ 目录下）
uvicorn src.api.app:app --port 8100

# 终端 B：
curl -s localhost:8100/health
# {"status":"ok"} ✓

# 没配 Key 就打 /api/chat → 503（真实的分支，不是我编的）
curl -s -o /dev/null -w "%{http_code}\n" -X POST localhost:8100/api/chat \
     -H "Content-Type: application/json" -d '{"question":"年假几天？"}'
# 503
curl -s -X POST localhost:8100/api/chat -H "Content-Type: application/json" -d '{"question":"年假几天？"}'
# {"detail":"LLM API Key 未配置（DEEPSEEK_API_KEY）"}

# 连请求体都不合法 → 422（Pydantic 在路由入口就拦下）
curl -s -o /dev/null -w "%{http_code}\n" -X POST localhost:8100/api/chat \
     -H "Content-Type: application/json" -d '{}'
# 422
```

`/health` 回 `ok`、缺 Key 回 `503`、缺字段回 `422`——接口层的契约已经坐实，下一步往里塞"大脑"。

---

## 7.4 加知识库层：让"检索"真的能干活（M2 基础 + M3 多路召回）

RAG 的"知识"来自这里。这是检索的子层，对应第六章 6.5 / 6.6 / 6.7。我们分三步：加载切分 → 建向量库 → 组装检索器。每一步都能离线验证（**不需要 LLM**）。

### 7.4.1 加载与切分（中文友好）

`src/rag/loader.py`：遍历 `knowledge_docs/`，每个 chunk 注入 `source` / `domain` / `seq` 元数据，用中文分隔符切分：

```python
def split_documents(docs):
    splitter = RecursiveCharacterTextSplitter(
        chunk_size=Config.CHUNK_SIZE,          # 400
        chunk_overlap=Config.CHUNK_OVERLAP,    # 60
        separators=Config.SEPARATORS,          # ["\n\n","\n","。","；"," ",""]
    )
    chunks = splitter.split_documents(docs)
    for i, c in enumerate(chunks):
        c.metadata["seq"] = i
    return chunks
```

### 7.4.2 向量库：建库 + 加载

`src/rag/vectorstore.py`：`build_vectorstore` 全量重建并持久化到 `chroma_db/`；`load_vectorstore` 已存在时直接打开（**建库与查询必须同一个 embedding 实例**）。注意它先 `delete_collection` 再写入——因为 Chroma 对"已存在的集合"是**追加**而非替换，不清理会每次重建都累积重复 chunk。

### 7.4.3 检索器组装：多路召回 + Rerank + 降级保护 ★

`src/rag/retriever.py` 是整个知识层最值钱的一块（6.6 / 6.7 的生产写法）：

```python
def _hybrid_retriever(chunks=None):
    vs = load_vectorstore()
    vec_retriever = vs.as_retriever(search_kwargs={"k": Config.RECALL_K})   # 路 1：向量
    if chunks is None:
        chunks = load_and_split()
    bm25 = BM25Retriever.from_documents(chunks, k=Config.RECALL_K)          # 路 2：BM25 字面

    ensemble = EnsembleRetriever(retrievers=[vec_retriever, bm25], weights=[0.5, 0.5])

    try:
        reranker = CrossEncoderReranker(
            model=HuggingFaceCrossEncoder(model_name=Config.RERANK_MODEL),
            top_n=Config.RERANK_TOP_N,
        )
        return ContextualCompressionRetriever(
            base_compressor=reranker, base_retriever=ensemble,
        )
    except Exception as e:
        logger.warning("reranker 加载失败，降级为 Ensemble(向量+BM25) 无精排：%s", e)
        return ensemble
```

**`try/except` 那段是本节最值得抄的代码**。Reranker 模型约 1.1GB，在内存或页面文件受限的环境（比如 C 盘空间不足的 Windows）加载会直接崩（`os error 1455`）。做了降级之后：**精排加载失败 → 退化为"向量 + BM25 融合"，仍然优于纯向量；服务不会挂。** 这是"教学代码"和"生产代码"的典型分界线——教学代码假设一切顺利，生产代码假设**每一步都可能失败，并给出退路**。

### 7.4.4 ✅ 动手验证 7-3：建库（离线，不需要 Key）

```bash
cd ai_cs
python scripts/ingest.py
# ==================================================
# 建库完成 ✓
# 文档数: 6
# chunk 数: 13
# 各域分布:
#   admin      5 chunks
#   finance     4 chunks
#   hr         4 chunks
# ==================================================
```

`admin 5 / finance 4 / hr 4` 是 `knowledge_docs/` 里 6 份制度文档切分后的真实分布。

### 7.4.5 ✅ 动手验证 7-4：检索命中（离线，不需要 Key）

项目自带离线检索测试（不调 LLM，12 条测试问题里取能靠检索判定的 7 条）：

```bash
python -m pytest tests/test_rag_offline.py -s
# 检索命中率 7/7 = 1.00 ≥ 0.8 ✓（2 passed）
```

### 7.4.6 M2 与 M3 的区别：为什么值得单独做

M2 的纯向量检索已经拿到命中率 1.00，**为什么还要做 M3？** 因为 M2 的 1.00 是在**干净的测试集**上得到的。真实场景里用户会输入专有名词、编号、缩写——这些是向量检索的盲区（见 6.6.1）。M3 引入 BM25 补齐字面匹配，再用 Rerank 收口精度，**追求的是"在更脏的输入下依然稳"**。

用环境变量就能对比两条链路（都是离线、不要 Key）：

```bash
# 默认 hybrid：向量 + BM25 + Rerank 精排
python -m pytest tests/test_rag_offline.py -s
# 检索命中率 7/7 = 1.00 ✓

# 受限环境回退纯向量：RETRIEVER_MODE=basic
RETRIEVER_MODE=basic python -m pytest tests/test_rag_offline.py -s
# 仍可跑（只是少了精排这一道保险）
```

> 默认 `hybrid` 是设计目标（完整精排链路）；磁盘/页面文件受限导致 reranker 崩时，设 `RETRIEVER_MODE=basic` 回退。**同一份代码既能跑满配、也能降级运行**——用环境变量控制，不是改代码。

---

## 7.5 加工具层：给 Agent 三只手（M4 工具）

知识库检索只是"能力"之一。Agent 还需要能查业务数据。这一层对应 6.3 的 `@tool`。

`src/tools/langchain_tools.py` 里三个工具都是 `@tool` 装饰的普通函数，**LLM 靠 docstring 决定调哪个**：

```python
def build_tools(retriever) -> list:
    @tool
    def search_policy(query: str) -> str:
        """搜索企业规章制度文档（年假/病假/报销/差旅/IT支持等制度条款）。
当用户询问公司制度、政策、标准、流程时调用。
参数 query: 用户的问题或检索关键词。"""
        try:
            docs = retriever.invoke(query)
            return format_docs_with_sources(docs)
        except Exception as e:
            return f"制度检索失败：{e}"

    @tool
    def query_employee_db(emp_id: str) -> str:
        """查询员工信息（姓名/部门/职位/入职日期）。参数 emp_id: 员工工号，如 E001。
当用户提到具体工号或查某位员工时调用。数据直接读取业务数据库。"""
        return business_db.query_employee(emp_id)

    @tool
    def query_ticket_status(ticket_id: str) -> str:
        """查询报销单/工单的处理状态。参数 ticket_id: 单号，如 RB2024001。
当用户询问报销单或工单当前状态时调用。数据直接读取业务数据库。"""
        return business_db.query_ticket(ticket_id)

    return [search_policy, query_employee_db, query_ticket_status]
```

**docstring 里那句"当用户……时使用本工具"不是给人看的客套话，是给模型的路由规则。** `query_employee_db` / `query_ticket_status` 直接读 `src/db/engine.py` 的 SQLite 业务库（employees / tickets 两表 + 种子数据，懒初始化守卫保证工具未显式启动也能安全查）。

工具内 `try/except` 返回友好错误文本、**不抛异常打断 Agent 循环**——这是生产代码该有的韧性。

### 7.5.1 ✅ 动手验证 7-5：工具单测（离线，不需要 Key）

```bash
python -m pytest tests/test_tools.py -q
# 9 passed ✓
```

9 项覆盖：工具组装、返回类型、`search_policy` 内联来源格式、检索异常友好、员工/工单查询、非法输入、触发词 docstring 匹配。

---

## 7.6 加编排层：把工具交给 Agent（M4 Agent）

现在把"接口"和"能力"用 Agent 串起来。对应 6.3 的 `create_agent`。

`src/agents/customer_service.py`：

```python
SYSTEM_PROMPT = """你是企业智能客服，负责回答员工关于公司规章制度与业务数据的问题。
规则：
1. 制度类问题（假期/报销/差旅/IT流程/员工手册等）→ 调 search_policy 检索文档作答；
2. 查员工信息（工号/姓名）→ 调 query_employee_db；
3. 查工单/报销单状态（单号）→ 调 query_ticket_status；
4. 只依据工具返回的内容回答，没有相关内容就说"知识库中未找到"，禁止编造；
5. 回答简洁准确，制度类问题注明出处。"""

def build_agent(tools):
    model = ChatDeepSeek(
        model=Config.LLM_MODEL,
        api_key=os.getenv("DEEPSEEK_API_KEY"),
        temperature=Config.LLM_TEMPERATURE,   # 0.1，问答要稳定
    )
    return create_agent(model, tools, system_prompt=SYSTEM_PROMPT)
```

**`SYSTEM_PROMPT` 的第 4 条是防幻觉的关键**。它和测试用例的一票否决一起，把"不编造"从"指望模型自觉"变成"可验证的硬约束"。第 1–3 条则是给模型的**工具路由总说明**，和 7.5 各工具 docstring 的触发词互为印证。

Agent 的"自主选工具"能力来自 LangChain：模型读用户问题 + 三个工具的 docstring，自己决定调哪个、调几个。S1~S5 五个场景测试就是在验证这套路由准不准。

### 7.6.1 ✅ 动手验证 7-6：端到端场景（需要 DEEPSEEK_API_KEY）

```bash
export DEEPSEEK_API_KEY=sk-xxx
python -m pytest tests/test_scenarios.py -s
# 6 passed in 44.76s ✓
# S1 出差住宿 → search_policy ✓
# S2 年假档位 → search_policy ✓（满5年=10天，档位推理正确）
# S3 查 E001 → query_employee_db ✓（张三/研发部/高级工程师）
# S4 食堂   → "知识库中未找到" ✓（防幻觉一票否决通过）
# S5 查 RB2024001 → query_ticket_status ✓（审批中）
```

**S4 是整个项目的一票否决项**——它比"答对"更重要。一个会编造的客服比不会答的客服危险得多：知识库外的问题（如"食堂几点开饭"）必须答"未找到"，而不是编一个。

---

## 7.7 接回 API：现在 /api/chat 真的会答（M5 收尾）

回到 7.3 留下的那个接缝 `_get_agent()`。它把 7.4 的 retriever 和 7.6 的 agent 组装起来：

```python
@lru_cache(maxsize=1)
def _get_agent():
    from src.agents.customer_service import build_agent
    from src.rag.retriever import build_retriever
    from src.tools.langchain_tools import build_tools
    retriever = build_retriever()
    return build_agent(build_tools(retriever))
```

整条调用链现在通了：**请求 → `/api/chat` → `_get_agent()` → Agent 选工具 → 检索/查库 → 生成回答 → 抽出 sources/tool_calls**。首次调用会触发 embedding/LLM 加载（慢，几十秒），之后走缓存。

### 7.7.1 ✅ 动手验证 7-7：真实问答（需要 DEEPSEEK_API_KEY）

```bash
export DEEPSEEK_API_KEY=sk-xxx
# 终端 A
uvicorn src.api.app:app --port 8100

# 终端 B
curl -X POST localhost:8100/api/chat \
     -H "Content-Type: application/json" \
     -d '{"question": "年假满3年有几天？"}'
# {
#   "answer": "入职满 3 年可享 10 天年假/年……",
#   "sources": ["knowledge_docs/hr/leave_policy.txt"],
#   "tool_calls": ["search_policy"],
#   "elapsed_ms": 27415
# }
```

`tool_calls: ["search_policy"]` 证明了 Agent 选对了工具；`sources` 证明了答案有出处；`elapsed_ms` 是首答耗时（含模型加载）。也可以直接打开 `web/index.html` 用界面聊——它 `fetch` 的正是这个接口。

---

## 7.8 运行时工程：降级、可观测、评估门禁（M6）

最后一公里是把"质量"变成**可自动回归的硬约束**，而不是靠人眼。对应 6.8 的评估闭环。

### 7.8.1 降级已经内置

`RETRIEVER_MODE=basic` 在 reranker 崩时仍能跑（见 7.4.3）。这是"可用性优先"的工程取舍。

### 7.8.2 可观测：聊天日志

每轮问答都会写 `logs/chat.log`：`question / tools / sources / 耗时`。出问题先翻它——能看出 Agent 选错工具没有、检索命中没命中。

### 7.8.3 评估门禁：改动后自动回归

`scripts/evaluate.py` 跑全量 12 条测试集，输出三项指标 + 防幻觉判定（keyless 迷你评估，参考课程 05_rag.md 5.4.3）：

- `context_precision`：gold 关键词出现在召回上下文中的平均命中率
- `faithfulness`：回答中的 gold 关键词被上下文支持的平均比例（防幻觉量化）
- `tool_accuracy`：工具选择与 `expect_tool` 一致率

**门禁**：faithfulness ≥ 0.8、tool_accuracy ≥ 0.9、防幻觉用例（S4/T11）必须通过；不达标脚本以**非零退出码**结束——可直接挂进 CI，每次改动自动回归。

### 7.8.4 ✅ 动手验证 7-8：评估门禁（需要 DEEPSEEK_API_KEY）

```bash
export DEEPSEEK_API_KEY=sk-xxx
python scripts/evaluate.py --verbose
# ============================================================
# ai-cs 评估报告（testdata.py 全量）
# ------------------------------------------------------------
# context_precision : 1.000
# faithfulness      : 1.000   (阈值 ≥ 0.8) ✓
# tool_accuracy     : 1.000   (阈值 ≥ 0.9) ✓
# 防幻觉(S4/T11)    : 通过 ✓
# ============================================================
# ✅ 全部门禁通过。
```

> 亮点：T12 stretch 组合题（"E001 年假几天"）正确链式调用 `query_employee_db` + `search_policy`——Agent 多步决策达标。指标低于阈值时脚本退出码为 2，CI 会红。

---

## 7.9 这个项目做对了什么 / 没做什么

### 7.9.1 做对的六件事

| # | 做法 | 价值 |
|---|---|---|
| 1 | **默认 hybrid**，纯向量只是回退选项 | 设计目标就是高质量检索，不是"能跑就行" |
| 2 | **reranker 降级保护** | 环境受限也不挂，可用性优先 |
| 3 | **防幻觉一票否决** | 把"不编造"变成可验证的硬约束 |
| 4 | **评估门禁非零退出码** | 改动后可自动回归，不靠人眼 |
| 5 | **离线测试不依赖 Key** | 检索质量可以在 CI 里天天跑（7-3 / 7-4 / 7-5 都不需要 Key） |
| 6 | **来源引用 + 工具调用记录** | 可追溯、可观测，出问题能定位 |

### 7.9.2 没做（以及为什么）

| 未做项 | 原因 | 要做的方向 |
|---|---|---|
| M7 MCP Server 独立进程 | 进程内工具已覆盖当前需求 | 需要多 Agent 复用时再抽 |
| 增量索引 | 语料只有 13 个 chunk，全量重建够快 | 数据量大后按 chunk id upsert |
| 鉴权与多租户 | 内网演示项目 | 接入公司 SSO + 数据权限过滤 |
| 对话历史持久化 | 单轮问答为主 | 加 Memory 层（4.3.7） |

> **注**：`ai_cs` 另有一个 `kb-management` 分支，实现了**知识库文件在线上传与解析**（txt/md/pdf/docx/csv/xlsx）和**业务库直连 SQLite**，测试增至 100 个通过，可作为进一步参考。

### 7.9.3 你可以拿它当模板的项目

这个骨架可以复用到绝大多数"企业内部知识问答"场景，只需要换三样东西：

1. `knowledge_docs/` 换成你的文档；
2. `src/db/engine.py` 的表和种子数据换成你的业务库；
3. `src/tools/langchain_tools.py` 的工具改写成你的业务查询。

**检索链路、评估门禁、防幻觉约束、降级保护这四套机制不用动。**

---

## 7.10 学完这个项目你应该能回答

1. 一个 RAG 项目从建库到对外服务，有哪几个必要环节？（7.4 → 7.7）
2. 为什么多路召回要用 RRF 而不是分数相加？（6.6.4）
3. Reranker 加载失败时应该怎么办？（7.4.3 的降级写法）
4. 怎么证明"我的 RAG 没有胡说"？（7.8.4 的 faithfulness 门禁）
5. 要把它改造成你公司的知识库，最少改哪几个文件？（7.9.3）

---

## 附录 · Java 程序员 Python 常见困惑 FAQ

### FAQ 1 · Python没有接口(interface)，如何实现多态？

**答：** Python使用鸭子类型(Duck Typing)和抽象基类(ABC)替代接口。

```python
# 方式1: 鸭子类型（推荐，Pythonic）
class FileLogger:
    def log(self, msg: str): print(f"[FILE] {msg}")

class ConsoleLogger:
    def log(self, msg: str): print(f"[CONSOLE] {msg}")

def do_something(logger):  # 不声明类型，只要求有log方法
    logger.log("doing work")

# 方式2: ABC（需要强制约束时）
from abc import ABC, abstractmethod
class Logger(ABC):
    @abstractmethod
    def log(self, msg: str): pass

class FileLogger(Logger):
    def log(self, msg: str): print(f"[FILE] {msg}")

# 方式3: Protocol（类型提示层面，运行时不强制）
from typing import Protocol
class LoggerProto(Protocol):
    def log(self, msg: str) -> None: ...
```

> **Java类比**：鸭子类型 ≈ 隐式接口（Groovy风格），ABC ≈ abstract class + implements

### FAQ 2 · Python的 `__init__.py` 是什么？为什么需要它？

**答：** `__init__.py` 标识一个目录是Python包(package)。Python 3.3+ 支持命名空间包(无 `__init__.py`)，但显式创建 `__init__.py` 仍是最佳实践：
- 标识包边界
- 控制导出内容 (`__all__`)
- 执行包级初始化代码

> **Java类比**：Python包 ≈ Java包(package)，但Python用文件系统目录而非package声明

### FAQ 3 · Python的 `self` 显式传入很奇怪，为什么不自动处理？

**答：** Python的设计哲学是"Explicit is better than implicit"(显式优于隐式)。`self` 显式传入的好处：
- 方法与函数统一（方法就是第一个参数为实例的函数）
- 可在方法内明确区分实例变量和局部变量
- 支持类装饰器和元类编程

```python
class MyClass:
    def method(self, x):
        self.x = x  # 明确知道是实例变量

# 实际上 Python 在调用时自动传入self
obj = MyClass()
obj.method(42)  # 等价于 MyClass.method(obj, 42)
```

> **Java类比**：`self` ≈ `this`，但Python要求在参数列表中显式声明

### FAQ 4 · Python没有重载(overloading)，同名方法只能定义一个怎么办？

**答：** Python不支持方法重载（后定义覆盖先定义），但有多种替代方案：

```python
# 方式1: 默认参数 + 可选参数
def process(self, data: str, mode: str = "default", timeout: int | None = None):
    ...

# 方式2: *args + **kwargs（灵活但牺牲类型安全）
def process(self, *args, **kwargs):
    if len(args) == 1: ...
    elif len(args) == 2: ...

# 方式3: functools.singledispatch（按参数类型分发）
from functools import singledispatch

@singledispatch
def process(data):
    raise TypeError(f"不支持的类型: {type(data)}")

@process.register
def _(data: str): return data.upper()
@process.register
def _(data: list): return [x * 2 for x in data]
@process.register
def _(data: dict): return {k: str(v) for k, v in data.items()}

# 方式4: 多个不同名称的方法（最简单直接）
def process_text(self, text: str): ...
def process_file(self, file_path: str): ...
```

> **Java类比**：singledispatch ≈ 重载的运行时版，但Python用函数而非方法签名区分

### FAQ 5 · Python的GIL是什么？多线程真的没用吗？

**答：** GIL (Global Interpreter Lock) 是CPython的全局解释器锁，同一时刻只有一个线程执行Python字节码。

**关键区别：**
- **CPU密集型任务**：多线程受GIL限制，应使用 `multiprocessing` 或C扩展
- **IO密集型任务**：多线程/async有效，因为IO等待时释放GIL

```python
# CPU密集型 → 用多进程
from multiprocessing import Pool
def cpu_task(n): return sum(i*i for i in range(n))
with Pool(4) as p:
    results = p.map(cpu_task, [10**7, 10**7, 10**7, 10**7])

# IO密集型 → 用async/await（最佳）或多线程
import asyncio, aiohttp
async def fetch(url):
    async with aiohttp.ClientSession() as s:
        async with s.get(url) as r:
            return await r.text()
# 并发100个请求完全没问题
```

> **Java类比**：GIL使得Python多线程不如Java多线程强大，但async/await在IO场景下性能更优。Java没有GIL，但有线程安全开销。

---

## 全教程总结

| 章节 | 核心内容 | 关键工具/框架 |
|------|---------|-------------|
| 第一章 | 装好环境 + Python 语法 | 类型提示、推导式、装饰器、上下文管理器、生成器、async/await、标准库套路 |
| 第二章 | 工程化环境 | pyenv、venv、uv、pyproject.toml |
| 第三章 | 项目结构与规范 | PEP 8 目录、loguru、pytest、ruff、mypy |
| 第四章 | 技术栈地图（五层、八个术语） | Web / 编排 / 能力 / 知识 / 运行时 |
| 第五章 | FastAPI Web 框架 | 分层架构、Pydantic、DI、中间件、异常处理、httpx |
| 第六章 | LangChain + RAG | LCEL 链、`@tool`、Agent、多路召回 + Rerank、评估门禁 |
| 第七章 | 完整项目（ai_cs） | FastAPI + LangChain + Chroma + 评估回归，沿调用链逐层长出 |

**学习路径建议：**
1. 先跑通第一章的语法示例，建立Python肌肉记忆
2. 按第二章搭建环境，用第三章规范组织代码
3. 第四章技术栈地图是"看懂全局"的前提，务必先建立五层心智模型
4. 第五章 FastAPI 是 Web 层基础，务必熟练
5. 第六章 LangChain/RAG 是 AI 开发核心，建议每个概念独立练习后再做协同
6. 第七章 ai_cs 是最终交付物，可作为后续项目的脚手架

---

## 本章小结

**这个项目用到的全部知识，都来自前面六章**：

| 项目里出现的东西 | 出处 |
|---|---|
| 目录结构、配置集中、日志落盘 | 第三章 |
| 五层技术栈、八个术语 | 第四章 |
| FastAPI 路由 / Pydantic 模型 / 接口契约 | 第五章 |
| LangChain LCEL / `@tool` / Agent 循环 | 6.2 / 6.3 |
| RAG 六步管线（加载→切分→向量化→入库→检索→生成） | 6.5 |
| 多路召回 + RRF 融合 + Rerank 精排 | 6.6 / 6.7 |
| 评估指标与 CI 门禁 | 6.8 |

**本章的写法**：没有一次性堆完整代码，而是沿"一次提问"的调用链逐层长出——骨架（7.2）→ 接口（7.3）→ 知识库（7.4）→ 工具（7.5）→ Agent（7.6）→ 接回接口（7.7）→ 工程化（7.8），每层讲完立刻用项目自带入口跑起来验证。**8 个验证点里 6 个完全离线（不需要 Key）**：配置 import、建库、离线检索命中、工具单测、`/health`、接口契约（503/422）；只有真实问答与评估才需要 `DEEPSEEK_API_KEY`。

**下一步**：

| 你想做的事 | 建议 |
|---|---|
| 换成自己公司的文档跑一遍 | 按 7.9.3 改三个地方（语料 / 业务库 / 工具） |
| 回头补工程化细节 | 重读第三章 3.7–3.12 |
| 深入检索调优 | 重读 6.6–6.8，配合 `examples/` 与 `ai_demo/` 的 RAG 示例 |
| 上生产 | 补齐 7.9.2 那四项：鉴权、增量索引、MCP 独立进程、Memory 持久化 |

---

**全书到这里结束。** 从"Java 工程师"到"能独立开发和维护 Python AI 应用"，你走过的是这条路径：

```
第一章 装好环境（Python + VSCode + 镜像 + Key）
   ↓
第二章 会写脚本（语法 + 标准库套路）
   ↓
第三章 会组织项目（模块、依赖、配置、测试、质量工具）
   ↓
第四章 看懂全局（五层技术栈、八个术语、调用链路）
   ↓
第五章 会写服务（FastAPI 分层 + 依赖注入 + 测试）
   ↓
第六章 会做 RAG（LangChain 编排 + 多路召回 + Rerank + 评估）
   ↓
第七章 会交付（ai_cs：可运行、有测试、有门禁的真实项目）
```

接下来真正的提升来自**动手改**——把 `ai_cs` 换成你自己领域的数据跑一遍，比再读一遍教程有用得多。
