"""混合检索器：查询扩展 → 多路召回 → RRF 融合 → 精排。

**完整管线**：

1. **查询扩展**：把口语化问题改写成政策检索式（见 :mod:`src.rag.query_expander`）
2. **多路召回**：每个检索式同时走向量路（语义）与 BM25 路（关键词）
3. **RRF 融合**：按名次而非分数合并两路结果
4. **精排**：cross-encoder 对融合后的候选重新打分排序，取 top-N

**为什么用 RRF 而非加权求和**：向量路的余弦相似度与 BM25 的 TF-IDF 分数量纲完全不同，
直接加权需要归一化且权重难以稳定调优。RRF 只看名次（``1/(k+rank)``），
对两路都公平，是混合检索的通行做法。

**降级策略**（任一环节失败都不应让问答不可用）：

- 查询扩展失败 → 只用原问题
- 向量路失败 → 只走 BM25 路
- BM25 索引缺失/检索失败 → 只走向量路
- 精排模型缺失/推理失败 → 直接用融合结果按原顺序截断

---

## ⚠️ 跨路去重必须用业务键，不能用框架的 equals

Java 侧用框架的 ``ReciprocalRankFuser`` 时踩过一个隐蔽的坑：
它用 ``Map<Content, Double>`` 聚合，依赖 ``Content`` 的 equals/hashCode——
而 **``Content`` 的相等性包含 metadata**。向量路的 metadata 是
``{SCORE, EMBEDDING_ID}``、BM25 路是空 map，于是**同一个分块**被当成两个不同条目。

这会造成两个实际后果：

1. **RRF 分数被拆散**：一个分块若在向量路与 BM25 路都命中（恰恰说明它相关），
   本该累加的 ``1/(k+rank)`` 分数被摊到两个副本上，各得一半——
   越是被多路确认的强相关分块，融合分反而越低。
2. **精排槽位被浪费**：top-K 里塞着同一个分块的多个副本，
   真正不同的候选被挤出。实测「重庆校区有哪几个方向？」，
   top-5 中「1 现有方向介绍」占了两席，「1.1 Java 智能体开发」因此被挤掉。

本模块改用**分块标识**（docKey + 正文）作为聚合键：
同一分块无论从哪条路召回都累加到同一项，且最终只保留一条。
"""

from __future__ import annotations

import math
import time
from dataclasses import dataclass, field

from src.core.config import HybridSettings
from src.core.logging import get_logger
from src.rag.bm25 import Bm25Retriever
from src.rag.embedding import EmbeddingClient
from src.rag.query_expander import QueryExpander
from src.rag.rerank import ScoringModelProvider
from src.rag.vector_store import RedisVectorStore

logger = get_logger("rag.hybrid")

# RRF 常数 k=60（与主流实现一致）
RRF_K = 60


@dataclass
class Content:
    """检索到的一条内容（分块正文 + 来源元数据 + 分数）。"""

    text: str
    metadata: dict[str, str] = field(default_factory=dict)
    score: float = 0.0
    reranked_score: float | None = None
    """精排原始 logit（可正可负），供调试与阈值标定。"""


class HybridRetriever:
    """混合检索器（项目对外的检索入口）。"""

    def __init__(
        self,
        vector_store: RedisVectorStore,
        embedding_client: EmbeddingClient,
        bm25_retriever: Bm25Retriever,
        query_expander: QueryExpander,
        scoring_provider: ScoringModelProvider,
        hybrid_config: HybridSettings,
        vector_top_k: int = 20,
        vector_min_score: float = 0.3,
    ) -> None:
        self.vector_store = vector_store
        self.embedding_client = embedding_client
        self.bm25_retriever = bm25_retriever
        self.query_expander = query_expander
        self.scoring_provider = scoring_provider
        self.config = hybrid_config
        self.vector_top_k = vector_top_k
        self.vector_min_score = vector_min_score

    # ---------- 主流程 ----------

    def retrieve(self, query: str) -> list[Content]:
        """执行混合检索。"""
        if not self.config.enabled:
            # 混合检索关闭：退回单一向量召回
            return self._vector_only(query)

        start = time.time()

        # ① 查询扩展（一次 LLM 调用，混合检索里唯一的外部模型往返）
        # 降级能力不应依赖被调方自觉：即便 QueryExpander 内部已兜底，这里再兜一层，
        # 保证「扩展失败只影响召回率，不影响问答可用性」这条契约由管线自己保证。
        try:
            queries = self.query_expander.expand(query)
        except Exception as exc:
            logger.warning("查询扩展异常，仅使用原问题检索: %s", exc)
            queries = [query]
        if not queries:
            queries = [query]
        expanded_at = time.time()

        # ② 多路召回：每个检索式各走向量路与 BM25 路
        ranked_lists: list[list[Content]] = []

        # 向量路：所有检索式共享一次批量嵌入调用
        try:
            ranked_lists.extend(
                self._retrieve_vector_all(queries, self.vector_top_k, self.vector_min_score)
            )
        except Exception as exc:
            logger.warning("向量路召回失败: %s", exc)

        # BM25 路：本地 Redis 全文检索，逐个检索式查询
        if self.config.bm25.enabled:
            for text in queries:
                try:
                    hits = self.bm25_retriever.retrieve(text, self.config.bm25_top_k)
                    if hits:
                        ranked_lists.append(
                            [
                                Content(text=h.text, metadata=dict(h.metadata))
                                for h in hits
                            ]
                        )
                except Exception as exc:
                    logger.warning("BM25 召回失败: %s", exc)
        recalled_at = time.time()

        if not ranked_lists:
            logger.warning("多路召回无结果: query=%s", query)
            return []

        # ③ RRF 融合
        fused = ranked_lists[0] if len(ranked_lists) == 1 else fuse_by_segment(ranked_lists)

        # ④ 精排
        reranked = self._rerank(fused, query)
        finished_at = time.time()

        logger.info(
            "混合检索完成: 检索式 %d 个 / 候选 %d 条 / 返回 %d 条 | 扩展 %d ms + 召回 %d ms + 精排 %d ms = 总计 %d ms",
            len(queries),
            len(fused),
            len(reranked),
            int((expanded_at - start) * 1000),
            int((recalled_at - expanded_at) * 1000),
            int((finished_at - recalled_at) * 1000),
            int((finished_at - start) * 1000),
        )

        # ⑤ 统一对外分数语义（score 与排序单调一致）
        return normalize_scores(reranked)

    # ---------- 内部：向量路 ----------

    def _retrieve_vector_all(
        self, texts: list[str], top_k: int, min_score: float
    ) -> list[list[Content]]:
        """批量召回：多个检索式共享**一次**嵌入 API 调用。

        ⚠️ 绝不能循环调用单条嵌入——框架自带的检索器一次只处理一个 query，
        混合检索有多个检索式，会变成 N 次「嵌入 API 往返 + 一次 Redis KNN」。
        嵌入 API 是外网调用，单次往返数百毫秒，是混合检索的主要延迟来源之一。
        """
        if not texts:
            return []

        embed_start = time.time()
        vectors = self.embedding_client.embed_all(texts)
        embed_cost = int((time.time() - embed_start) * 1000)

        search_start = time.time()
        results: list[list[Content]] = []
        for vector in vectors:
            hits = self.vector_store.search(vector, top_k, min_score)
            results.append(
                [
                    Content(
                        text=h.text,
                        metadata=dict(h.metadata),
                        score=h.score,
                    )
                    for h in hits
                ]
            )
        search_cost = int((time.time() - search_start) * 1000)

        logger.debug(
            "向量路批量召回: %d 个检索式 / 嵌入 %d ms / KNN 检索 %d ms",
            len(texts),
            embed_cost,
            search_cost,
        )
        return results

    def _vector_only(self, query: str) -> list[Content]:
        """单一向量召回（混合检索关闭时使用）。"""
        try:
            return self._retrieve_vector_all([query], self.vector_top_k, self.vector_min_score)[0]
        except Exception as exc:
            logger.warning("向量召回失败: %s", exc)
            return []

    # ---------- 内部：精排 ----------

    def _rerank(self, candidates: list[Content], question: str) -> list[Content]:
        """对候选片段重排序（阈值逻辑与 Java 侧严格一致）。"""
        top_k = self.config.rerank_top_k
        if not candidates:
            return []
        if not self.config.rerank.enabled:
            return _truncate(candidates, top_k)

        # 候选上限：精排是纯 CPU 推理（约 175ms/条），耗时随候选数线性增长。
        # RRF 融合后的头部已是最相关候选，先截断再精排可显著降低延迟。
        candidate_limit = self.config.rerank_candidate_limit
        if candidate_limit > 0 and len(candidates) > candidate_limit:
            logger.debug(
                "候选数 %d 超过上限 %d，截断后再精排", len(candidates), candidate_limit
            )
            candidates = candidates[:candidate_limit]

        model = self.scoring_provider.get()
        if model is None:
            # 模型不可用：降级为按融合顺序截断
            return _truncate(candidates, top_k)

        try:
            scores = model.score_all([c.text for c in candidates], question)
            if len(scores) != len(candidates):
                logger.warning(
                    "精排返回分数数量异常（期望 %d 实得 %d），降级为不精排",
                    len(candidates),
                    len(scores),
                )
                return _truncate(candidates, top_k)

            # 按分数降序重排（稳定排序：同分保持融合顺序）
            order = sorted(
                range(len(candidates)),
                key=lambda i: scores[i],
                reverse=True,
            )
            best = scores[order[0]]

            # ① 无答案判定：连最高分都低于阈值 → 知识库确实没有这条政策。
            #    此时返回空列表，让下游按「资料未提及即拒答」作答，而不是硬凑无关内容。
            if best < self.config.no_answer_threshold:
                logger.info(
                    "判定知识库无答案: 最高精排分 %.4f < 阈值 %s",
                    best,
                    self.config.no_answer_threshold,
                )
                return []

            # ② 相对阈值过滤：保留与最佳候选差距在 gap 以内的候选。
            #    cross-encoder 的分数只在同一问题内有相对意义，逐候选用绝对阈值会误杀。
            relative_min = best - self.config.rerank_score_gap

            result: list[Content] = []
            for idx in order:
                if len(result) >= top_k:
                    break
                score = scores[idx]
                if score < relative_min:
                    # 与最佳候选差距过大：宁可不给也不给噪声
                    logger.debug(
                        "精排分数 %.4f 低于相对阈值 %.4f（最佳分 %.4f - gap %s），丢弃该候选",
                        score,
                        relative_min,
                        best,
                        self.config.rerank_score_gap,
                    )
                    continue
                candidate = candidates[idx]
                result.append(
                    Content(
                        text=candidate.text,
                        metadata=dict(candidate.metadata),
                        score=_sigmoid(score),
                        reranked_score=score,
                    )
                )
            if not result:
                # 兜底：理论上不会发生（best 自身必然满足 best >= best - gap），
                # 但若 gap 配置异常（如 NaN），宁按融合顺序给 top-K 也不要返回空。
                logger.warning(
                    "精排后无候选通过阈值（最佳分 %.4f 相对阈值 %.4f），降级为按融合顺序返回 top-%d",
                    best,
                    relative_min,
                    top_k,
                )
                return _truncate(candidates, top_k)
            logger.debug(
                "精排完成: %d 条候选 -> %d 条（最佳分 %.4f，相对阈值 = %.4f - %s）",
                len(candidates),
                len(result),
                best,
                best,
                self.config.rerank_score_gap,
            )
            return result
        except Exception as exc:
            logger.warning("精排推理失败，降级为不精排: %s", exc)
            return _truncate(candidates, top_k)


# ---------- 模块级工具函数 ----------


def fuse_by_segment(ranked_lists: list[list[Content]]) -> list[Content]:
    """按分块标识做 RRF 融合。

    **为什么不直接用框架的 ReciprocalRankFuser**：它用 ``Map<Content, Double>`` 聚合，
    依赖 ``Content`` 的 equals/hashCode——而 ``Content`` 的相等性**包含 metadata**。
    向量路的 metadata 是 ``{SCORE, EMBEDDING_ID}``、BM25 路是空 map，
    于是**同一个分块**被当成两个不同条目（详见模块说明）。

    本方法改用**分块标识**（docKey + 正文）作为聚合键：
    同一分块无论从哪条路召回都累加到同一项，且最终只保留一条。
    保留的那条取**融合分最高**的副本，metadata 取各路并集。
    """
    scores: dict[str, float] = {}
    best: dict[str, Content] = {}
    occurrences: dict[str, list[Content]] = {}

    for ranked in ranked_lists:
        for i, content in enumerate(ranked):
            key = segment_key(content)
            scores[key] = scores.get(key, 0.0) + 1.0 / (RRF_K + i + 1)
            occurrences.setdefault(key, []).append(content)
            existing = best.get(key)
            if existing is None or len(content.metadata) > len(existing.metadata):
                best[key] = content

    keys = sorted(scores.keys(), key=lambda k: scores[k], reverse=True)

    fused: list[Content] = []
    for key in keys:
        content = best[key]
        metadata = dict(content.metadata)
        # 把两路各自独有的 metadata 合并进来（docKey/title 等来自 BM25 路，
        # 向量路的来源元数据来自 RedisJSON），避免任一路的独有信息在融合时丢失
        for other in occurrences.get(key, []):
            for k, v in other.metadata.items():
                metadata.setdefault(k, v)
        fused.append(
            Content(
                text=content.text,
                metadata=metadata,
                score=scores[key],
            )
        )
    return fused


def dedup_by_segment(contents: list[Content]) -> dict[str, Content]:
    """把多路召回结果按分块标识去重合并（保留首次出现的位置）。

    供评测与调试使用：同一分块可能被两路都召回，统计时需按分块去重。
    """
    result: dict[str, Content] = {}
    for content in contents:
        result.setdefault(segment_key(content), content)
    return result


def segment_key(content: Content) -> str:
    """分块唯一标识。

    优先用 docKey + 正文（同一文档不同分块正文不同），
    退化为正文本身——向量路的分块带完整 metadata，BM25 路的也带 docKey。
    """
    doc_key = content.metadata.get("docKey", "")
    return f"{doc_key}|{content.text}"


def _sigmoid(x: float) -> float:
    """logistic 函数：把无界 logit 映射到 0~1。"""
    return 1.0 / (1.0 + math.exp(-x))


def normalize_scores(contents: list[Content]) -> list[Content]:
    """统一对外分数语义，保证「score ∈ [0,1] 且与返回顺序单调一致」。

    两条路径：

    - **精排成功**：score 已是 sigmoid(logit)。logit 降序 ⇒ sigmoid 降序，
      与排序天然一致，原样返回。
    - **精排降级**（模型缺失 / 推理失败 / 未启用）：此时排序依据是 RRF 融合名次，
      而各候选携带的 score 来源不一——向量路候选有余弦相似度，
      **BM25 独有候选没有 score（0）**，对外会显示成 0。
      故按名次重写为单调分，消除量纲混杂。
    """
    if not contents:
        return contents
    reranked = all(c.reranked_score is not None for c in contents)
    if reranked:
        return contents
    n = len(contents)
    normalized: list[Content] = []
    for i, c in enumerate(contents):
        # 第 1 名得 1.0，最后一名得 0.0；单条时给 1.0
        # 注意分母是 (n - 1) 而非 n：分子用 (n - 1 - i) 才能让首尾正好落在 1.0 / 0.0
        rank_score = 1.0 if n == 1 else (n - 1 - i) / (n - 1)
        normalized.append(
            Content(
                text=c.text,
                metadata=dict(c.metadata),
                score=rank_score,
                reranked_score=c.reranked_score,
            )
        )
    return normalized


def _truncate(candidates: list[Content], top_k: int) -> list[Content]:
    """按原顺序截断到 top-K。"""
    return candidates[:top_k] if len(candidates) > top_k else list(candidates)


__all__ = [
    "Content",
    "HybridRetriever",
    "RRF_K",
    "dedup_by_segment",
    "fuse_by_segment",
    "normalize_scores",
    "segment_key",
]
