# python-ai-cs · 蜗牛学苑 AI 咨询助手（Python 版）

> 基于政策文档的生产级 RAG 系统：政策咨询 + 学习情况自助查询 + 咨询/上门预约全流程 + 检索评测体系。
> 技术栈：**Python 3.13 + FastAPI + Redis Stack（RediSearch）+ ONNX cross-encoder 精排**

---

## 一句话架构

```
学员提问
   ↓
FastAPI /api/chat（纯政策问答，附引用来源）
   ↓
混合检索管线
   ├─ 查询扩展（LLM 改写为政策检索式）
   ├─ 双路召回：向量路（DashScope 嵌入 + RediSearch KNN）+ BM25 路（RediSearch 全文索引）
   ├─ RRF 融合（按名次 1/(k+rank) 合并）
   └─ 精排（本地 ONNX cross-encoder，取 top-5）
   ↓
LLM 基于片段生成（带 [n] 引用，资料未提及即拒答）

FastAPI /api/assistant/chat（全能力助手）
   ↓
同一检索管线 + 工具（学习情况查询 / 预约）+ 多轮记忆
```

## 与 Java 版（langchain4j-rag-app）的关系

本项目是 Java 版 `langchain4j-rag-app` 的 **Python 等效实现**，**不是简化版**：

| 维度 | Java 版 | Python 版 |
|------|---------|-----------|
| 语义边界分块 | `MarkdownBlockParser` + `ChunkContext` + `PolicyChunkingService` | **同算法移植**，20 项不变量测试对齐 |
| 混合检索 | 查询扩展 + 向量路 + BM25 路 + RRF + 精排 | **同管线移植** |
| 精排模型 | `langchain4j-onnx-scoring`（bge-reranker-base 量化版） | `onnxruntime` + `tokenizers` 直连推理，**分数同量级** |
| 向量库 | Redis Stack（community-redis 模块） | Redis Stack（**redis-py 直连，JSON schema 完全兼容**） |
| 工具副作用回传 | `ToolCallRecorder` | **同设计**（服务端记录为准，不采信模型转述） |
| 接口契约 | `/api/chat`、`/api/assistant/chat`、… | **完全一致**，前端静态资源可直接复用 |

**两个项目可共享同一份知识库**（同一 Redis 实例、同一索引、同一文档存储目录），
向量 JSON 结构逐字段兼容。

## 目录结构

```
python-ai-cs/
├── docs/
│   ├── ARCHITECTURE.md          # 架构设计（含全部踩坑记录）
│   └── eval/retrieval-cases.json # 检索评测集（20 条口语化问法）
├── src/
│   ├── core/          # 配置 / 日志 / 统一响应 / 依赖装配
│   ├── db/            # SQLAlchemy 模型 + 种子数据
│   ├── rag/           # RAG 核心：分块 / 向量库 / BM25 / 精排 / 混合检索
│   ├── tools/         # Function Calling 工具 + 副作用记录器
│   ├── agents/        # 助手编排（检索 + 工具 + 记忆）
│   ├── services/      # 业务服务层
│   └── api/           # FastAPI 路由 + 请求响应模型
├── static/            # Vue3 + Element Plus 对话界面（无构建步骤）
├── scripts/           # 建库 / 评测 / 阈值标定
└── tests/             # pytest
```

## 快速开始

### 1. 环境准备

```bash
cd /d/code/trainning/ai/python-ai-cs
python -m venv .venv
pip --python .venv/Scripts/python.exe install -r requirements.txt
```

> ⚠️ 本机 `venv` 内的 `pip` 在沙箱环境下无法联网，需用**系统 pip 指向 venv 解释器**安装
> （`pip --python .venv/Scripts/python.exe install ...`）。

### 2. 配置环境变量

```bash
export DEEPSEEK_API_KEY=sk-...        # 对话模型
export DASHSCOPE_API_KEY=sk-...       # 嵌入模型
export RERANKER_MODEL_PATH=D:/models/bge-reranker-base/model_quantized.onnx
export RERANKER_TOKENIZER_PATH=D:/models/bge-reranker-base/tokenizer.json
```

可选：`.env` 文件（已加入 `.gitignore`）。

### 3. 启动向量库

```bash
docker run -d --name rag-redis -p 6379:6379 redis/redis-stack-server:latest
```

### 4. 准备知识库

```bash
# 批量导入政策文档到上传存储（内容一致自动跳过）
python scripts/rebuild_kb.py --import ../rag-data/documents

# 或通过接口上传
curl -X POST http://127.0.0.1:8082/api/admin/knowledge/documents -F "file=@xx.md"
```

### 5. 启动服务

```bash
python -m src.main                    # 默认 127.0.0.1:8082
python -m src.main --port 8090         # 指定端口
```

打开 <http://127.0.0.1:8082/> 即可使用对话界面。

## 常用命令

```bash
# 知识库重建（清向量 → 加载 → 分块 → 嵌入 → 入库 → 登记）
python scripts/rebuild_kb.py

# 检索评测（hit@1 / hit@5 / MRR，与上次结果对比）
python scripts/evaluate.py --verbose

# 消融实验（关闭查询扩展以消除 LLM 采样噪声）
python scripts/evaluate.py --no-expansion

# 无答案阈值标定（语料变化后必须重跑）
python scripts/calibrate_threshold.py

# 测试
.venv/Scripts/python.exe -m pytest tests/ -q
```

## 接口清单

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/health` | 健康检查 / 配置自检 |
| POST | `/api/chat` | 政策问答（单轮，返回引用来源）—— 测评无干扰基线 |
| POST | `/api/assistant/chat` | 智能助手（政策 + 工具 + 多轮记忆） |
| DELETE | `/api/assistant/conversation` | 重置会话 |
| GET | `/api/assistant/conversation/status` | 活跃会话数 |
| GET | `/api/admin/knowledge/documents` | 已登记知识文档 |
| POST | `/api/admin/knowledge/documents` | 上传知识文档（multipart，字段名 `file`） |
| DELETE | `/api/admin/knowledge/documents/{docKey}` | 删除文档（存储 + 向量 + 登记三处清理） |
| POST | `/api/admin/knowledge/documents/import` | 目录批量导入 |
| POST | `/api/admin/knowledge/reload` | 重建知识库 |
| POST | `/api/admin/eval/retrieval` | 检索评测（`?mode=hybrid\|vector`） |

## 实测结果

**检索质量**（20 条口语化评测用例，真实模型 + 真实向量库）：

| 指标 | hybrid（混合检索） | vector（单一向量召回） |
|------|------------------|----------------------|
| hit@1 | **100%**（20/20） | 100%（20/20） |
| hit@5 | **100%**（20/20） | 100%（20/20） |
| MRR | **1.0** | 1.0 |
| 平均检索耗时 | 5062 ms | 5086 ms |

> 当前语料只有 1 份文档，两种模式区分度不足——混合检索的收益需要**多文档语料**才能体现
> （Java 版在 12 份文档上测得 hit@1 74.2% → 83.9%）。

**端到端验证**（真实模型 + 真实 Redis）：

- 政策问答：三大方向与 21800 元学费全部命中，引用 `[1][3][4]` 正确，5 条来源带分数
- 预约全流程：`checkAvailability` → 追问缺失信息 → `createAppointment`，
  单号 `AP20261027001` **模型转述与 sideEffects 一致**，手机号落库脱敏
- 身份校验：手机后 4 位错误与学号不存在返回**统一话术**（不泄露学号存在性）
- 业务拦截：超窗口日期被拒绝且**未落库**
- 防幻觉：知识库外问题明确回答「现行政策文件未提及该项」

详见 `docs/ARCHITECTURE.md`（含全部踩坑记录与设计决策依据）。
