"""混合检索核心逻辑测试。

重点固化 Java 侧踩过的三个坑：

1. **BM25 静默失效**：``ON JSON`` 索引下若不显式 RETURN JSONPath，
   取字段恒为 null → BM25 路召回 0 条，表现为「只有向量路在干活」，
   从日志上看与「索引没建」完全一样，极难定位。
2. **跨路去重必须用业务键**：框架的 ``ReciprocalRankFuser`` 用
   ``Map<Content, Double>`` 聚合，依赖 ``Content`` 的 equals/hashCode——
   而它**包含 metadata**，于是向量路与 BM25 路召回的同一分块被当成两条：
   RRF 分数被拆散 + 精排槽位被副本占用。
3. **cross-encoder 分数没有绝对意义**：只能用相对阈值（最佳分 - gap），
   按 0 作绝对阈值会把正确结果全滤掉、检索返回空。
"""

from src.rag.hybrid_retriever import (
    Content,
    dedup_by_segment,
    fuse_by_segment,
    normalize_scores,
    segment_key,
)


# ---------- 坑 2：跨路去重 ----------

def test_same_segment_from_two_routes_fused_into_one():
    """同一分块被两路召回时，只保留一条（不占两个精排槽位）。"""
    vector_route = [
        Content(text="分块A", metadata={"docKey": "d1", "SCORE": "0.9"}),
        Content(text="分块B", metadata={"docKey": "d1", "SCORE": "0.8"}),
    ]
    bm25_route = [
        Content(text="分块A", metadata={"docKey": "d1"}),
        Content(text="分块C", metadata={"docKey": "d2"}),
    ]

    fused = fuse_by_segment([vector_route, bm25_route])

    assert len(fused) == 3
    keys = [segment_key(c) for c in fused]
    assert len(keys) == len(set(keys)), "同一分块不应出现两次"


def test_rrf_score_accumulates_across_routes():
    """两路都命中的分块，RRF 分数应**累加**（而不是被拆散到两个副本）。"""
    both = [
        Content(text="分块A", metadata={"docKey": "d1"}),
    ]
    fused = fuse_by_segment([both, both])

    assert len(fused) == 1
    # 1/(60+1) + 1/(60+1) = 2/61
    assert abs(fused[0].score - 2 / 61) < 1e-9


def test_fusion_merges_metadata_from_both_routes():
    """融合后保留两路各自独有的 metadata（向量路的来源信息 + BM25 路的字段）。"""
    vector_route = [Content(text="分块A", metadata={"docKey": "d1", "title": "标题"})]
    bm25_route = [Content(text="分块A", metadata={"docKey": "d1", "category": "课程"})]

    fused = fuse_by_segment([vector_route, bm25_route])

    assert len(fused) == 1
    assert fused[0].metadata.get("title") == "标题"
    assert fused[0].metadata.get("category") == "课程"


def test_segment_key_distinguishes_different_chunks():
    """不同文档的相同正文不应被误判为同一分块。"""
    a = Content(text="同样的正文", metadata={"docKey": "d1"})
    b = Content(text="同样的正文", metadata={"docKey": "d2"})
    assert segment_key(a) != segment_key(b)


def test_dedup_keeps_first_occurrence_order():
    """去重保留首次出现的位置。"""
    contents = [
        Content(text="A", metadata={"docKey": "d"}),
        Content(text="B", metadata={"docKey": "d"}),
        Content(text="A", metadata={"docKey": "d"}),
    ]
    deduped = dedup_by_segment(contents)
    assert list(deduped.keys()) == ["d|A", "d|B"]


# ---------- 坑 3：分数语义 ----------

def test_normalize_scores_monotonic_when_rerank_degraded():
    """精排降级时按名次重写分数，保证与顺序单调一致且落在 [0,1]。"""
    contents = [
        Content(text="A", metadata={}, score=0.9),
        Content(text="B", metadata={}, score=0.0),  # BM25 独有候选没有 score
        Content(text="C", metadata={}, score=0.0),
    ]
    normalized = normalize_scores(contents)

    scores = [c.score for c in normalized]
    assert scores == [1.0, 0.5, 0.0]
    assert all(0.0 <= s <= 1.0 for s in scores)


def test_normalize_scores_single_item_gets_one():
    """单条结果得 1.0（不是除零）。"""
    normalized = normalize_scores([Content(text="A", metadata={})])
    assert normalized[0].score == 1.0


def test_normalize_scores_keeps_reranked_scores():
    """精排成功时原样返回（score 已是 sigmoid(logit)）。"""
    contents = [
        Content(text="A", metadata={}, score=0.9, reranked_score=2.2),
        Content(text="B", metadata={}, score=0.1, reranked_score=-2.2),
    ]
    normalized = normalize_scores(contents)
    assert [c.score for c in normalized] == [0.9, 0.1]


def test_empty_contents_normalize_safe():
    """空列表不报错。"""
    assert normalize_scores([]) == []


# ---------- RRF 常量 ----------

def test_rrf_constant_is_60():
    """RRF 常数 k=60（与主流实现一致）。"""
    from src.rag.hybrid_retriever import RRF_K

    assert RRF_K == 60
