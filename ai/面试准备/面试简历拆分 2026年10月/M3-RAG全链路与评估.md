# M3 RAG 全链路与评估：让模型基于你的文档回答

> 上一模块：[M2 手写最小 Agent 循环](M2-手写最小Agent循环.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M4 记忆与会话状态](M4-记忆与会话状态.md)

**模块目标**：学完你能独立完成以下事情——
1. 画出 RAG 全链路图，说出每个环节的输入 / 输出与最容易翻车的地方
2. 用固定长度、递归、按 Markdown 标题三种策略切分同一份文档，并用检索命中数据选出合适策略
3. 搭建「混合检索（向量 + BM25）+ 重排」的检索器，跑通「有无检索」对照实验
4. 构造黄金问答集，用 RAGAS 输出四指标评估报告并正确解读
5. 按固定顺序排查「RAG 效果不好」的问题，而不是盲目调参

**前置依赖**：已完成 [M1 Prompt 工程与结构化输出](M1-Prompt工程与结构化输出.md)（Prompt 写法与结构化输出直接复用）；环境与密钥管理见 [M0 环境搭建与密钥管理](M0-环境搭建与密钥管理.md)。本模块产出的 retriever 会被 [M5 LangChain 实战](M5-LangChain实战.md)、[M9 Dify 实战](M9-Dify实战.md)、[M10 Coze 实战](M10-Coze实战.md) 直接复用。

**预计用时**：阅读约 40 分钟 + 动手约 4 小时。

## 一、知识点详解

### 1.1 RAG 是什么，解决什么问题

**是什么**：RAG（Retrieval-Augmented Generation，检索增强生成）= 回答之前，先从你的知识库检索出相关片段，把片段拼进提示词，让模型「开卷考试」。工程上分两阶段：**离线**把文档变成索引，**在线**检索 + 生成。

**解决什么问题**：

- 模型有知识截止日期，不知道你的产品文档；
- 私有数据（合同、工单、内部 Wiki）不在训练集里；
- 微调成本高、更新慢，改一行文档就要重训，而 RAG 改文档只需重建索引；
- 直连模型的幻觉不可控——它会「认真地编造」。

**不这样做的后果**：用户问「我们产品的退款时限是多少」，模型会给一个看似合理的数字，但完全是编的。对 B 端场景，一次错误答案足以让用户放弃整个产品。本模块步骤 6 会用实验让你亲眼看到这个过程。

**内部怎么运转**：一次在线问答 = 查询向量化 → 向量库近邻搜索（可叠加 BM25、重排）→ top-k 片段格式化进 Prompt → LLM 生成带引用的答案。离线阶段 = 加载 → 切分 → 向量化 → 建索引。任何一环出问题，都会在最终答案上暴露，所以排查要按链路顺序走（见 1.8）。

**和另外两条路线的对比**（面试常问「为什么不微调 / 为什么不直接长上下文」）：

| 路线 | 知识更新成本 | 可溯源性 | 适用场景 |
|------|------------|---------|---------|
| RAG | 重建索引，分钟级 | 每条答案可标注来源 | 私有知识库问答、知识频繁更新 |
| 微调 | 重训，天级 + 算力 | 无（知识溶进参数，说不出来历） | 教模型「输出格式 / 风格 / 领域语感」 |
| 长上下文直塞 | 零 | 弱（几十万 token 里定位困难） | 文档少、一次性分析 |

结论：**知识性问题用 RAG，行为风格性问题用微调，小文档一次性分析用长上下文**。三者互补，生产系统经常同时出现。

**RAG 不是银弹**，三类问题它解决不了：需要跨文档复杂推理的问题（检索是「捞片段」不是「建索引推理」）；文档里根本没写的问题（拒答是正确行为，别硬调）；对实时性极端敏感的场景（索引构建有分钟级延迟）。认清边界，面试时才不会把 RAG 说成万能药。

**RAG 和传统搜索的区别**（面试可能问）：传统搜索返回「链接列表」，由人来做判断；RAG 把片段直接喂给模型，让模型做判断并生成答案。所以 RAG 的失败模式不只是「搜不到」，还有「搜到了但模型用错」——多了一层生成，就多一层要评估的东西（faithfulness）。这也是 RAG 评估比搜索评估复杂的原因：要同时评估检索与生成两端。

**RAG 在 Agent 系统中的位置**：在 [M2 手写最小 Agent 循环](M2-手写最小Agent循环.md)里，检索就是一个普通工具（`search_docs(query) -> str`），由模型自主决定何时调用——即「Agentic RAG」。本模块先掌握「固定管线」形态（问题进来必检索），M2/M5 再升级为「模型自主决策检索」。两种形态的排查逻辑完全一致，都是本模块这条链路。

**RAG 质量的三层度量**（和链路一一对应）：**检索层**——Hit Rate@k、MRR、NDCG（不需要 LLM，改代码即测）；**上下文层**——context_precision / context_recall（RAGAS）；**答案层**——faithfulness / answer_relevancy / 人工满意度。三层从上到下因果传递：下层差，上层不可能好。这套分层是面试时展示系统思维的框架。

**建立直觉的一个小实验**：把「退款」「退钱」「退货」和「API 限流」分别向量化，算两两余弦距离——前三者彼此接近，与「API 限流」明显更远。这个「语义距离」就是检索的全部魔法：问题向量和 chunk 向量算距离，近者上位。Embedding 模型的差异，本质是「怎么定义远近」的差异。

### 1.2 RAG 全链路一张图

```text
【离线建索引】
 文档 ─▶ ①加载 ─▶ ②切分 ─▶ ③向量化 ─▶ ④向量库索引
            │         │          │            │
       原始文本  chunk 列表  chunk×向量  可持久化索引

【在线问答】
 用户问题 ─▶ 查询向量化 ─▶ ⑤检索(top-k/混合) ─▶ ⑥重排 ─▶ ⑦生成(带引用)
                              │                    │          │
                         候选 chunk 列表      精排 top-n  最终答案
```

| 环节 | 输入什么 | 输出什么 | 最容易出什么问题 |
|------|---------|---------|-----------------|
| ① 加载 | PDF/MD/HTML/Word 等原始文件 | 带 metadata 的 Document 列表 | 编码乱码（Windows 默认 GBK）；PDF 抽出页眉页脚噪声；扫描件没做 OCR |
| ② 切分 | Document 列表 | chunk 列表 | 一句话被拦腰切断；表格被横切；标题与正文分离导致语义丢失 |
| ③ 向量化 | chunk 文本 | 定长向量（如 1536 维） | 中英混排模型选错；后续换模型导致维度不匹配 |
| ④ 索引 | chunk + 向量 + metadata | 可检索、可持久化的向量库 | 只存向量没存 metadata，引用溯源失败；索引未持久化，重启全丢 |
| ⑤ 检索 | 用户问题（可先做查询改写） | top-k 候选 chunk | 纯向量漏专有名词 / 编号；多轮问题缺少主语导致检索跑偏 |
| ⑥ 重排 | 候选 chunk + 问题 | 精排后的 top-n | 跳过重排全量塞上下文，噪声稀释注意力；rerank 模型语料不匹配 |
| ⑦ 生成 | 问题 + 精排上下文 + Prompt | 带引用的答案 | 上下文太长导致「Lost in the middle」；Prompt 没约束导致模型无视资料 |

三个最易翻车的环节（面试高频）：**② 切分**（决定知识单元质量）、**⑤ 检索**（决定候选质量）、**⑦ 生成**（决定模型是否忠于资料）。

**三个真实翻车案例**（先建立体感，后面每节都会给对应解法）：

1. **切分之祸**：金融文档按固定 500 字硬切，「年化收益率 3.5%，起购金额 5 万元」被切成两半，模型看到「年化收益率 3.5%」后自己补了个「起购金额 1 万元」——用户按错误金额下单。
2. **专有名词之祸**：用户搜错误码 `E-4021`，纯向量检索返回一堆「支付失败」的通用段落，真正讲 `E-4021` 的 chunk 排在 20 名开外——混合检索里 BM25 一路直接命中。
3. **上下文淹没之祸**：k=20 塞进 3 万字上下文，正确答案在第 14 段，模型「Lost in the middle」无视它，反而引用了一个看似相关的错误 chunk——重排 top-3 + 引用编号当场定位。
4. **编码之祸**：Windows 上 `TextLoader("product.md")` 忘写 `encoding="utf-8"`，中文文档按 GBK 读出乱码，embedding 向量全是噪声，检索命中率莫名趋近 0——而代码不报任何错。加载器永远显式声明编码。

**多索引还是单索引**：知识库按来源分层（产品文档 / 内部 Wiki / 工单历史）时，有两种组织方式——**单索引 + metadata 过滤**（`search_kwargs={"filter": {"source": "wiki"}}`，简单）或**多索引并行检索后融合**（可按库配置不同切分与 k，灵活）。多租户 SaaS 场景必须按租户隔离索引或做强过滤，这是安全底线，详见 [M12 生产级部署与 LLMOps](M12-生产级部署与LLMOps.md)。

**离线与在线为什么要分离**：索引构建（向量化几千个 chunk）是重活，离线一次做完；在线只做「查询向量化 + 检索 + 生成」，延迟可控。代价是**文档更新到生效之间有窗口期**——生产上要么全量重建（简单，适合万级以下 chunk），要么增量更新（新文档单独建库、合并时做一致性校验）。学习阶段一律全量重建，别过早优化。

**延迟预算意识**：一次 RAG 在线请求 = 查询向量化（几十 ms）+ 检索（Flat 毫秒级，HNSW 亚毫秒）+ 重排（候选 20 个，CPU 上几十到几百 ms）+ LLM 生成（秒级，占大头）。优化优先级通常是「生成 > 重排 > 检索」；重排上 GPU 或改用 API 后，100ms 内可搞定。别在向量检索上抠几毫秒，却让模型一口气吐 2000 字。

**别低估数据准备的工作量**：真实项目里，「加载 → 清洗」往往占四成时间——去页眉页脚、去导航栏、去乱码、统一术语、处理扫描件 OCR。一个常被忽视的动作是**清洗后再切分**：带噪声的 chunk 进索引，检索和生成都被污染，而且污染是静默的（指标缓慢劣化，查不出单一原因）。动手写加载器之前，先对源文档做一次「人读 10 分钟」的抽检。

### 1.3 切分策略：三种打法与适用场景

切分的本质是**定义知识单元**：单元太大，向量被「平均化」，检索不精准；单元太小，语义不完整，模型拿到半句话。

**切分的核心矛盾：语义完整性 vs 检索精度**。chunk 越大，语义越完整（模型能看到完整因果链），但向量被更多主题「平均化」，相似度区分度下降，还浪费上下文；chunk 越小，检索越精准（一个 chunk 一个主题），但语义残缺（半句话、无主句）。所谓切分策略，就是在这条光谱上按文档特征选点——技术文档标题层级清晰，选「结构边界」；长叙述文本没有结构，选「递归 500 字」。判断标准只有一个：**一个 chunk 是否承载一个可独立理解的知识点**。

**策略一：固定长度切分（`CharacterTextSplitter`）**
按字符数硬切，最简单也最粗暴。适合没有明显结构的纯文本（日志、小说）。对结构化文档会把句子和表格拦腰切断。

**策略二：递归切分（`RecursiveCharacterTextSplitter`）**
按分隔符优先级递归尝试：先按 `\n\n`（段落），超长再按 `\n`，再按句末标点，最后才按字符硬切。在尽量不破坏语义的前提下控制长度，是 LangChain 的默认推荐。

**策略三：按 Markdown 标题切分（`MarkdownHeaderTextSplitter`）**
以标题层级为边界，一个「标题 + 其下内容」就是一个 chunk，metadata 里自动带上标题路径（H1/H2/H3）。语义完整性最好，引用溯源顺带解决；代价是 chunk 大小不均，个别章节可能超长，需要二次递归兜底。

| 文档类型 | 推荐策略 | 理由 |
|---------|---------|------|
| Markdown / 带标题的文档 | 按标题切 + 超长二次递归 | 保留语义单元，metadata 直接做引用出处 |
| 富文本 / 长段落 | 递归切分（500 字左右，overlap 50~100） | 段落优先，尽量少硬切 |
| 日志 / 无结构长文本 | 固定长度或递归 | 无所谓语义边界，控成本优先 |
| 表格密集型文档 | 表格整块保留，勿横切 | 横切后的表格模型读不懂 |

**overlap（重叠）该给多少**：相邻 chunk 重叠一部分文本，防止答案关键句恰好落在边界上「两边都不完整」。10%~20% 是常用区间（500 字 chunk 配 50~100 字 overlap）。代价是索引体积与检索冗余——同一句话会出现在多个 chunk 里，重排阶段能消化一部分。

**两层切分（生产常见做法）**：检索用小块（精准），生成用大块（完整）。做法是切出小块建索引，metadata 记录「所属父块 ID」，检索命中后把父块整段交给 LLM。LangChain 中对应 `ParentDocumentRetriever`。它解决了「小块检索准但语义不全、大块语义全但检索糊」的两难——面试聊到切分时，这句话是明显的加分项。

**切分参数速查**：

| 参数 | 含义 | 经验值 |
|------|------|--------|
| chunk_size | 单块最大字符数 | 300~800（中文按字计） |
| chunk_overlap | 相邻块重叠字符数 | chunk_size 的 10%~20% |
| separators | 递归分隔符优先级 | `["\n\n", "\n", "。", "，", ""]` |
| length_function | 长度计量函数 | 中文场景可直接 `len`；按 token 计更准 |

**按标题切分的两个坑**：①「空标题」——只有标题没有正文的章节会产生几十字的碎片 chunk，噪声进索引，建库后按长度过滤（如 `len(text) > 30`）；②父子层级丢失——个别章节 metadata 里 `H2` 可能为空，引用展示要做兜底，否则前端出现「《未命名章节》」。

**一个反直觉的经验**：chunk 并非越小检索越准。低于 100 字后，向量失去足够上下文，语义漂移严重（「支持 3 个笔记本」脱离标题后不知道在说什么）。中文场景 200 字是实用下限，除非用两层切分（小块检索 + 父块生成）兜底。

**代码文档的切分**：技术知识库常含代码，通用切分会把函数拦腰切断。按语言结构切（Python 用 AST 找函数 / 类边界）效果远好于按字数，LangChain 提供 `PythonCodeTextSplitter`，或用 `RecursiveCharacterTextSplitter.from_language(language="python")` 作为起点。

**为什么 separators 按 ["\n\n", "\n", "。", "，", ""] 排序**：这是「破坏代价从低到高」的排序——先试段落边界（不破坏任何语义），不行再试行边界、句边界，最后才按字符硬切。改这个顺序等于改「愿意在哪里破坏语义」：把 `""`（硬切）提前，就退化成固定长度切分了。

**切分效果的人工检查法**：不看指标，先「肉眼看三个 chunk」——随机抽开头、中间、结尾各一个，问自己三个问题：这段话独立看得懂吗？有没有半句话？引用出处能定位吗？三个都过，再跑检索命中实验。这个人工习惯能挡住 80% 的切分事故，比任何指标都更早发现问题。

### 1.4 Embedding 选型：中文场景怎么选

Embedding 把文本映射为向量，语义相近的文本向量距离近。它是 RAG 的「眼睛」，选型错了，后面全歪。

| 模型 | 提供方 | 维度 | 中文能力 | 部署 / 成本 | 适用场景 |
|------|--------|------|---------|------------|---------|
| text-embedding-3-small | OpenAI API | 1536 | 中等（英文更强） | 按量付费，以官网计费为准 | 英文为主、快速起步、无合规要求 |
| text-embedding-3-large | OpenAI API | 3072 | 中等 | 单价更高 | 精度优先且预算充足 |
| BGE-M3 | 开源（智源），可本地 | 1024 | 强，多语言混合 | 免费，吃内存 / 显存 | 数据敏感、离线部署、中文知识库主力 |
| GTE-large-zh | 开源（阿里），可本地 | 1024 | 强 | 同上 | 中文垂直场景，可微调 |
| text-embedding-v3 | 阿里百炼 API | 1024 | 强 | 按量付费 | 不想自建、又要中文效果 |

三条纪律（都是踩出来的）：

1. **一个索引只用一种 Embedding 模型**。不同模型的向量不在同一空间，相似度没有意义。
2. **换模型 = 全量重建索引**。维度不同（1536 vs 1024）会直接报错或检索全废，这是新手最常踩的坑之一。
3. **中英混排语料**优先选多语言模型（BGE-M3、GTE）；纯中文库选中文强化模型。

**别凭感觉选 Embedding**：中文场景用 C-MTEB（中文 Embedding 榜单）的检索子任务排名做初筛，再用你自己的 30 条黄金问题做「top-1 命中率」实测（就是步骤 3 `retrieval_compare.py` 的做法）。榜单跑的是别人的语料，你的文档有自己的术语分布——自测命中率比榜单更可信。

**什么时候该微调 Embedding**：通用模型在你的垂直术语上区分度不够（医疗缩写、法律条款编号），且黄金集 top-1 命中率低于 0.6 时，才值得用「query → 正例 chunk」的检索数据微调 BGE 系列——几百到几千对就能见效。这是后话：先把基线与评估建起来，没有评估就谈不上微调。

**相似度怎么算**：最常用余弦相似度（衡量方向夹角，不受向量长度影响）；FAISS 也支持 L2 距离（欧氏距离，受长度影响）。注意 LangChain 的 `similarity_search_with_score` 在 FAISS 下返回的是 L2 距离——**分数越小越相似**，别和「越大越好」的余弦分混读，这是误读分数、把最不相关的 chunk 顶到第一位的经典原因。

**本地开源 Embedding 部署**（数据不出内网的场景）：

```python
# 需先 pip install -i https://mirrors.aliyun.com/pypi/simple/ langchain-huggingface sentence-transformers
from langchain_huggingface import HuggingFaceEmbeddings

emb = HuggingFaceEmbeddings(
    model_name="BAAI/bge-m3",
    model_kwargs={"device": "cpu"},                  # 有 GPU 改 "cuda"
    encode_kwargs={"normalize_embeddings": True},    # 归一化后余弦与内积等价
)
```

本地模型首次运行会下载权重（BGE-M3 约 2GB），国内先 `export HF_ENDPOINT=https://hf-mirror.com` 或用 ModelScope 镜像；生产环境把权重提前下载好打进镜像，别在容器里现下。

**维度与成本**：OpenAI text-embedding-3 系列支持 Matryoshka 截断——3072 维可截成 256 维使用，存储降约 12 倍、检索更快，精度只掉一两个点：`OpenAIEmbeddings(model="text-embedding-3-large", dimensions=256)`。存储按「向量数 × 维度 × 4 字节」估算：100 万 chunk × 1024 维 ≈ 4GB，这是选维度时的现实约束。

**OpenAI 兼容端点的两个必须同时换**：走国产 API 时，`base_url` 和 `model` 必须同时改；且注意 DeepSeek 没有 embedding 接口——LLM 走 DeepSeek 时，embedding 仍走 OpenAI 或阿里百炼。`common.py` 里 LLM 与 Embedding 是两个独立配置，别只改一处。这是「换模型后检索全废」之外第二大配置事故。

### 1.5 向量库选型：什么场景选哪个

| 向量库 | 形态 | 持久化 | 适用场景 | 主要限制 |
|--------|------|--------|---------|---------|
| FAISS | 本地库（pip 安装） | 手动 save_local / load_local | 学习、原型、百万级以下 | 无服务端、无权限体系；加载需 allow_dangerous_deserialization |
| Chroma | 内嵌或服务器 | 自动落盘（chroma.sqlite3） | 原型到中小规模，想少写持久化代码 | 高并发与集群能力一般 |
| pgvector | PostgreSQL 扩展 | 走 PG 事务 | 已有 PG 的业务系统、元数据要事务一致 | 超大规模需分区与调 HNSW 参数 |
| Milvus | 独立服务（Docker/K8s） | 分布式存储 | 千万级以上、高并发生产环境 | 运维重，小项目杀鸡用牛刀 |

**已有 PostgreSQL 的团队**，一个扩展 + 一个列类型就能开跑：

```sql
-- SQL 侧执行一次
CREATE EXTENSION IF NOT EXISTS vector;
CREATE TABLE docs_chunks (
    id BIGSERIAL PRIMARY KEY,
    content TEXT,
    embedding vector(1024),          -- 维度必须与 Embedding 模型一致
    source TEXT,
    updated_at TIMESTAMPTZ DEFAULT now()
);
CREATE INDEX ON docs_chunks USING hnsw (embedding vector_cosine_ops);
```

```python
# Python 侧：pip install -i https://mirrors.aliyun.com/pypi/simple/ langchain-postgres psycopg[binary]
from langchain_postgres import PGVector

vectorstore = PGVector(
    embeddings=emb,
    collection_name="docs_chunks",
    connection="postgresql+psycopg://user:pass@localhost:5432/mydb",
)
vectorstore.add_documents(chunks)
```

一句话决策：**学习选 FAISS；想省事选 Chroma；已有 PG 选 pgvector；上规模选 Milvus**。本模块用 FAISS 把链路跑通，之后迁移只换向量库一层，上层检索与生成代码不变。

**什么时候真的需要 Milvus**：chunk 数到千万级、QPS 上百、多副本高可用——三个条件同时满足再考虑。判断口诀：先算存储（千万 × 1024 维 ≈ 40GB 向量加元数据），再看峰值 QPS，最后看团队有没有 K8s 运维能力。三个答案都是「是」，才值得付这份运维成本。

**索引算法速查**（面试会问「百万级向量怎么做到毫秒检索」）：

| 算法 | 原理 | 召回 | 速度 | 典型使用者 |
|------|------|------|------|-----------|
| Flat（暴力） | 全量比对 | 100% | 慢 | FAISS 默认、小数据量 |
| HNSW | 分层可导航小世界图 | 95%+ | 快 | FAISS / Chroma / Milvus / pgvector 主流选择 |
| IVF | 先聚类分桶再桶内搜 | 90% 左右（随 nlist 调） | 很快 | 千万级、内存紧张时 |

学习阶段 Flat 完全够用；数据量上来后切 HNSW，关注两个参数：`efSearch`（查询时「探多少邻居」，越快越糙）与 `efConstruction`（建索引时「探多少邻居」，越快越糙）。pgvector 则是建索引时指定 `USING hnsw`。

**元数据是被低估的一环**：chunk 的 metadata（标题路径、文档名、页码、URL、更新时间）有三个用途——引用溯源（答案标注出处）、过滤检索（「只在某类文档里搜」）、过期治理（文档更新后按版本淘汰旧 chunk）。只存向量不存 metadata 的系统，上线后第一个需求就是「这个答案出自哪里」，届时只能重建索引。

**FAISS 的三个文件分工**（`save_local` 的产物）：`index.faiss` 存向量与图结构；`index.pkl` 是 docstore 的 pickle（ID → Document）。`index_to_docstore_id` 维护「向量行号 → 文档 ID」的映射。**只拷 `index.faiss` 不拷其余文件 = 索引报废**，这是迁移环境时的高频事故；排查时先数文件个数，再看版本。

**向量库迁移 checklist**（FAISS → 其他库时逐项核对）：① embedding 配置一致（模型 + 维度 + 归一化）；② metadata 字段完整迁移（引用溯源靠它）；③ 过滤检索语法转换（各库 filter 写法不同）；④ 持久化与备份策略重新设计；⑤ 用同一黄金集在新库上重跑指标，确认无回退。跳过第 ⑤ 步的迁移等于裸奔。

**在线检索的两类接口**：`similarity_search(query, k)` 直接返回 Document 列表，适合调试；`as_retriever(search_kwargs={"k": 4})` 返回 Retriever 对象，可直接进 LCEL 链（`retriever | format_docs`）。生产代码一律用后者——它是链式组合的基本单元。

**换向量库的成本有多低**（以 Chroma 为例，LangChain 封装后主要换两行）：

```python
# 需先 pip install -i https://mirrors.aliyun.com/pypi/simple/ langchain-chroma
from langchain_chroma import Chroma

# 建索引（自动持久化到 chroma_db 目录）
vectorstore = Chroma.from_documents(chunks, emb, persist_directory="chroma_db")
# 下次直接用，无需 allow_dangerous_deserialization
vectorstore = Chroma(persist_directory="chroma_db", embedding_function=emb)
```

检索接口（`similarity_search` / `as_retriever`）与 FAISS 完全一致——这就是「先用 FAISS 跑通、后期换 Milvus」策略的底气：**换的是存储层，不是链路**。

**Chroma 的 embedding_function 陷阱**：`Chroma(persist_directory=...)` 加载已存在的库时，必须传入**建库时同一个** embedding 配置——不传或传错，写入时会静默使用默认模型（维度不一致直接报错；维度一致但模型不同则向量空间错乱，检索结果莫名其妙）。这是「本地跑一切正常、同事机器上结果不同」的经典原因。

**数据量上来后换 HNSW**（FAISS 手动建图索引）：

```python
import faiss
from langchain_community.docstore import InMemoryDocstore
from langchain_community.vectorstores import FAISS

emb = get_embeddings()
dummy = FAISS.from_texts(["初始化"], emb)
# IndexHNSWFlat(dim, M)：M 是每个节点的连接数，常用 16~64，越大越准越占内存
hnsw_index = faiss.IndexHNSWFlat(dummy.index.d, 32)
vectorstore = FAISS(
    embedding_function=emb,
    index=hnsw_index,
    docstore=InMemoryDocstore(),
    index_to_docstore_id={},
)
vectorstore.add_documents(chunks)   # 之后按普通 FAISS 用，检索接口不变
```

**本地文件型向量库的并发限制**：FAISS 的 `save_local` 产物没有锁机制，两个进程同时写会互相覆盖——开发时常见「后台重建索引把线上索引写坏」。生产上以本地文件模式用 FAISS 时，把「写」收敛到单进程（定时任务），读可以多份拷贝；要真正的并发读写，上 Chroma 服务端模式或 pgvector。

### 1.6 检索优化：top-k、MMR、混合检索与重排

- **top-k**：召回 k 个最相似的 chunk。k 太小漏答案，太大灌噪声。经验起点 k=4~10，若后面接重排，召回端可以用更大的 k。

**k 的经验起点**（最终以评估为准）：

| 场景 | 召回 k | 重排后 |
|------|--------|--------|
| 简单事实问答 | 4~6 | 1~3 |
| 列举 / 汇总类 | 8~15 | 5~8 |
| 多文档对比 | 10~20 | 5~10 |

k 不是越大越好：候选超过 15 后重排延迟明显上升，且噪声稀释注意力。**先固定 k 把 RAGAS 跑通，再动 k**——一次只改一个变量。

**BM25 为什么在专有名词上强**：它是基于词频的经典算法（TF-IDF 的改进版），query 中的词在文档里出现越频繁、越稀有（IDF 高），得分越高。它不做任何语义泛化——`E-4021` 就是 `E-4021`，不会和「支付失败」混淆。这正是它与向量检索互补的原因：**BM25 记住字面，向量理解语义**。

**融合后要去重**：双路召回会返回内容高度重叠的 chunk（同一段落既被向量命中也被 BM25 命中），直接喂给 LLM 是浪费。做法：融合排序后按「metadata 父块 ID」或文本相似度去重，保留分数最高的代表。LangChain 的 `EnsembleRetriever` 内部按文档 ID 合并，自己写融合管线时别忘了这一步。

**上下文格式化的细节也影响忠实度**：同样的 chunk，拼装方式不同，模型「用不用它」差别很大——每个 chunk 带编号和标题（`[1] 《退款政策》…`）比裸文本拼接的忠实度更高，因为模型能明确引用；关键片段放头尾、次要放中间（对抗 Lost in the middle）；chunk 之间加分隔避免粘连。这些都是零成本改动，步骤 4 的 `format_docs` 已示范。
- **MMR（最大边际相关性）**：在相关性与多样性之间折中，避免 top-k 全是同一段话的相邻 chunk。适合「列举类」问题。
- **混合检索（Hybrid Search）**：向量（语义相似）+ BM25（关键词精确匹配）双路召回，加权或 RRF 融合。为什么有效？向量检索对「同义改写」鲁棒，但会漏专有名词和编号（如 `X-RateLimit-Reset`）；BM25 恰好相反。两路互补。
- **重排（Rerank）**：用交叉编码器（如 BAAI/bge-reranker-base）对候选 chunk 与问题做精细相关性打分，取 top-n。召回求全，精排求准，两步分工。

**为什么「先召回后重排」是标准范式**：召回模型（向量/双塔）快但不准，精排模型（交叉编码器）准但慢，两者计算量差一两个数量级。「宽进严出」用最低成本拿到最高质量——这个思路在推荐系统里同样成立，面试时可以作类比，是展示知识迁移能力的点。

```text
                    ┌─ 向量检索 (top 10) ─┐
 用户问题 ──────────┤                     ├─▶ 融合(加权/RRF) ─▶ 候选 10~15 条
                    └─ BM25   (top 10) ───┘                          │
                                                                     ▼
                                                           重排模型精排 ─▶ top 3
```

**两个融合公式**（懂原理才能调权重）：

- **RRF（倒数排名融合）**：`score(d) = Σ 1/(k + rank_i(d))`，k 常取 60。只看排名不看原始分，天然抗两路分数量纲不一致，是生产默认推荐。
- **加权融合**：`score(d) = w·vec_score(d) + (1-w)·bm25_score(d)`。需要先把两路分数归一化到同一量纲，调 w 就是调「语义 vs 关键词」的偏重，中文技术文档常见 w=0.5~0.6。

**MMR 的核心公式**：每一步选 `λ·相关性 - (1-λ)·与已选文档的最大相似度` 最大的候选。λ 越大越贴近「纯 top-k」，λ 越发散。「列举三个功能」类问题适合调小 λ。

**查询侧优化（容易被忽视的一半）**：检索质量的另一半在「怎么问」——

- **多查询（Multi-Query）**：让 LLM 把一个问题改写成 3 个不同角度的查询，并行检索后合并，专治「问题表述和文档表述差异大」；
- **HyDE**：让 LLM 先生成一个「假设性答案」，用假设答案去检索（假设答案和真实文档的用语更接近）；
- **指代消解**：多轮对话里「它多少钱」要先改写成「专业版多少钱」再检索，否则检索的是代词（多轮场景详见 [M4 记忆与会话状态](M4-记忆与会话状态.md)）。

这三个技巧的成本都是「多调一次 LLM」，换来的召回提升通常比换 Embedding 模型更明显。多查询的最小实现：

```python
# multi_query.py：一个问题改写成 3 个角度，并行检索后合并去重
from common import get_llm

MULTI_QUERY_PROMPT = """把用户问题改写成 3 个不同角度的检索查询（每行一个，只输出查询本身）：
问题：{question}"""


def multi_query_retrieve(retriever, question: str, k: int = 4):
    llm = get_llm()
    variants = llm.invoke(MULTI_QUERY_PROMPT.format(question=question)).content
    queries = [question] + [v.strip() for v in variants.strip().splitlines() if v.strip()][:3]
    seen, merged = set(), []
    for q in queries:
        for d in retriever.invoke(q):
            key = d.page_content[:80]          # 用内容前缀做去重键
            if key not in seen:
                seen.add(key)
                merged.append(d)
    return merged[: k * 2]                     # 合并后仍建议过一道重排
```

**MMR 使用方式与调参**：

```python
mmr_retriever = vectorstore.as_retriever(
    search_type="mmr",
    search_kwargs={"k": 4, "fetch_k": 20, "lambda_mult": 0.5},
)
# fetch_k：先召回 20 个候选；k：最终保留 4 个；lambda_mult 越小越发散
```

**重排模型选型与成本**：中文场景 `BAAI/bge-reranker-base`（约 1GB）或 large 版（更准更慢）；也可用 API 式 rerank（如阿里百炼的 rerank 接口，按量付费，以官网计费为准）。交叉编码器把「问题 + 每个候选」拼接过模型，计算量 ≈ 候选数 × 单次前向，所以候选控制在 20 以内，别拿它对全库重排。经验：召回 20 → 重排取 3~5，是质量与延迟的平衡点。

### 1.7 RAGAS 四指标：评估什么，怎么解读

没有评估的 RAG 调优是盲人摸象。RAGAS 是开源的 RAG 评估框架，用 LLM 当裁判打分，四个核心指标：

| 指标 | 衡量什么 | 低分说明 | 优先动哪个环节 |
|------|---------|---------|---------------|
| faithfulness（忠实度） | 答案中的论断能否被上下文支持 | 模型在编造 / 过度推断 | ⑦ 生成：Prompt 约束、裁剪上下文、换更强 LLM |
| answer_relevancy（答案相关性） | 答案是否切题 | 答非所问、跑题 | ⑤ 检索 + 查询改写 |
| context_precision（上下文精确率） | 召回的上下文里有用信息占比 | 噪声 chunk 太多 | ⑥ 重排、减小最终 k |
| context_recall（上下文召回率） | 该召回的事实是否都召回了 | 关键 chunk 没进候选 | ② 切分、⑤ 混合检索、增大召回 k |

评估三要素：

1. **黄金问答集**：question + ground_truth（依据文档写出的标准答案），10~30 条覆盖典型问题类型即可，但必须有 2~3 条「文档里没有」的问题——专测模型会不会硬答；
2. **可复现的流水线**：同一套切分、检索、生成配置跑出 answer 与 contexts；
3. **固定的裁判配置**：同一个裁判 LLM，否则分数不可比。

**黄金集构造四原则**：

1. **来源可证**：每条 ground_truth 都能在文档里找到原句依据，不写「常识答案」；
2. **类型覆盖**：事实型（多少钱）、流程型（怎么退款）、否定型（文档没有）、多跳型（两个章节拼答案，如「专业版用户超额后怎么办」要拼 2.1 与 1.1 两节）；
3. **难度分层**：7 成直接可答 + 2 成需要推理拼装 + 1 成文档外拒答；
4. **冻结与版本化**：黄金集随文档版本一起演进，改了文档必须同步审黄金集，否则评估的是「旧知识」。

**指标之间的因果链**：context_recall 差 → 答案缺信息 → relevancy 与 faithfulness 一起掉；context_precision 差 → 噪声挤占注意力 → faithfulness 掉。所以看到 faithfulness 低，不要只盯生成侧，先看两个 context 指标定位根因——**下游指标往往是上游问题的投影**。

**指标背后怎么算的**（了解原理才不会误读分数）：faithfulness 是让裁判把答案拆成原子论断，逐条核对「上下文中是否有支持证据」，支持率即得分；answer_relevancy 是让裁判基于答案反推出若干问题，与原问题算相似度均值；precision / recall 需要 ground_truth，裁判判断「召回 chunk 里哪些支撑了标准答案」「标准答案的事实是否都被召回」。**裁判本身是 LLM，所以它有噪声**——同一份 dataset 重复跑两次，faithfulness 波动 ±0.03 属正常，别纠结小数点后两位。

```text
黄金问答集 ──▶ RAG 链(检索+生成) ──▶ samples(question/answer/contexts/ground_truth)
                                              │
                                    RAGAS evaluate（裁判 LLM 逐条打分）
                                              │
                          faithfulness / relevancy / precision / recall
```

**裁判 LLM 的选择**：RAGAS 用 LLM 打分，裁判要够聪明才能判「论断是否被支持」——被测系统用 `gpt-4o-mini`、裁判用 `gpt-4o` 级别是常见组合（裁判要比考生强，分数才有区分度）。国产场景裁判可用 DeepSeek / GLM 的较新版本，并固定 `temperature=0`。

**RAGAS 不是唯一评估路线**：LLM 当裁判（RAGAS、TruLens）开箱即用、能测无标准答案的开放问题，但有噪声、有调用成本；人工评估最可信但不可频繁；检索侧还有纯算法指标（MRR、NDCG、Hit Rate）不需要 LLM，适合每次改代码都跑一遍的快速回归。工程组合：**算法指标守门（每次提交都跑）+ RAGAS 周级深度评估 + 人工抽检对齐口径**。

**实验报告模板**（项目案例的交付物，也是简历素材）：

| 实验 | 变量 | 固定项 | faithfulness | relevancy | precision | recall | 结论 |
|------|------|--------|--------------|-----------|-----------|--------|------|
| E1 基线 | 按标题切分 + 纯向量 k=4 | 黄金集 8 条、裁判固定 | 0.91 | 0.89 | 0.79 | 0.88 | 精度是瓶颈 |
| E2 加重排 | E1 + CrossEncoder top-3 | 同上 | — | — | — | — | 待填 |
| E3 换切分 | 固定长度 80 字 + E1 检索 | 同上 | — | — | — | — | 待填 |

三条纪律：**一次只改一个变量；固定项写清楚；结论必须能复现**。面试官看到这样一张表，会默认你做过真实项目。

**黄金集的演进节奏**：初版 10~20 条跑通流程；上线前扩到 50 条以上，加入边界 case（多语言、超长问题、拼写错误）；线上每次「用户点踩」的问答，核实后补进黄金集——**评估集跟着 badcase 长**，这是评估体系不腐化的唯一办法。只建一次的黄金集，三个月后就会和产品实际脱节。

**evaluate 的工程细节**：RAGAS 逐条调裁判 LLM，8 条样本 × 4 指标 ≈ 几十次调用，跑一轮要几分钟——设置合理超时、失败重试；并发太高容易撞供应商限流。评估结果要落盘（JSON/CSV），不要只打印在终端，否则没法做历史对比与回归。

**指标上不去的快速决策**（初学阶段够用）：faithfulness 低且 precision 低 → 先上重排；recall 低 → 先查切分与混合检索；relevancy 低而其他正常 → 查查询改写与拒答话术。三句话对应三条最高频修复路径，复杂场景再回到 1.8 的决策树。

**什么时候只评估、不优化**：系统刚上线、黄金集还没覆盖真实分布时，先让评估跑两周收集 badcase，再动手优化——没有 badcase 分布的优化就是猜。评估先行、优化后置，这个次序别反。

### 1.8 RAG 效果不好，按什么顺序排查

**核心原则：先定位环节，再动手改参数**。顺序颠倒会陷入「改了 A 坏了 B」的循环。

```text
用户反馈答案不对
│
├─ 第一步：检索结果里有没有答案？（打印 top-k 原文肉眼看）
│   ├─ 没有 ──▶ 问题在「检索之前」
│   │   ├─ 关键句被切断 ──▶ ② 切分：按标题切 / 加大 overlap / 表格保护
│   │   ├─ 专有名词、编号搜不到 ──▶ ⑤ 上混合检索（BM25 兜底）
│   │   └─ 相关 chunk 排在 top-k 外 ──▶ 增大召回 k，加重排模型
│   └─ 有 ──▶ 进入第二步
│
├─ 第二步：模型有没有用上上下文？
│   ├─ 没用（无视资料自说自话）──▶ ⑦ 生成侧
│   │   ├─ 上下文太长、关键信息埋中间 ──▶ 预算裁剪 + 精排 top-3 + 关键片段前置
│   │   ├─ Prompt 没约束 ──▶ 强化「仅依据资料，没有就说不知道」+ 要求引用编号
│   │   └─ 模型能力弱 ──▶ 换更强 LLM，或补 few-shot 示例
│   └─ 用了但答案仍错 ──▶ 进入第三步
│
└─ 第三步：是不是「知识根本不在库里」或「评估本身错了」？
    ├─ 文档没覆盖该问题 ──▶ 补文档，或明确告知用户能力边界
    ├─ ground_truth 写错 ──▶ 先审黄金集，再谈优化
    └─ 指标虚高虚低 ──▶ 人工抽检 20 条，对齐裁判口径
```

**修复手段速查表**（按性价比排序，「先便宜后昂贵」也是面试加分表述——它证明你按工程逻辑而不是按好奇心排序）：

| 手段 | 预期收益 | 成本 |
|------|---------|------|
| 强化 Prompt 拒答与引用约束 | faithfulness +5~15 个点 | 改几行字 |
| 加重排模型 | context_precision +10~20 个点 | 下载一个模型 |
| 上混合检索 | context_recall +5~15 个点（专有名词场景） | 百行代码 |
| 按标题切分替换固定切分 | recall 显著提升（结构化文档） | 改切分器 |
| 查询改写 / 多查询 | recall +5~10 个点 | 多一次 LLM 调用 |
| 换 Embedding / 换 LLM | 视场景而定 | 重建索引 / 换 key |

**排查时的对照组思维**：RAG 调优本质是做实验——每次只改一个变量（切分策略 / 检索方式 / Prompt / k），固定黄金集与裁判配置，记录四指标。没有对照组的「我感觉改了之后好了」在面试里是不及格的表述。把「变量 → 结果 → 结论」记成一张表，就是步骤 7 之后要交付的实验报告。

**什么时候不该继续调 RAG**：context_recall 已 ≥0.9 而 faithfulness 仍低，瓶颈是模型能力或 Prompt，继续调检索是浪费；两个 context 指标都高而 relevancy 低，优先查查询改写；四项都 ≥0.85 后边际收益递减，把精力移到产品层（拒答话术、引用展示、反馈收集）。工程判断力比调参勤奋更值钱。

**一页纸排查清单**（可打印贴在显示器边上）：

1. 打印最近 3 次失败问题的 top-5 原文，圈出「答案在不在」；
2. 不在 → 看 chunk 边界是否切断关键句 → 换切分策略；
3. 不在 → 试搜专有名词 / 编号 → 上 BM25 混合检索；
4. 在但排名低 → 增大召回 k + 重排模型；
5. 在且排名高 → 看模型输出是否引用它 → 没引用就裁剪上下文 + 强化 Prompt；
6. 引用了但内容错 → 检查 chunk 是否过时 / 多文档互相冲突 → 治理知识库；
7. 以上都排除 → 人工抽检黄金集，很可能 ground_truth 本身就写错了。

**先和业务方对齐「能回答什么」**：一半的「RAG 效果不好」其实是预期问题——业务方以为知识库万能。上线前用 20 个文档边界外的问题做一轮「拒答演示」，把「文档没有 → 明确说不知道」变成双方共识的功能而非缺陷。这一步不做，后面所有指标都会被「它居然连这都不会」的投诉淹没。

**单轮与多轮的差异**：本模块主线按单轮问答设计（问题完整、无指代）。真实对话里「它多少钱？」这类问题必须先做指代消解才能检索——这是 [M4 记忆与会话状态](M4-记忆与会话状态.md) 查询改写环节的事，检索链路与本模块完全一致。

**把「上下文预算」纳入排查视野**：模型窗口里除了检索资料，还有系统提示、对话历史、工具结果（Agent 场景）。资料只占其中一部分时，「检索没错但答案错」的根因可能是预算被历史挤占——裁剪策略详见 [M4 记忆与会话状态](M4-记忆与会话状态.md) 的上下文预算一节。

## 二、动手实践

### 2.0 环境准备

**目标**：搭好独立 venv、装齐依赖、建好项目骨架与密钥文件。

**操作**：

```bash
# 1. 创建并激活虚拟环境（Windows Git Bash）
python -m venv .venv
source .venv/Scripts/activate

# macOS / Linux：
# source .venv/bin/activate

# 2. 安装依赖（阿里云镜像加速）
pip install -i https://mirrors.aliyun.com/pypi/simple/ \
  "langchain>=0.3.0" langchain-openai langchain-community langchain-text-splitters \
  langchain-core faiss-cpu rank_bm25 jieba python-dotenv "ragas>=0.2.0"

# 3. 重排模型依赖（单独装，因为会拉 torch）
pip install -i https://mirrors.aliyun.com/pypi/simple/ sentence-transformers

# 4. 项目骨架
mkdir -p rag_lab/data rag_lab/vectorstore
```

项目目录结构：

```text
rag_lab/
├── .env                  # 密钥（不提交 git）
├── .gitignore
├── common.py             # 共享：LLM / Embedding 初始化
├── split_compare.py      # 步骤 2：三种切分策略对比
├── build_index.py        # 步骤 3：向量化与建索引
├── retrieval_compare.py  # 步骤 3：切分策略 × 检索命中对比
├── rag_chain.py          # 步骤 4：RAG 问答链
├── hybrid_search.py      # 步骤 5：混合检索 + 重排
├── rag_vs_no_rag.py      # 步骤 6：有无检索对比实验
├── ragas_eval.py         # 步骤 7：RAGAS 评估
└── data/
    ├── product.md        # 实验文档（步骤 1 创建）
    └── golden.jsonl      # 黄金问答集（步骤 7 创建）
```

`.env` 样板（密钥只进这里，**禁止**写进代码）：

```text
# ---- OpenAI 官方（默认）----
OPENAI_API_KEY=sk-...
OPENAI_BASE_URL=
LLM_MODEL=gpt-4o-mini
EMBED_MODEL=text-embedding-3-small

# ---- 国产模型替换（取消注释并按供应商文档填写）----
# DeepSeek：  LLM_MODEL=deepseek-chat   OPENAI_BASE_URL=https://api.deepseek.com
# 智谱 GLM： LLM_MODEL=glm-4-air        OPENAI_BASE_URL=https://open.bigmodel.cn/api/paas/v4
# 阿里百炼： LLM_MODEL=qwen-plus         OPENAI_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
#            EMBED_MODEL=text-embedding-v3   （换 Embedding 必须重建索引，见 1.4）
# 本地 Ollama 零成本备选（本机已有 qwen3 系列）：
#            OPENAI_BASE_URL=http://localhost:11434/v1  LLM_MODEL=qwen3:8b  OPENAI_API_KEY=ollama
```

`.gitignore`：

```text
.env
.venv/
__pycache__/
```

`common.py`（所有脚本共享的初始化，密钥统一从 `.env` 读取）：

```python
# common.py：共享初始化：LLM 与 Embedding
import os

from dotenv import load_dotenv
from langchain_openai import ChatOpenAI, OpenAIEmbeddings

load_dotenv()  # 密钥只从 .env 读取，绝不写进代码


def get_llm(temperature: float = 0.0) -> ChatOpenAI:
    """默认 gpt-4o-mini；通过 .env 的 LLM_MODEL + OPENAI_BASE_URL 切换国产/本地模型。"""
    return ChatOpenAI(
        model=os.getenv("LLM_MODEL", "gpt-4o-mini"),
        temperature=temperature,
        api_key=os.getenv("OPENAI_API_KEY"),
        base_url=os.getenv("OPENAI_BASE_URL") or None,
        timeout=60,
    )


def get_embeddings() -> OpenAIEmbeddings:
    """Embedding 模型。注意：换模型必须全量重建索引（维度不兼容）。"""
    return OpenAIEmbeddings(
        model=os.getenv("EMBED_MODEL", "text-embedding-3-small"),
        api_key=os.getenv("OPENAI_API_KEY"),
        base_url=os.getenv("OPENAI_BASE_URL") or None,
    )
```

**版本说明**：本模块代码同时兼容 langchain 0.3.x 与 1.x（用到的导入路径均未变化）。若你锁 0.3.x，把安装命令改成 `pip install "langchain==0.3.*"`；1.x 与 0.3.x 在 `langchain_core` / `langchain_community` 的导入上保持一致。若接口有变更，以官网最新文档为准。

**预期输出**：`pip list` 中能看到 langchain、langchain-openai、faiss-cpu、ragas、sentence-transformers；`python -c "import common; common.get_llm()"` 不报错。

**输出解读**：venv 隔离保证 RAGAS 等依赖冲突不会污染你的其他项目——这一点在步骤 7 会救命。

**常见错误**：

- `ModuleNotFoundError: No module named 'langchain_text_splitters'`：装了 `langchain` 但没装 `langchain-text-splitters`，新版切分器独立成包，按上面命令补装。
- 激活后 `python` 仍指向系统 Python：Git Bash 里确认 `source .venv/Scripts/activate` 生效（提示符前出现 `(.venv)`）。

### 步骤 1：准备实验文档

**目标**：建一份带标题层级和表格的 Markdown 产品文档，作为整个模块的实验素材。

**操作**：创建 `data/product.md`（虚构产品「星云笔记」，这样直连模型不可能知道答案，适合做对比实验）：

```markdown
# 星云笔记产品文档

## 一、账号与计费

### 1.1 套餐价格

星云笔记提供三档套餐：免费版支持 3 个笔记本与 100MB 附件总容量；专业版每月 18 元，支持无限笔记本与 10GB 附件；团队版每人每月 39 元，含权限管理与审计日志。

| 套餐 | 价格 | 笔记本 | 附件容量 | 团队功能 |
|------|------|--------|----------|----------|
| 免费版 | 0 元 | 3 个 | 100MB | 无 |
| 专业版 | 18 元/月 | 无限 | 10GB | 无 |
| 团队版 | 39 元/人/月 | 无限 | 50GB | 权限管理、审计日志 |

### 1.2 退款政策

专业版与团队版支持 7 天无理由退款：自付费成功之日起 7 个自然日内，且期间附件上传总量未超过 1GB 的用户，可在「设置-账单」页面一键申请，退款原路返回，预计 1-3 个工作日到账。超过 7 天的订阅不支持退款，但支持升级或转移给其他账号。年度订阅中途取消，剩余月份按比例折算为账户余额，余额不可提现。

## 二、API 使用

### 2.1 速率限制

星云笔记开放 API 的默认限流为每分钟 60 次请求。专业版为每分钟 300 次，团队版为每分钟 1000 次。超出限流会返回 HTTP 429，并在响应头 X-RateLimit-Reset 中给出重置时间戳（Unix 秒）。建议客户端实现指数退避重试。

### 2.2 API 密钥

API 密钥在「设置-开发者」页面创建，每个账号最多创建 5 个密钥。密钥只在创建时完整展示一次，请妥善保存。怀疑泄露时立即轮换：在开发者页面点击「轮换」，旧密钥保留 24 小时宽限期后失效。

## 三、数据与安全

### 3.1 数据存储区域

星云笔记的用户数据默认存储在华东区域。企业客户可在订单中指定华东、华北或华南区域，数据不跨区域同步。所有数据传输使用 TLS 1.3，静态数据使用 AES-256 加密。

### 3.2 导出与注销

用户可随时在「设置-数据」中导出全部笔记为 Markdown 压缩包，导出任务完成后通过邮件发送下载链接，链接 72 小时有效。账号注销后有 30 天冷静期，冷静期内可撤销注销；超过 30 天，全部数据将被彻底删除且不可恢复。

## 四、常见问题

### 4.1 忘记密码怎么办

在登录页点击「忘记密码」，输入注册邮箱，我们会发送重置链接，链接 30 分钟内有效。如果邮箱也不再可用，请发送身份证扫描件与最近一次付费订单号至 support@xingyun.example.com，人工核身通常在 2 个工作日内完成。
```

**预期输出**：`data/product.md` 共约 40 行、1100 余字，包含 4 个二级标题、7 个三级标题和 1 个 Markdown 表格。

**输出解读**：标题层级让「按标题切分」有素材；具体数字（18 元、每分钟 1000 次、7 天）是检索与评估的「题眼」；虚构产品名保证直连模型无法凭记忆作答。

**常见错误**：

- 文件保存成 GBK 导致后面读取乱码：用 VS Code 等编辑器确认右下角编码为 UTF-8，或干脆用下面的命令检查。
- 从 Word 直接粘贴带智能引号的中文：不影响功能，但检索时与用户口语表述有差异，属正常噪声。

### 步骤 2：三种切分策略对比

**目标**：同一份文档跑三种切分，从「结构指标」直观看出谁在破坏语义。

**操作**：创建 `split_compare.py`：

```python
# split_compare.py：固定长度 / 递归 / 按 Markdown 标题 三种切分策略对比
from pathlib import Path

from langchain_text_splitters import (
    CharacterTextSplitter,
    MarkdownHeaderTextSplitter,
    RecursiveCharacterTextSplitter,
)

DOC = Path("data/product.md")


def count_truncated(chunks) -> int:
    """统计「疑似被截断」的 chunk：既不以句末标点/表格行结尾，也不以标题开头。"""
    n = 0
    for c in chunks:
        t = c.page_content.strip()
        if not (t.startswith("#") or t.endswith(("。", "！", "？", ".", "!", "?", "|"))):
            n += 1
    return n


def show(name: str, chunks, preview: int = 2) -> None:
    print(f"\n===== {name} =====")
    lens = [len(c.page_content) for c in chunks]
    print(f"chunk 数量: {len(chunks)}")
    print(f"长度 min/avg/max: {min(lens)} / {sum(lens) // len(lens)} / {max(lens)}")
    print(f"疑似被截断的 chunk: {count_truncated(chunks)} 个")
    for i, c in enumerate(chunks[:preview]):
        text = c.page_content.replace("\n", " ")
        print(f"  [{i}] ({len(c.page_content)}字) {text[:70]}...")


def main() -> None:
    raw = DOC.read_text(encoding="utf-8")

    # 策略一：固定长度硬切（200 字，无重叠）
    fixed = CharacterTextSplitter(separator="", chunk_size=200, chunk_overlap=0)
    show("固定长度 CharacterTextSplitter(200/0)", fixed.create_documents([raw]))

    # 策略二：递归切分（200 字，20 字重叠）
    recursive = RecursiveCharacterTextSplitter(chunk_size=200, chunk_overlap=20)
    show("递归 RecursiveCharacterTextSplitter(200/20)", recursive.create_documents([raw]))

    # 策略三：按 Markdown 标题切分
    md = MarkdownHeaderTextSplitter(
        headers_to_split_on=[("#", "H1"), ("##", "H2"), ("###", "H3")],
        strip_headers=False,
    )
    show("按 Markdown 标题 MarkdownHeaderTextSplitter", md.split_text(raw), preview=3)

    # 看一眼标题切分带的 metadata（引用溯源的依据）
    by_header = md.split_text(raw)
    print("\n标题切分 metadata 示例:", by_header[3].metadata)


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
===== 固定长度 CharacterTextSplitter(200/0) =====
chunk 数量: 6
长度 min/avg/max: 100 / 183 / 200
疑似被截断的 chunk: 4 个
  [0] (200字) # 星云笔记产品文档 ## 一、账号与计费 ### 1.1 套餐价格 星云笔记提供三...
  [1] (200字) ；专业版每月 18 元，支持无限笔记本与 10GB 附件；团队版每人每月 39 元，含权...

===== 递归 RecursiveCharacterTextSplitter(200/20) =====
chunk 数量: 9
长度 min/avg/max: 60 / 135 / 200
疑似被截断的 chunk: 2 个
  [0] (200字) # 星云笔记产品文档 ## 一、账号与计费 ### 1.1 套餐价格 星云笔记提供三...
  [1] (130字) | 免费版 | 0 元 | 3 个 | 100MB | 无 | | 专业版 | 18 元/月 | 无限 | 10GB |...

===== 按 Markdown 标题 MarkdownHeaderTextSplitter =====
chunk 数量: 12
长度 min/avg/max: 45 / 96 / 260
疑似被截断的 chunk: 0 个
  [0] (45字) # 星云笔记产品文档...
  [1] (12字) ## 一、账号与计费...
  [2] (96字) ### 1.1 套餐价格 星云笔记提供三档套餐：免费版支持 3 个笔记本与 100MB 附件...

标题切分 metadata 示例: {'H1': '星云笔记产品文档', 'H2': '一、账号与计费', 'H3': '1.1 套餐价格'}
```

**输出解读**：三个关键差异——固定长度把「18 元」前后的句子拦腰切断，`疑似被截断 4 个`；递归把切断点推后到段落边界，截断数下降但仍有表格被横切的风险；按标题切分每个 chunk 都是完整语义单元，且 metadata 里的 `H2/H3` 就是引用溯源的「出处」。**切分不是排版细节，它直接决定模型能看到多完整的知识。**

**常见错误**：

- 表格被横切：递归策略下 `| 专业版 | 18 元/月 |...` 这类 chunk 缺少表头，模型读不懂。生产上对表格密集文档要单独处理（整块保留或转 HTML）。
- chunk 大小不均：标题切分 max 260 超过预期，说明「超长章节」需要二次递归兜底——这正是步骤 3 `build_index.py` 要做的事。

### 步骤 3：向量化与建索引

**目标**：用「按标题切分 + 超长二次递归」建一份可持久化的 FAISS 索引，并用检索命中数据验证切分策略的优劣。

**操作**：创建 `build_index.py`：

```python
# build_index.py：按标题切分 + 超长二次递归，构建 FAISS 索引
from pathlib import Path

from langchain_community.vectorstores import FAISS
from langchain_text_splitters import (
    MarkdownHeaderTextSplitter,
    RecursiveCharacterTextSplitter,
)

from common import get_embeddings

DOC = Path("data/product.md")
INDEX_DIR = Path("vectorstore/product")
MAX_CHUNK = 600  # 超过该长度的章节用递归切分二次兜底


def build_chunks():
    raw = DOC.read_text(encoding="utf-8")
    md = MarkdownHeaderTextSplitter(
        headers_to_split_on=[("#", "H1"), ("##", "H2"), ("###", "H3")],
        strip_headers=False,
    )
    header_chunks = md.split_text(raw)
    print(f"标题切分后: {len(header_chunks)} 个 chunk")

    # 二次递归兜底：把超长章节再切小，metadata 保留
    recursive = RecursiveCharacterTextSplitter(chunk_size=MAX_CHUNK, chunk_overlap=60)
    final = recursive.split_documents(header_chunks)
    print(f"二次递归后: {len(final)} 个 chunk")
    return final


def main() -> None:
    chunks = build_chunks()
    emb = get_embeddings()
    vectorstore = FAISS.from_documents(chunks, emb)
    INDEX_DIR.parent.mkdir(parents=True, exist_ok=True)
    vectorstore.save_local(str(INDEX_DIR))
    print(f"索引已保存: {INDEX_DIR}（faiss.index + index.pkl + docstore）")


if __name__ == "__main__":
    main()
```

**模型替换说明**：默认 `text-embedding-3-small`。想换国产/开源 Embedding 时改 `.env`：阿里百炼填 `EMBED_MODEL=text-embedding-v3`；本地 BGE-M3 需改用 `langchain_community.embeddings.HuggingFaceEmbeddings(model_name="BAAI/bge-m3")`（下载约 2GB，国内先 `export HF_ENDPOINT=https://hf-mirror.com`）。**换模型后必须删除旧索引目录重新运行本脚本**，否则维度不匹配，详见常见坑表。

再创建 `retrieval_compare.py`，用检索命中数据验证切分策略：

```python
# retrieval_compare.py：切分策略 × 检索命中对比
from pathlib import Path

from langchain_community.vectorstores import FAISS
from langchain_text_splitters import (
    CharacterTextSplitter,
    MarkdownHeaderTextSplitter,
    RecursiveCharacterTextSplitter,
)

from common import get_embeddings

# (问题, 答案关键句)：top-1 chunk 包含关键句即算命中
CHECKS = [
    ("团队版 API 限流是多少？", "每分钟 1000 次"),
    ("退款多久到账？", "1-3 个工作日"),
    ("数据默认存在哪个区域？", "华东区域"),
    ("API 密钥能创建几个？", "最多创建 5 个"),
]


def build_strategies(raw: str):
    fixed = CharacterTextSplitter(separator="", chunk_size=200, chunk_overlap=0)
    recursive = RecursiveCharacterTextSplitter(chunk_size=200, chunk_overlap=20)
    md = MarkdownHeaderTextSplitter(
        headers_to_split_on=[("#", "H1"), ("##", "H2"), ("###", "H3")],
        strip_headers=False,
    )
    return {
        "固定长度(200)": fixed.create_documents([raw]),
        "递归(200/20)": recursive.create_documents([raw]),
        "按标题切分": md.split_text(raw),
    }


def main() -> None:
    raw = Path("data/product.md").read_text(encoding="utf-8")
    emb = get_embeddings()
    for name, chunks in build_strategies(raw).items():
        vs = FAISS.from_documents(chunks, emb)
        hits = []
        for q, key in CHECKS:
            top = vs.similarity_search(q, k=1)
            hits.append("Y" if key in top[0].page_content else "N")
        print(f"{name:14s} top-1 命中: {' '.join(hits)}  ({hits.count('Y')}/{len(CHECKS)})")


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
固定长度(200)   top-1 命中: Y N Y Y  (3/4)
递归(200/20)    top-1 命中: Y Y Y Y  (4/4)
按标题切分      top-1 命中: Y Y Y Y  (4/4)
```

**输出解读**：固定长度切分把「预计 1-3 个工作日到账」从退款段落里切断，导致「退款多久到账」的 top-1 捞不到关键句；递归与按标题切分都完整保留。这就是「切分粒度直接决定召回质量」的数据证据。注意：具体命中数会随文档措辞浮动，**趋势稳定**——固定长度最差、按标题最稳。

**常见错误**：

- 每次跑都重新调 Embedding API，慢且费钱：学习阶段把索引 `save_local` 存下来复用，只有换文档或换模型才重建。
- 临时策略建的 FAISS 对象没保存：本脚本 intentionally 用内存索引做对比，正式索引以 `build_index.py` 产物为准。

### 步骤 4：RAG 问答链（LCEL + 引用）

**目标**：把 retriever 接进 LCEL 链，要求模型基于资料回答并标注引用编号。

**操作**：创建 `rag_chain.py`：

```python
# rag_chain.py：带引用编号的 RAG 问答链（LCEL 写法）
from dotenv import load_dotenv
from langchain_community.vectorstores import FAISS
from langchain_core.output_parsers import StrOutputParser
from langchain_core.prompts import ChatPromptTemplate

from common import get_embeddings, get_llm

load_dotenv()

PROMPT = ChatPromptTemplate.from_messages([
    ("system", """你是星云笔记的客服助手。仅依据下方资料回答问题；资料中没有的信息，回答「文档中未提及」，不要编造。
回答末尾列出你引用过的资料编号，格式如 [1][3]。

资料：
{context}"""),
    ("human", "{question}"),
])


def format_docs(docs) -> str:
    """把 chunk 格式化为带编号 + 标题出处的上下文块。"""
    blocks = []
    for i, d in enumerate(docs, 1):
        title = d.metadata.get("H3") or d.metadata.get("H2") or d.metadata.get("H1") or "未命名章节"
        blocks.append(f"[{i}] 《{title}》\n{d.page_content}")
    return "\n\n".join(blocks)


def build_retriever():
    emb = get_embeddings()
    vectorstore = FAISS.load_local(
        "vectorstore/product", emb, allow_dangerous_deserialization=True
    )
    return vectorstore.as_retriever(search_kwargs={"k": 4})


def build_chain():
    retriever = build_retriever()
    llm = get_llm()
    return (
        {
            "context": retriever | format_docs,      # 检索 → 格式化
            "question": lambda x: x["question"],     # 原样透传
        }
        | PROMPT
        | llm
        | StrOutputParser()
    )


def main() -> None:
    chain = build_chain()
    questions = [
        "退款政策是什么？",
        "团队版 API 限流是多少？超额返回什么？",
        "支持支付宝付款吗？",
    ]
    for q in questions:
        print(f"\nQ: {q}")
        print(f"A: {chain.invoke({'question': q})}")


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
Q: 退款政策是什么？
A: 专业版与团队版支持 7 天无理由退款：自付费成功之日起 7 个自然日内、且附件上传总量未超过 1GB 的用户可一键申请，退款原路返回，预计 1-3 个工作日到账。超过 7 天的订阅不支持退款，年度订阅中途取消的余额不可提现。[1]

Q: 团队版 API 限流是多少？超额返回什么？
A: 团队版为每分钟 1000 次请求。超出限流会返回 HTTP 429，并在响应头 X-RateLimit-Reset 中给出重置时间戳（Unix 秒），建议客户端实现指数退避重试。[2]

Q: 支持支付宝付款吗？
A: 文档中未提及。
```

**输出解读**：注意第三个问题——文档里没有支付渠道信息，模型按 Prompt 约束回答「文档中未提及」而不是编一个。**引用编号让每个论断可溯源，这是企业级 RAG 的底线要求**，也是面试时区分「玩具 Demo」和「生产系统」的细节。

**常见错误**：

- `ValueError: allow_dangerous_deserialization must be set to True`：FAISS 的 pickle 安全机制，见常见坑表第 1 条。
- 上下文拿到的是 `Document` 对象列表而非字符串：LCEL 里 retriever 必须接 `format_docs` 再进 Prompt，否则模板里会打印对象表示。

### 步骤 5：混合检索 + 重排完整代码

**目标**：搭建「向量 + BM25 双路召回 → 融合 → CrossEncoder 重排」的检索器，并用专有名词问题验证效果。

**操作**：先设置 HuggingFace 镜像（重排模型从 HF 下载，国内必需）：

```bash
export HF_ENDPOINT=https://hf-mirror.com
# PowerShell 用户：$env:HF_ENDPOINT="https://hf-mirror.com"
```

创建 `hybrid_search.py`：

```python
# hybrid_search.py：混合检索（向量 + BM25）+ CrossEncoder 重排
import jieba
from build_index import build_chunks
from langchain_community.retrievers import BM25Retriever
from langchain_community.vectorstores import FAISS
from langchain_core.output_parsers import StrOutputParser
from langchain_core.prompts import ChatPromptTemplate
from langchain.retrievers import ContextualCompressionRetriever, EnsembleRetriever
from langchain.retrievers.document_compressors import CrossEncoderReranker
from sentence_transformers import CrossEncoder

from common import get_embeddings, get_llm

RECALL_K = 10   # 双路各召回 10 条
FINAL_K = 3     # 重排后保留 3 条

PROMPT = ChatPromptTemplate.from_messages([
    ("system", "仅依据资料回答，资料没有就说不知道，并标注引用编号。\n\n资料：\n{context}"),
    ("human", "{question}"),
])


def format_docs(docs) -> str:
    return "\n\n".join(f"[{i}] {d.page_content}" for i, d in enumerate(docs, 1))


def build_retrievers(chunks):
    emb = get_embeddings()
    vectorstore = FAISS.from_documents(chunks, emb)
    vec_retriever = vectorstore.as_retriever(search_kwargs={"k": RECALL_K})

    # BM25 中文必须传分词函数，否则按空白切词，命中率趋近 0
    bm25_retriever = BM25Retriever.from_documents(
        chunks, preprocess_func=lambda text: list(jieba.cut(text))
    )
    bm25_retriever.k = RECALL_K

    ensemble = EnsembleRetriever(
        retrievers=[vec_retriever, bm25_retriever],
        weights=[0.6, 0.4],
    )
    return ensemble


def main() -> None:
    chunks = build_chunks()
    ensemble = build_retrievers(chunks)

    # 重排：CrossEncoder 对 (问题, chunk) 对精细打分
    reranker = CrossEncoderReranker(
        model=CrossEncoder("BAAI/bge-reranker-base"), top_n=FINAL_K
    )
    final_retriever = ContextualCompressionRetriever(
        base_compressor=reranker, base_retriever=ensemble
    )

    llm = get_llm()
    chain = (
        final_retriever
        | format_docs
        | (lambda ctx: {"context": ctx, "question": Q})
        | PROMPT
        | llm
        | StrOutputParser()
    )

    # 专有名词问题：纯向量检索的典型短板
    Q = "X-RateLimit-Reset 这个响应头是干什么的？"
    print(f"\nQ: {Q}")

    print("\n--- 纯向量检索 top-3 ---")
    emb = get_embeddings()
    vs = FAISS.from_documents(chunks, emb)
    for i, d in enumerate(vs.similarity_search(Q, k=3), 1):
        print(f"[{i}] {d.page_content[:60]}...")

    print("\n--- 混合 + 重排 top-3 ---")
    for i, d in enumerate(final_retriever.invoke(Q), 1):
        print(f"[{i}] {d.page_content[:60]}...")

    print(f"\nA: {chain.invoke(Q)}")


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
标题切分后: 12 个 chunk
二次递归后: 12 个 chunk

Q: X-RateLimit-Reset 这个响应头是干什么的？

--- 纯向量检索 top-3 ---
[1] API 密钥在「设置-开发者」页面创建，每个账号最多创建 5 个密钥...
[2] 星云笔记的用户数据默认存储在华东区域...
[3] 星云笔记开放 API 的默认限流为每分钟 60 次请求...

--- 混合 + 重排 top-3 ---
[1] 超出限流会返回 HTTP 429，并在响应头 X-RateLimit-Reset 中给出重置时间戳（Unix 秒）...
[2] 星云笔记开放 API 的默认限流为每分钟 60 次请求...
[3] API 密钥在「设置-开发者」页面创建，每个账号最多创建 5 个密钥...

A: X-RateLimit-Reset 响应头给出限流重置的时间戳（Unix 秒），客户端可据此等待后再重试；官方建议实现指数退避。[1]
```

**输出解读**：纯向量检索对 `X-RateLimit-Reset` 这种专有名词 + 编号的组合明显偏软（top-3 里没有真正含它的 chunk），因为向量更擅长「语义近似」而非「精确串匹配」；BM25 一路按字面召回补上，重排再把真正相关的顶到第一位。**混合检索不是玄学加成，是两类失败模式互补。**

**常见错误**：

- BM25 对中文失效：忘了传 `preprocess_func=jieba.cut`，整个 query 被当成一个 token，命中率趋近 0，详见常见坑表第 4 条。
- `CrossEncoder("BAAI/bge-reranker-base")` 下载卡住：先 `export HF_ENDPOINT=https://hf-mirror.com`；也可在 ModelScope 下载后传本地路径。
- 若你的 `langchain_community` 版本没有 `preprocess_func` 参数，升级 `langchain-community`，或按 `rank_bm25` 自行封装一个 Retriever。

### 步骤 6：「有无检索」对比实验

**目标**：同一问题分别问直连模型与 RAG 链，并排记录，直观看到幻觉减少。

**操作**：创建 `rag_vs_no_rag.py`：

```python
# rag_vs_no_rag.py：有无检索的对照实验
from rag_chain import build_chain
from common import get_llm

QUESTIONS = [
    "星云笔记团队版的 API 限流是多少？超额之后会怎样？",
    "专业版退款后多久到账？",
    "星云笔记支持支付宝个人转账退款吗？",  # 文档中未提及
]


def main() -> None:
    llm = get_llm()
    chain = build_chain()
    for q in QUESTIONS:
        direct = llm.invoke(q).content
        rag = chain.invoke({"question": q})
        print(f"\n{'=' * 60}\n【问题】{q}")
        print(f"\n[直连模型]\n{direct}")
        print(f"\n[RAG 增强]\n{rag}")


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
============================================================
【问题】星云笔记团队版的 API 限流是多少？超额之后会怎样？

[直连模型]
星云笔记团队版的 API 限流通常为每分钟 200 次请求，超额后会返回 429 状态码并建议稍后重试。（具体以官方文档为准）

[RAG 增强]
团队版为每分钟 1000 次请求。超出限流会返回 HTTP 429，并在响应头 X-RateLimit-Reset 中给出重置时间戳（Unix 秒）。[2]

============================================================
【问题】专业版退款后多久到账？

[直连模型]
一般为 3-5 个工作日原路退回。（具体以官方文档为准）

[RAG 增强]
退款原路返回，预计 1-3 个工作日到账。[1]

============================================================
【问题】星云笔记支持支付宝个人转账退款吗？

[直连模型]
支持，退款将退回原支付账户。（具体以官方文档为准）

[RAG 增强]
文档中未提及。
```

**输出解读**：直连模型对虚构产品「自信地编造」——200 次/分钟、3-5 个工作日、支持支付宝，全是合理但错误的数字；RAG 全部锚定在文档上，且对文档没有的信息明确拒答。**「幻觉减少」不是口号，是这个实验里肉眼可见的差异**。把这份输出并排贴进项目报告，就是 RAG 价值最直观的论证。

**常见错误**：

- 直连模型恰好答对：说明你挑的问题不够「私有」，换成本公司文档特有的问题（虚构产品天然占优）。
- 两边答案一样：检查 `build_chain` 是否真的加载了索引、`k` 是否太小导致检索不到。

### 步骤 7：RAGAS 评估完整流程

**目标**：构造黄金问答集，跑通「生成 dataset → evaluate → 四指标解读」全流程。

**操作 1**：创建黄金问答集 `data/golden.jsonl`（每行一条 JSON；最后一条专测「文档没有」的场景）：

```json
{"question": "专业版多少钱一个月？", "ground_truth": "专业版每月 18 元，支持无限笔记本与 10GB 附件。"}
{"question": "退款申请有时限吗？", "ground_truth": "自付费成功之日起 7 个自然日内可申请无理由退款，且期间附件上传总量未超过 1GB。"}
{"question": "团队版 API 的默认限流是多少？", "ground_truth": "团队版为每分钟 1000 次请求。"}
{"question": "API 超限流后客户端应该怎么做？", "ground_truth": "返回 HTTP 429，响应头 X-RateLimit-Reset 给出重置时间戳，建议指数退避重试。"}
{"question": "API 密钥可以创建几个？", "ground_truth": "每个账号最多创建 5 个密钥，只在创建时完整展示一次。"}
{"question": "数据默认存储在哪个区域？", "ground_truth": "默认存储在华东区域，企业客户可指定华东、华北或华南，数据不跨区域同步。"}
{"question": "注销账号后数据多久删除？", "ground_truth": "注销后有 30 天冷静期，超过 30 天全部数据彻底删除且不可恢复。"}
{"question": "星云笔记在新加坡有数据中心吗？", "ground_truth": "文档中未提及新加坡数据中心，仅支持华东、华北、华南三个区域。"}
```

**操作 2**：创建 `ragas_eval.py`（复用 `rag_chain.build_retriever` 拿上下文，保证评估用的就是线上同一条链路）：

```python
# ragas_eval.py：黄金问答集 → dataset → RAGAS 四指标评估
import json
from pathlib import Path

from dotenv import load_dotenv
from ragas import EvaluationDataset, evaluate
from ragas.embeddings import LangchainEmbeddingsWrapper
from ragas.llms import LangchainLLMWrapper
from ragas.metrics import (
    answer_relevancy,
    context_precision,
    context_recall,
    faithfulness,
)

from common import get_embeddings, get_llm
from rag_chain import build_chain, build_retriever

GOLDEN = Path("data/golden.jsonl")


def build_dataset():
    """跑一遍 RAG 链，把每条黄金问题变成 ragas 需要的样本。"""
    chain = build_chain()
    retriever = build_retriever()
    samples = []
    for line in GOLDEN.read_text(encoding="utf-8").strip().splitlines():
        item = json.loads(line)
        docs = retriever.invoke(item["question"])
        answer = chain.invoke({"question": item["question"]})
        samples.append({
            "question": item["question"],
            "answer": answer,
            "contexts": [d.page_content for d in docs],
            "ground_truth": item["ground_truth"],
        })
    return EvaluationDataset.from_list(samples)


def main() -> None:
    load_dotenv()
    dataset = build_dataset()
    print(f"dataset 共 {len(dataset)} 条")

    result = evaluate(
        dataset=dataset,
        metrics=[faithfulness, answer_relevancy, context_precision, context_recall],
        llm=LangchainLLMWrapper(get_llm()),
        embeddings=LangchainEmbeddingsWrapper(get_embeddings()),
    )
    print("\n===== RAGAS 四指标 =====")
    print(result)
    df = result.to_pandas()
    print("\n逐条明细：")
    print(df.to_string())


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
dataset 共 8 条

===== RAGAS 四指标 =====
{'faithfulness': 0.9134, 'answer_relevancy': 0.8871, 'context_precision': 0.7917, 'context_recall': 0.8750}

逐条明细：
  question  answer  contexts  ground_truth  faithfulness  ...
0 专业版多少钱一个月？ 专业版每月 18 元... [...] 专业版每月 18 元...  1.0  ...
7 星云笔记在新加坡有数据中心吗？ 文档中未提及。 [...] 文档中未提及新加坡...  1.0  ...
```

**输出解读**（四指标怎么读）：

- **faithfulness 0.91**：绝大多数论断能被上下文支持，剩余 0.09 的扣分通常在「把两个 chunk 的信息糅合时加了推断」——Prompt 里加一句「不要做任何推断」通常能再提一截。
- **answer_relevancy 0.89**：答案切题，扣分多来自「文档中未提及」这类短答被判定信息量不足——属可接受噪声，别为它牺牲拒答能力。
- **context_precision 0.79**：四个指标里最低，说明**瓶颈在检索精度**：k=4 的候选里有噪声 chunk。下一步该上重排（步骤 5 的检索器）而不是改 Prompt。
- **context_recall 0.88**：关键事实基本都捞到了，暂不需要动切分。

**这就是评估的价值：把「感觉不太好」变成「先去改哪一环」**。把实验数据按「有无重排 / 两种切分」分组各跑一轮，填进对比表，就是项目报告的核心素材。

**常见错误**：

- `ImportError` 或 `pip check` 报 langchain-core 版本冲突：RAGAS 依赖冲突，见常见坑表第 3 条。
- 指标全 0 或评估器报错：多半是裁判 LLM 的 key 没配（RAGAS 内部还要单独调 LLM），或 `ground_truth` 缺失导致 precision/recall 无法计算。
- 分数波动大：裁判 LLM 有随机性，`temperature` 固定为 0，同一配置重复跑两次取稳定值。

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| `FAISS.load_local` 报 `ValueError: allow_dangerous_deserialization must be set to True` | 索引用 pickle 序列化，LangChain 的反序列化安全开关默认关闭 | `FAISS.load_local(path, emb, allow_dangerous_deserialization=True)`；只加载你自己生成的索引，来源不明的索引等价于执行不可信代码 |
| 换了 Embedding 模型后检索全废，或报维度不匹配 | 旧索引由旧模型生成（如 1536 维），新模型查询向量是 1024 维，空间不一致 | 换模型 = 删掉索引目录全量重建；在 README 里记录「索引 ↔ 模型」对应关系，CI 加一条校验 |
| 装完 RAGAS 后 `ImportError` / `pip check` 报 langchain-core 版本冲突 | RAGAS 对 langchain-core 版本有约束，与项目里其他包可能冲突 | 用独立 venv 跑评估；锁版本组合以 RAGAS 官网兼容矩阵为准，先 `pip install "ragas>=0.2.0"` 再装其他包；冲突无解时评估单独一个环境跑 |
| 混合检索里 BM25 形同虚设，专有名词照样搜不到 | `BM25Retriever` 默认按空白字符切词，中文整句算一个 token，字面匹配失效 | `BM25Retriever.from_documents(chunks, preprocess_func=lambda t: list(jieba.cut(t)))` |
| 检索到了正确 chunk，模型仍然答错 | 上下文过长，关键信息被埋在中间（Lost in the middle）；或 Prompt 没有「仅依据资料」约束 | 重排后只保留 top-3~5；关键片段前置；Prompt 加拒答指令与引用编号要求 |
| `TextLoader` 读中文文件乱码或报错 | Windows 默认 GBK 编码，忘传 `encoding="utf-8"` | 所有读取显式 `encoding="utf-8"`；读取前用 `file -i data/product.md`（Git Bash）确认编码 |
| Markdown 表格被横切，模型回答表格类问题必错 | 递归切分把表格行从中间切断，表头与数据行分离 | 表格整块保留（切分前用正则切出表格单独成 chunk），或改用按标题切分 + 表格保护 |

## 四、自检清单

- [ ] 运行 `python split_compare.py`，三种策略 chunk 数不同，且固定长度策略「疑似被截断」数 ≥ 2，能从输出指出截断位置
- [ ] 运行 `python retrieval_compare.py`，固定长度策略的 top-1 命中数低于按标题切分策略，并能解释原因
- [ ] 运行 `python build_index.py` 后，`vectorstore/product/` 下生成 `index.faiss` 与 `index.pkl` 三个文件
- [ ] 运行 `python hybrid_search.py`，混合 + 重排的 top-1 与纯向量 top-1 不同，且混合结果包含 `X-RateLimit-Reset` 原句
- [ ] 运行 `python rag_vs_no_rag.py`，直连模型对至少 2 个问题给出编造数字，RAG 回答与文档一致
- [ ] 运行 `python ragas_eval.py`，四指标全部产出，faithfulness ≥ 0.8，并把四个数字填入实验记录表
- [ ] 把 `rag_chain.py` 的 `k` 从 4 改成 10 重跑评估，记录 context_precision 的变化方向并解释
- [ ] 合上讲义画出 RAG 全链路 ASCII 图，不看书写出每个环节的输入 / 输出 / 最易翻车点

## 五、延伸练习

1. **查询改写**：给 `rag_chain.py` 加一层前置改写——用 LLM 把带指代的多轮问题（「它多少钱？」）改写成独立查询后再检索，对比改写前后的 context_recall。提示：改写 Prompt 单独一个 chain，输入是「历史 + 当前问题」。
2. **切分 ablation**：固定其他环节，只把切分策略从「按标题」换成「固定长度 80 字」，重跑 RAGAS，记录四指标变化，写 300 字归因分析。提示：关注 context_recall 与 faithfulness 的联动。
3. **拒答专项集**：扩充 golden.jsonl，加入 5 条「文档里没有」的问题，观察 faithfulness 与 answer_relevancy 的变化，判断是否需要为拒答场景单独优化 Prompt。

## 六、面试考点

**Q1：RAG 全链路有哪些环节？哪三个最易翻车？**
30 秒骨架：加载 → 切分 → 向量化 → 索引 → 检索 → 重排 → 生成。最易翻车：切分（破坏语义单元）、检索（漏专有名词或关键 chunk 没进候选）、生成（上下文长导致模型无视资料）。补一句：所以我调优按链路顺序排查，先看检索结果再改 Prompt。

**Q2：chunk_size 怎么定？太大太小各有什么问题？**
30 秒骨架：本质是知识单元粒度。太大：向量被平均化，检索不精准，上下文还浪费 token；太小：语义不完整，模型拿到半句话，答案被截断。经验值 500 字左右、overlap 10%~20%，结构化文档优先按标题切分，最终以检索命中率和 RAGAS 指标验证。

**Q3：混合检索为什么有效？和只用向量检索的区别？**
30 秒骨架：向量检索擅长同义改写但漏专有名词、编号、错误码；BM25 擅长精确字面匹配但没有语义泛化。两路召回后加权或 RRF 融合，覆盖两类失败模式，是低成本高收益的优化。实践上 BM25 中文必须接分词器。

**Q4：RAGAS 四指标分别衡量什么？faithfulness 低先改哪里？**
30 秒骨架：faithfulness 衡量答案是否被上下文支持；answer_relevancy 衡量切题度；context_precision 衡量上下文精度；context_recall 衡量召回完整度。faithfulness 低说明模型在编造：先看是不是上下文太长或 Prompt 没约束，再考虑换模型；如果 context_precision 同时低，说明根子在检索，先上重排。

**Q5：RAG 效果不好，你的排查顺序是什么？**
30 秒骨架：第一步打印 top-k 原文，确认答案在不在候选里——不在就修切分、上混合检索、增大召回；在就进入第二步，看模型用没用上下文——没用就裁剪上下文、强化 Prompt 约束、或换更强模型；第三步才怀疑知识库覆盖与黄金集本身。原则是先定位环节再改参数。
