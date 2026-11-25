"""第六章（6.6~6.8）：高阶 RAG —— 把 LangChain 在做的事拆开看。

生产写法只有几行：

    hybrid = EnsembleRetriever(retrievers=[vector, bm25], weights=[0.5, 0.5])
    compressor = CrossEncoderReranker(model=HuggingFaceCrossEncoder("BAAI/bge-reranker-base"), top_n=3)
    retriever = ContextualCompressionRetriever(base_compressor=compressor, base_retriever=hybrid)

但这两行背后到底发生了什么？本文件用**纯标准库**把它们实现一遍：

    ① 朴素 Embedding + 余弦相似度   -> 向量检索（稠密向量，词袋近似）
    ② BM25（TF-IDF 家族）           -> 关键词检索（精确 token）
    ③ RRF 倒数排名融合               -> 多路召回（EnsembleRetriever）
    ④ "联合编码"思路的近似            -> Rerank 精排（CrossEncoderReranker）
    ⑤ context_precision/faithfulness -> 评估闭环

看懂之后再用框架，就只是"少写代码"，而不是"不知道在发生什么"。

  零依赖、零下载、零 API Key。运行：
      python ai_demo/05_rag_advanced.py
"""
from __future__ import annotations

import math
import re
from collections import Counter

# ===========================================================================
# 0. 语料：模拟企业知识库（含一个专有名词文档 + 两个"话题沾边"的干扰文档）
# ===========================================================================
CORPUS: list[tuple[str, str]] = [
    ("请假制度", "年假：员工入职满 1 年享有 5 天年假，满 3 年 10 天，满 10 年 15 天。病假每年 10 天带薪，需提供医院证明。"),
    ("报销制度", "差旅住宿标准：一线城市每晚不超过 500 元，二线城市不超过 350 元。餐费每天补贴 80 元，无需发票。"),
    # ↓ 目标文档：含专有名词 OrderService / K8s / helm
    ("部署文档", "OrderService 订单服务部署：使用 K8s 集群，helm 部署到 order-prod 命名空间，副本数 3，镜像版本 v2.4.1。"),
    # ↓ 干扰文档 A：也讲"部署/生产环境"，但不是订单服务
    ("部署规范", "生产环境通用部署规范：使用 Gunicorn 管理多个 uvicorn worker，worker 数量建议为 CPU 核数，容器不要以 root 运行。"),
    # ↓ 干扰文档 B：也讲"订单"，但讲的是业务状态而不是部署
    ("订单业务", "订单状态流转：待支付 → 已支付 → 已发货 → 已完成 → 已关闭。超时未支付 30 分钟自动关闭。"),
    ("安全规范", "密钥管理：所有 API Key 必须通过环境变量注入，禁止硬编码进代码仓库。数据库密码每 90 天轮换一次。"),
]

QUERY = "订单服务怎么部署到生产环境？"
GOLD_KEYWORDS = ["OrderService", "K8s", "helm", "order-prod"]


# ===========================================================================
# 1. 极简分词：英文/数字按词，中文按单字 + 相邻双字组合
#    （真实场景用 jieba / bge 自带 tokenizer，这里保持零依赖）
# ===========================================================================
def tokenize(text: str) -> list[str]:
    tokens = re.findall(r"[A-Za-z_][A-Za-z0-9_]*|\d+", text)
    chars = re.findall(r"[\u4e00-\u9fff]", text)
    tokens.extend(chars)
    tokens.extend(a + b for a, b in zip(chars, chars[1:]))   # 双字组合提升区分度
    return tokens


# ===========================================================================
# 2. 朴素 Embedding + 余弦相似度（对应 6.5.1 的教学版哈希向量）
#    注意：它本质是"词袋"，只能反映字面重叠，不能真正理解语义。
#    真实的 bge 这类模型才能捕捉"年假 ≈ 带薪休假"的同义关系。
# ===========================================================================
DIM = 128


def embed(text: str) -> list[float]:
    vec = [0.0] * DIM
    for tok in tokenize(text):
        idx = hash(tok) % DIM          # 用内置 hash 做"伪分布式编码"
        vec[idx] += 1.0
    norm = math.sqrt(sum(v * v for v in vec)) or 1.0
    return [v / norm for v in vec]


def cosine(a: list[float], b: list[float]) -> float:
    return sum(x * y for x, y in zip(a, b))


class VectorRetriever:
    """路 1：稠密向量检索（≈ vector_db.as_retriever()）"""

    def __init__(self, corpus: list[tuple[str, str]]):
        self.docs = corpus
        self.doc_vecs = [embed(f"{t} {c}") for t, c in corpus]

    def search(self, query: str, k: int = 5) -> list[tuple[int, float]]:
        qv = embed(query)
        scored = [(i, cosine(qv, dv)) for i, dv in enumerate(self.doc_vecs)]
        scored.sort(key=lambda x: x[1], reverse=True)
        return scored[:k]


# ===========================================================================
# 3. BM25 关键词检索（对应 BM25Retriever）
#    score = Σ IDF(qi) * (tf * (k1+1)) / (tf + k1 * (1 - b + b * dl/avgdl))
# ===========================================================================
class BM25Retriever:
    def __init__(self, corpus: list[tuple[str, str]], k1: float = 1.5, b: float = 0.75):
        self.docs = [f"{t} {c}" for t, c in corpus]
        self.k1, self.b = k1, b
        self.doc_tokens = [tokenize(d) for d in self.docs]
        self.doc_len = [len(t) for t in self.doc_tokens]
        self.avgdl = sum(self.doc_len) / len(self.doc_len)
        # 文档频率 df：某个词在多少篇文档里出现过
        self.df = Counter()
        for toks in self.doc_tokens:
            self.df.update(set(toks))
        self.n = len(self.docs)

    def idf(self, term: str) -> float:
        df = self.df.get(term, 0)
        # BM25 的 IDF 变体：词越罕见，权重越高（出现一次几乎就是"专有名词"）
        return math.log((self.n - df + 0.5) / (df + 0.5) + 1.0)

    def search(self, query: str, k: int = 5) -> list[tuple[int, float]]:
        q_terms = tokenize(query)
        scored = []
        for i, toks in enumerate(self.doc_tokens):
            tf = Counter(toks)
            dl = self.doc_len[i]
            score = 0.0
            for t in q_terms:
                if t not in tf:
                    continue
                f = tf[t]
                denom = f + self.k1 * (1 - self.b + self.b * dl / self.avgdl)
                score += self.idf(t) * (f * (self.k1 + 1)) / denom
            scored.append((i, round(score, 4)))
        scored.sort(key=lambda x: x[1], reverse=True)
        return scored[:k]


# ===========================================================================
# 4. RRF 倒数排名融合（对应 EnsembleRetriever(weights=[0.5, 0.5])）
#    公式：score(d) = Σ 1 / (k + rank(d))，k 常取 60
#    关键：只看排名、不看分数绝对值 -> 天然规避"余弦 0~1 vs BM25 0~30"的量纲问题
# ===========================================================================
def rrf_fuse(rankings: list[list[int]], k: int = 60, weights: list[float] | None = None) -> list[tuple[int, float]]:
    """rankings: 每路的文档 id 有序列表（从高到低）"""
    w = weights or [1.0] * len(rankings)
    scores: dict[int, float] = {}
    for path, ranked in zip(w, rankings):
        for rank, doc_id in enumerate(ranked, start=1):
            scores[doc_id] = scores.get(doc_id, 0.0) + path / (k + rank)
    return sorted(scores.items(), key=lambda x: x[1], reverse=True)


# ===========================================================================
# 5. Rerank：交叉编码器的"联合编码"思路（对应 CrossEncoderReranker）
#    双塔：query 和 doc 各自编码，互相看不见 —— 只能比"整体像不像"
#    交叉：把 query 和 doc 当一对同时看 —— 能判断"doc 是否真的回答了 query"
#
#    这里用"查询词覆盖率 + 稀有词加权"近似后者：
#    · 覆盖率：query 的词在 doc 里出现了多少（回答是否切题）
#    · 稀有词权重：专有名词覆盖的分量更重（OrderService 命中远比"服务"命中有价值）
# ===========================================================================
class CrossEncoderReranker:
    def __init__(self, corpus: list[tuple[str, str]], df: Counter, n_docs: int, top_n: int = 3):
        self.docs = [f"{t} {c}" for t, c in corpus]
        self.df, self.n, self.top_n = df, n_docs, top_n

    def _pair_score(self, query: str, doc: str) -> float:
        q_terms = set(tokenize(query))
        d_terms = set(tokenize(doc))
        if not q_terms:
            return 0.0
        hit = q_terms & d_terms
        # 每个命中词的权重 = 它的稀有度（1/df），专有名词因此获得高权重
        weight = sum(1.0 / self.df.get(t, 1) for t in hit)
        # 归一化到"query 有多少比例被覆盖"
        total = sum(1.0 / self.df.get(t, 1) for t in q_terms)
        return round(weight / total, 4) if total else 0.0

    def rerank(self, query: str, candidates: list[int]) -> list[tuple[int, float]]:
        scored = [(i, self._pair_score(query, self.docs[i])) for i in candidates]
        scored.sort(key=lambda x: x[1], reverse=True)
        return scored[: self.top_n]


# ===========================================================================
# 6. 评估闭环（对应 6.8 的 RAGAS 指标，这里是最朴素的近似）
# ===========================================================================
def eval_retrieval(ranked_doc_ids: list[int], gold_keywords: list[str]) -> dict:
    """近似 context_precision：标准答案的关键信息在召回结果里覆盖了多少。"""
    merged = "".join(CORPUS[i][1] for i in ranked_doc_ids)
    hit = sum(1 for kw in gold_keywords if kw in merged)
    return {
        "context_precision": round(hit / len(gold_keywords), 2),
        "hit_at_1": ranked_doc_ids[0] if ranked_doc_ids else -1,
    }


def eval_faithfulness(answer: str, contexts: list[str]) -> float:
    """近似 faithfulness：回答里的信息有多少能在上下文里找到（防幻觉）。"""
    ctx = set(tokenize("".join(contexts)))
    ans = set(tokenize(answer))
    if not ans:
        return 0.0
    return round(len(ans & ctx) / len(ans), 2)


# ===========================================================================
# 7. 演示
# ===========================================================================
def title(s: str) -> None:
    print(f"\n{'=' * 72}\n{s}\n{'=' * 72}")


def show(label: str, ranked: list[tuple[int, float]]) -> None:
    print(f"\n{label}")
    for pos, (i, score) in enumerate(ranked, 1):
        name = CORPUS[i][0]
        mark = "  <-- 目标" if name == "部署文档" else ""
        print(f"   {pos}. [{name}]  {score:.4f}{mark}")


def main() -> None:
    print(__doc__)

    vec = VectorRetriever(CORPUS)
    bm25 = BM25Retriever(CORPUS)

    title(f"查询：{QUERY}")
    print(f"\n语料共 {len(CORPUS)} 篇，其中 [部署文档] 是唯一同时含 OrderService / K8s / helm / order-prod 的文档，")
    print("[部署规范] 与 [订单业务] 是两篇'话题沾边但不是答案'的干扰文档。")

    # ---- 单路检索 ----
    v_res = vec.search(QUERY, k=5)
    b_res = bm25.search(QUERY, k=5)
    show("路 1 · 向量检索（≈ vector_db.as_retriever）", v_res)
    show("路 2 · BM25 关键词检索（≈ BM25Retriever）", b_res)

    # ---- 多路融合 ----
    fused = rrf_fuse([[i for i, _ in v_res], [i for i, _ in b_res]], k=60)
    show("多路融合 · RRF（≈ EnsembleRetriever(weights=[0.5,0.5])）", fused)

    # ---- Rerank 精排 ----
    reranker = CrossEncoderReranker(CORPUS, bm25.df, bm25.n, top_n=3)
    reranked = reranker.rerank(QUERY, [i for i, _ in fused])
    show("Rerank 精排（≈ CrossEncoderReranker(top_n=3)）", reranked)

    # ---- 对比小结 ----
    title("三阶段对比")
    print(f"""
    单路向量 : 头部 = {CORPUS[v_res[0][0]][0]}
    单路 BM25: 头部 = {CORPUS[b_res[0][0]][0]}
    融合 RRF : 头部 = {CORPUS[fused[0][0]][0]}
    精排 Top3: {[CORPUS[i][0] for i, _ in reranked]}

    为什么需要融合？
      · 两路各有偏好：向量看"整体像不像"，BM25 看"关键词命中没"，
        融合后任一路命中的文档都不会被丢掉（召回更全）。
      · RRF 只看排名不看分数，天然规避了"余弦 0~1 与 BM25 0~30 量纲不同"的问题。

    为什么还需要 Rerank？
      · 粗召回追求"别漏"，允许把 [部署规范][订单业务] 这类干扰项一起捞上来；
      · 精排用"查询覆盖率 + 稀有词权重"重新打分，
        专有名词 OrderService / order-prod 命中与否成为决定性因素，干扰项被压到后面。
      · 这就是"双塔管召回、交叉编码器管精排"的分工：一个求全，一个求准。
""")

    # ---- 评估 ----
    title("评估闭环（≈ RAGAS 的 context_precision / faithfulness）")
    for label, ranked in (("单路向量", v_res), ("多路融合", fused), ("融合 + 精排", reranked)):
        m = eval_retrieval([i for i, _ in ranked], GOLD_KEYWORDS)
        print(f"   {label:<12} context_precision = {m['context_precision']:.2f}"
              f"    Top1 = {CORPUS[m['hit_at_1']][0]}")

    answer = "OrderService 通过 helm 部署到 K8s 的 order-prod 命名空间，副本数 3。"
    ctx = [CORPUS[i][1] for i, _ in reranked]
    print(f"\n   faithfulness = {eval_faithfulness(answer, ctx):.2f}"
          f"    （回答：{answer}）")

    print("""
    评估的意义：没有评估，调 RAG 就是玄学。
    换 Embedding、改 chunk 大小、调 Prompt 之后到底变好还是变坏？
    只有把"检索到没（context_precision）"和"胡说没（faithfulness）"
    变成两个可比较的数字，才能做回归（第七章 ai_cs 的 scripts/evaluate.py 就是这套）。

    生产提示：本文件用哈希伪 Embedding + 规则化 Rerank，只为讲清机制。
    真实项目请用 examples/04b_rag_advanced.py（bge 向量 + bge-reranker 精排）。
""")


if __name__ == "__main__":
    main()
