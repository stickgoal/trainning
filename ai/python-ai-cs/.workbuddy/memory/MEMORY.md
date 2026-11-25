# python-ai-cs 项目长期记忆

蜗牛学苑 AI 咨询助手的 **Python 等效实现**（对标 Java 版 `D:\code\trainning\ai\langchain4j-rag-app`）。
不是简化版——语义边界分块、混合检索、RRF 业务键去重、ONNX 精排、工具副作用回传全部 1:1 移植。

工程范式参考 `D:\code\trainning\ai\AI-Native-Development\python4javaProgrammer\ai_cs`
（FastAPI + 分层 src/ + pytest + scripts/ 布局）。

## 状态

初始提交 `649198a`，工作树干净。67 项单测通过；检索评测 hit@1/hit@5 100%、MRR 1.0。
服务端口 **8082**（8080/8081 被占用）。

## 技术栈（已定稿）

Python 3.13 + FastAPI + SQLAlchemy 2.0 + redis-py + onnxruntime + tokenizers + httpx
**刻意不用 LangChain 主包**：核心价值都在手写实现里，LangChain 的 Redis VectorStore
schema 与本项目已验证的 KNN 语法冲突，且 chromadb/sentence-transformers 依赖过重。

## 关键决策

- **与 Java 版共享同一份知识库**：Redis JSON 结构逐字段兼容（`text`/`vector`/`docKey`/
  `title`/`category`/`version`/`effectiveDate`/`fileName`/`chunkIndex`/`chunkTotal`），
  同一索引 `rag-policy-index`、同一存储目录 `../rag-data/documents`。
  实测 Python 侧独立重建得 18 分块，与 Java 侧数量一致。
- **元数据键名用驼峰**（docKey/effectiveDate/fileName），但 `PolicyDocument` 字段是 snake_case
  → `chunking._metadata_of` 里有显式映射表。
- **不引入 LangChain Agent**：自写工具循环，以精确控制三个行为——检索片段不入记忆、
  工具错误回喂模型、副作用结构化回传。
- **ThreadLocal → ContextVar**：FastAPI 异步下同线程任务会交错，ThreadLocal 不安全。
- **业务库默认 SQLite**（`src/db/engine.py`），改 `DB_URL` 即切 MySQL。

## Python 侧新踩的坑（都已写入注释与 ARCHITECTURE.md）

1. **RediSearch KNN 语法方括号内必须有空格**：`"*=>[ KNN 3 @vector $BLOB AS score ]"`，
   写成 `"(*=>[KNN ...])"` 报 `Syntax error at offset 2 near >[`。
   正确语法取自 Java 侧 `langchain4j-community-redis` 源码的 `QUERY_TEMPLATE`。
2. **RETURN 字段用 JSONPath 且不带 AS**：`"RETURN","2","$.text","$.docKey"`；
   带 AS 报 `RETURN path AS name - must be accompanied with NAME`。
   返回结果字段以 JSONPath 为键（`$.text`），**必须保留 `"$"` 根 JSON 兜底解析**。
3. **tokenizer padding 必须显式配置且不能固定 length**：
   `enable_padding(pad_id=0, pad_token="<pad>")` 不设 length，
   再由 `_encode_pairs` 按批次最大长度手动补齐。固定 `length=64` 会与
   `enable_truncation(max_length=512)` 相互作用 → `inhomogeneous shape`。
4. **无答案阈值必须按自己的语料标定**：Java 版的 -1.5 是基于它 12 份文档/233 分块标定的，
   本项目语料（1 文档/18 分块）实测 in-domain 最低 -3.97、out-domain 最高 -5.78，
   照搬 -1.5 会**误杀 5/20**（hit@1 从 100% 掉到 75%）。
   已改为 **-4.5**，标定脚本 `scripts/calibrate_threshold.py`。
5. **BM25 主查询必须做 CJK 二字组展开**：中文口语化提问几乎不含空格，
   按空白切分只有一个 token，此时 `|`（OR）形同虚设、整串走 AND → 召回 0 条。

## 常用命令

```bash
cd /d/code/trainning/ai/python-ai-cs
export NO_PROXY=localhost,127.0.0.1        # 本机 HTTP_PROXY 会拦回环请求

# ⚠️ venv 内的 pip 在沙箱下无法联网，必须用系统 pip 指向 venv 解释器
pip --python .venv/Scripts/python.exe install -r requirements.txt

.venv/Scripts/python.exe -m src.main --port 8082     # 启动（默认 8082）
.venv/Scripts/python.exe -m pytest tests/ -q        # 67 项单测
.venv/Scripts/python.exe scripts/rebuild_kb.py      # 知识库重建
.venv/Scripts/python.exe scripts/evaluate.py --verbose   # 检索评测
.venv/Scripts/python.exe scripts/calibrate_threshold.py  # 阈值标定
```

## 待办

- 知识库仅 1 份文档 / 18 分块，**混合检索 vs vector 基线区分度不足**（都是 100%）。
  需扩到多文档才能体现 BM25 路收益（Java 版 12 份文档上 hit@1 74.2% → 83.9%）。
- 评测集缺「知识库外」用例，防幻觉未纳入门禁。
- 回答准确率评测（LLM-as-judge）、流式输出、限流、Docker 部署、业务库切 MySQL。
