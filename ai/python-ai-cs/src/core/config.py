"""全局配置（对应 Java 侧 RagProperties + application.yaml）。

所有 RAG / 业务参数收敛于此，环境变量可覆盖默认值。
设计原则与 Java 版一致：**参数外置 + 每项可独立开关**，便于逐项 A/B 验证收益。

配置来源优先级：环境变量 > .env 文件 > 本文件默认值。
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

ROOT = Path(__file__).resolve().parents[2]


class StorageSettings(BaseSettings):
    """文档存储参数。

    知识文档不再从项目目录扫描加载，而是经管理端上传后落入存储；
    存储根目录刻意位于应用部署目录之外——部署目录随发版重建，知识文档必须独立保留。
    后续迁移 MinIO 时仅替换 DocumentStorage 实现，本配置改为 MinIO 连接参数。
    """

    model_config = SettingsConfigDict(env_prefix="RAG_STORAGE_", extra="ignore")

    dir: str = Field(default="../rag-data/documents")
    """存储根目录。相对路径相对应用工作目录解析；支持绝对路径。"""

    max_file_size_mb: int = Field(default=20)
    """单文件大小上限（MB），超出拒绝上传。"""


class ChunkSettings(BaseSettings):
    """分块上下文参数（治「上下文段落脱离」）。

    上下文的注入判据：**语料级唯一 vs 语料级共有**。
    唯一（各文档的父节导语、面包屑、祖先标签）→ 写进正文；
    共有（6 份政策文档完全相同的版本号）→ 不进正文，答案期随引用返回。

    每一项都可独立开关，便于逐项 A/B 验证其收益。
    """

    model_config = SettingsConfigDict(env_prefix="RAG_CHUNK_", extra="ignore")

    include_document_meta: bool = Field(default=False)
    """是否把文档元信息（版本 / 生效日期）写入分块正文。默认 False。

    实测为**净负**：版本号在语料的 6 份政策文档里完全相同，广播则 BM25 判别力归零；
    挂在文档首块时首块是泛化政策概述，与具体问题语义错位，最高精排分被压到
    -1.53 / -1.60，刚好跌破 no_answer_threshold(-1.5) → 被判「知识库无答案」。
    正确的位置是**答案期随引用返回**，不是检索期正文。
    """

    inherit_section_lead: bool = Field(default=True)
    """是否把父小节的导语段继承到子小节的分块。默认 True。

    确定性消融实测 hit@1 **+3.23pp**（90.32% → 93.55%）、MRR 0.9409 → 0.9543，
    hit@5 保持 100%，是三项里**唯一的正收益**。

    为什么「广播一段共享文本」反而是正收益：父小节导语描述的是该组内容的共同主题，
    它在语料中**各不相同**（各文档导语内容不同），复制进组内每个分块都是判别信号。
    与「元信息」的差别在于：导语语料级唯一，版本号语料级共有。
    """

    lead_max_length: int = Field(default=200)
    """导语的最大长度（字符）。超过此长度的段落视为正文而非导语，不参与继承。"""

    include_list_ancestors: bool = Field(default=True)
    """是否把列表项的祖先标签（如「师资：」）补回分块。默认 True。

    这是**区分性上下文**，只在父标签确实不在本分块内时补一行，
    是「缺失信息回填」而非「信息复制」。检索指标中性，但修复了真实的层级丢失。
    """


class RedisSettings(BaseSettings):
    """Redis Stack 向量存储参数（RediSearch 向量索引）。"""

    model_config = SettingsConfigDict(env_prefix="REDIS_", extra="ignore")

    host: str = Field(default="localhost")
    port: int = Field(default=6379)
    user: str = Field(default="default")
    password: str = Field(default="")
    """Redis 密码。本机无密码时留空（不发 AUTH）。"""

    index_name: str = Field(default="rag-policy-index")
    """向量索引名称。"""

    prefix: str = Field(default="rag:policy:")
    """Hash key 前缀，便于按业务隔离与清理。"""

    dimension: int = Field(default=1024)
    """向量维度，必须与 embedding 模型一致（text-embedding-v3 为 1024）。"""

    metadata_keys: list[str] = Field(default_factory=lambda: [
        "docKey", "title", "category", "version",
        "effectiveDate", "fileName", "chunkIndex", "chunkTotal",
    ])
    """需写入 RediSearch 索引的元数据字段。"""

    drop_index_on_reload: bool = Field(default=False)
    """重建知识库时是否删除向量索引。

    默认 False：索引只在创建时建一次，重建只需清理旧向量（key），
    保留索引可避免「写入时索引不存在」。仅当 metadata schema 变化时才置 True。
    """


class Bm25Settings(BaseSettings):
    """BM25 全文索引参数。

    与向量索引同批 JSON key（同一份分块数据），只是再建一个面向全文的索引。
    """

    model_config = SettingsConfigDict(env_prefix="RAG_BM25_", extra="ignore")

    enabled: bool = Field(default=True)
    index_name: str = Field(default="rag-policy-text-index")
    """全文索引名称（与向量索引分开，避免 schema 冲突）。"""

    language: str = Field(default="chinese")
    """建索引时的分词语言。

    必须在建索引期指定（RediSearch 用 Friso 中文分词器），**事后改不了**——
    改语言需删索引重建，否则中文会被按空格/标点切分导致检索不到。
    """

    scorer: str = Field(default="BM25")
    title_weight: float = Field(default=3.0)
    """标题命中的权重（正文相对标题）。标题命中通常更精准。"""

    drop_index_on_reload: bool = Field(default=False)
    """重建知识库时是否删除并重建全文索引（分词在建索引期完成）。"""


class RerankSettings(BaseSettings):
    """精排（cross-encoder）模型参数。"""

    model_config = SettingsConfigDict(env_prefix="RAG_RERANK_", extra="ignore")

    enabled: bool = Field(default=True)
    """模型文件不存在时自动降级为「不精排」，此项仅用于强制关闭。"""

    model_path: str = Field(default="D:/models/bge-reranker-base/model_quantized.onnx")
    """ONNX 模型文件路径。仓库之外（约 266MB，不入版本库）。"""

    tokenizer_path: str = Field(default="D:/models/bge-reranker-base/tokenizer.json")
    """分词器文件路径（与模型同目录）。"""

    max_sequence_length: int = Field(default=512)
    """单次打分的最大序列长度（token）。"""


class HybridSettings(BaseSettings):
    """混合检索参数（查询扩展 → 多路召回 → RRF 融合 → 精排）。"""

    model_config = SettingsConfigDict(env_prefix="RAG_HYBRID_", extra="ignore")

    enabled: bool = Field(default=True)
    """关闭后退回单一向量召回，用于效果对比与故障降级。"""

    query_expansion_count: int = Field(default=2)
    """查询扩展：生成的改写 query 数量。1 表示不做扩展（只用原问题）。

    ⚠️ 消融实验必须用 1：查询扩展调 LLM 改写检索式，**每次采样不同**，
    同配置连跑两次 hit@1 相差 2 条用例（96.77% vs 90.32%）。
    比策略时必须关掉扩展以隔离变量。
    """

    include_original_query: bool = Field(default=True)
    """查询扩展时是否包含原问题。原问题始终参与召回，避免扩展质量差时丢召回。"""

    vector_top_k: int = Field(default=20)
    """向量路召回条数。召回池要大于最终返回条数，给精排留出排序空间。"""

    vector_min_score: float = Field(default=0.3)
    """向量路的最低相似度阈值。刻意低于 rag.min_score：精排前放宽阈值多捞候选。"""

    bm25_top_k: int = Field(default=20)
    """BM25 路召回条数。"""

    rerank_top_k: int = Field(default=5)
    """精排后送入生成的片段数。"""

    no_answer_threshold: float = Field(default=-4.5)
    """无答案判定阈值：当**最高**精排分仍低于此值时，判定「知识库没有答案」。

    bge-reranker 输出的是 logit（未过 sigmoid 的分类器原始输出），可正可负，
    logit=0 对应「50% 概率」的决策边界。负数只表示「模型认为这段不像答案」。

    ⚠️ **阈值必须按自己的语料标定，不能照搬**——Java 版用 -1.5 是基于
    「12 份文档 / 233 分块」的语料标定的（in-domain 最低 -1.497）。
    本项目当前语料（1 份文档 / 18 分块）的实际分布是：

        in-domain（知识库有答案）  n=20  best 范围 [-3.970,  5.767]
        out-domain（知识库无答案）  n=4   best 范围 [-9.457, -5.782]

          阈值    误杀 in(应保留)   漏判 out(应拦截)   总错误
          -6.0     0/20 ( 0.0%)      1/4  (25.0%)       1
          -5.0     0/20 ( 0.0%)      0/4  ( 0.0%)       0
         **-4.5**  **0/20 ( 0.0%)**  **0/4  ( 0.0%)**  **0**   ← 默认
          -4.0     0/20 ( 0.0%)      0/4  ( 0.0%)       0
          -3.0     1/20 ( 5.0%)      0/4  ( 0.0%)       1
          -1.5     5/20 (25.0%)      0/4  ( 0.0%)       5   ← 照搬 Java 版：误杀 5 例

    取 -4.5（最优区间 [-5, -4] 的中点）：语料变化后应重新标定，
    方法见 ``scripts/calibrate_threshold.py``。
    """

    rerank_score_gap: float = Field(default=3.0)
    """相对分数阈值：保留分数不低于「最高分 - gap」的候选。

    解决绝对阈值在不同问题下表现不一致的问题——问法越口语化，最佳候选的绝对分越低，
    但「最佳分 - gap」的相对关系稳定。

    ⚠️ gap 不能太小：实测「重庆校区有哪几个方向」，最相关块得 8.09，
    另外两个方向分列的块只有 1.89 与 -0.96（它们同样是答案的一部分），
    gap 若取 3.0 这些同簇相关块会被当噪声砍掉，23 条候选只剩 1 条。
    """

    rerank_candidate_limit: int = Field(default=30)
    """送入精排的候选上限（RRF 融合后先截断，再精排）。

    ⚠️ 与 vector/bm25_top_k 是**两件事**：本项控「送进精排的条数」，
    后者控「候选池大小」。候选池必须留足冗余——把 top-k 从 20 砍到 10 会让
    口语化问法的正确分块进不了候选池，最终触发「判定知识库无答案」。
    """

    bm25: Bm25Settings = Field(default_factory=Bm25Settings)
    rerank: RerankSettings = Field(default_factory=RerankSettings)


class EvalSettings(BaseSettings):
    """检索评测参数。"""

    model_config = SettingsConfigDict(env_prefix="RAG_EVAL_", extra="ignore")

    cases_path: str = Field(default="docs/eval/retrieval-cases.json")
    """评测集文件路径（相对应用工作目录）。"""

    case_timeout_ms: int = Field(default=60_000)
    """单次评测的超时毫秒数（单用例上限）。"""


class AppointmentSettings(BaseSettings):
    """预约业务参数。"""

    model_config = SettingsConfigDict(env_prefix="RAG_APPOINTMENT_", extra="ignore")

    advance_days: int = Field(default=14)
    """开放预约的未来天数。"""

    max_active_per_student: int = Field(default=3)
    """同一学生进行中的预约数量上限。"""

    time_slots: list[str] = Field(default_factory=lambda: [
        "09:00-12:00 上午",
        "14:00-17:00 下午",
        "18:00-20:00 晚上",
    ])
    """可预约时间段（与前端选择器、LLM 工具描述保持一致）。"""


class ModelSettings(BaseSettings):
    """模型服务参数（均 OpenAI 兼容）。"""

    model_config = SettingsConfigDict(env_prefix="", extra="ignore")

    chat_api_key: str = Field(default="", validation_alias="DEEPSEEK_API_KEY")
    chat_base_url: str = Field(default="https://api.deepseek.com/v1",
                               validation_alias="DEEPSEEK_BASE_URL")
    chat_model: str = Field(default="deepseek-v4-flash", validation_alias="DEEPSEEK_MODEL")
    chat_temperature: float = Field(default=0.1)
    """问答要稳定（高温会让引用编号与事实表述漂移）。"""

    embedding_api_key: str = Field(default="", validation_alias="DASHSCOPE_API_KEY")
    embedding_base_url: str = Field(default="https://dashscope.aliyuncs.com/compatible-mode/v1")
    embedding_model: str = Field(default="text-embedding-v3")
    embedding_dimensions: int = Field(default=1024)
    """嵌入维度（text-embedding-v3 为 1024）。"""

    embedding_batch_size: int = Field(default=10)
    """单次嵌入批量大小（text-embedding-v3 单批上限为 10）。"""

    request_timeout: float = Field(default=60.0)
    """外部模型调用超时（秒）。"""


class DatabaseSettings(BaseSettings):
    """业务库参数。

    默认 SQLite（零依赖、免安装），URL 可改为 MySQL：
    `mysql+pymysql://ragapp:ragapp123@localhost:3306/rag_app`
    """

    model_config = SettingsConfigDict(env_prefix="DB_", extra="ignore")

    url: str = Field(default="sqlite:///./data/business.db")
    echo: bool = Field(default=False)


class Settings(BaseSettings):
    """应用总配置。"""

    model_config = SettingsConfigDict(
        env_file=str(ROOT / ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = Field(default="python-ai-cs", validation_alias="APP_NAME")
    app_version: str = Field(default="1.0.0")
    environment: str = Field(default="dev", validation_alias="APP_ENV")
    """运行环境：dev（灌入演示数据）/ prod（不灌演示数据，由 DBA 自行准备）。"""
    host: str = Field(default="127.0.0.1", validation_alias="APP_HOST")
    port: int = Field(default=8082, validation_alias="APP_PORT")
    """服务端口。默认 8082（8080/8081 已被本机其它应用占用）。"""

    storage: StorageSettings = Field(default_factory=StorageSettings)
    chunk: ChunkSettings = Field(default_factory=ChunkSettings)
    redis: RedisSettings = Field(default_factory=RedisSettings)
    hybrid: HybridSettings = Field(default_factory=HybridSettings)
    eval: EvalSettings = Field(default_factory=EvalSettings)
    appointment: AppointmentSettings = Field(default_factory=AppointmentSettings)
    models: ModelSettings = Field(default_factory=ModelSettings)
    database: DatabaseSettings = Field(default_factory=DatabaseSettings)

    # ---------- 顶层 RAG 参数 ----------

    chunk_size: int = Field(default=500, validation_alias="RAG_CHUNK_SIZE")
    """文档分块大小（字符）。"""

    max_results: int = Field(default=5, validation_alias="RAG_MAX_RESULTS")
    """每次检索返回的最大片段数（单一向量召回数）。"""

    min_score: float = Field(default=0.5, validation_alias="RAG_MIN_SCORE")
    """检索最低相似度分数，低于该值的结果被过滤。"""

    embedding_batch_size: int = Field(default=10, validation_alias="RAG_EMBEDDING_BATCH_SIZE")
    """单次嵌入批量大小（text-embedding-v3 单批上限为 10）。"""

    max_conversation_turns: int = Field(default=20, validation_alias="RAG_MAX_CONVERSATION_TURNS")
    """会话记忆保留的最大消息数（滑动窗口）。"""

    max_tool_calling_round_trips: int = Field(default=5, validation_alias="RAG_MAX_TOOL_ROUND_TRIPS")
    """工具调用最大轮数，防止模型反复调用工具的死循环。"""

    @property
    def rag_root(self) -> Path:
        """应用工作目录（配置的相对路径基准）。"""
        return ROOT

    def storage_root(self) -> Path:
        """文档存储根目录绝对路径。"""
        raw = Path(self.storage.dir.strip())
        if not raw.is_absolute():
            raw = (ROOT / raw).resolve()
        return raw

    def eval_cases_path(self) -> Path:
        """评测集文件绝对路径。"""
        raw = Path(self.eval.cases_path.strip())
        if not raw.is_absolute():
            raw = (ROOT / raw).resolve()
        return raw

    @property
    def chat_ready(self) -> bool:
        """对话模型是否已配置（未配置时应用仍可启动，问答接口不可用）。"""
        return bool(self.models.chat_api_key)

    @property
    def embedding_ready(self) -> bool:
        """嵌入模型是否已配置。"""
        return bool(self.models.embedding_api_key)


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """获取全局配置单例（进程内缓存）。"""
    return Settings()


settings = get_settings()
