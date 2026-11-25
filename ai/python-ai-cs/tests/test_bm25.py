"""BM25 查询串构造测试。

固化 Java 侧实测得出的 RediSearch 查询规则：

1. 查询串同样会走 Friso 分词，但分词后的多个词之间默认是 **AND 语义**——
   「重庆校区有哪几个方向」会被拆成 ``[重庆, 校区, 有, 哪, 几个, 方向]``
   并要求**全部命中**，而「有」「哪」「几个」这类虚词文档里根本没有 → 实测 total=0。
2. ``|`` 是 OR 语义——显式写成 OR 后同一查询 total 从 0 变为 38。
3. 查询语法特殊字符需转义，否则会被当作操作符。
4. 兜底查询把连续中文展开成**相邻二字组**，虚词型问题才有召回。
"""

from src.core.config import Bm25Settings, RedisSettings
from src.rag.bm25 import Bm25Retriever


def _retriever() -> Bm25Retriever:
    """构造不连 Redis 的 retriever（只测纯函数）。"""
    return Bm25Retriever(
        RedisSettings(host="localhost", port=6379),
        Bm25Settings(),
    )


def test_main_query_uses_or_semantics():
    """主查询用 ``|`` 连接（OR 语义），规避 AND 归零。"""
    r = _retriever()
    query = r.build_redis_query("重庆校区有哪几个方向")
    assert " | " in query
    assert "重庆校区" in query


def test_main_query_strips_punctuation():
    """主查询剥离中文标点与空白。"""
    r = _retriever()
    query = r.build_redis_query("学费多少钱？")
    assert "？" not in query
    assert "，" not in query


def test_empty_query_returns_wildcard():
    """空查询返回 ``*``（匹配全部）。"""
    r = _retriever()
    assert r.build_redis_query("   ") == "*"
    assert r.build_fallback_redis_query("  ，。 ") == "*"


def test_fallback_expands_cjk_into_bigrams():
    """兜底查询把连续中文展开成相邻二字组（虚词型问题的唯一出路）。"""
    r = _retriever()
    query = r.build_fallback_redis_query("退费政策")
    assert "退费政策" in query
    assert "退费" in query
    assert "费政" in query
    assert "政策" in query


def test_fallback_keeps_non_cjk_intact():
    """纯英文/数字片段不做切分（其分词结果稳定）。"""
    r = _retriever()
    query = r.build_fallback_redis_query("PBET11.0 Java")
    assert "PBET11.0" in query
    assert "Java" in query


def test_special_chars_escaped():
    """查询语法特殊字符需转义，否则被当作操作符。"""
    r = _retriever()
    query = r.build_redis_query("C++ 学费")
    assert "C++" not in query or "\\" in query


def test_fallback_differs_from_main_for_virtual_words():
    """带虚词的口语化问题，兜底查询应与主查询不同（这才有意义）。"""
    r = _retriever()
    main = r.build_redis_query("7天内能退钱吗")
    fallback = r.build_fallback_redis_query("7天内能退钱吗")
    assert main != fallback


def test_english_query_unchanged_between_modes():
    """纯英文查询两种模式一致（无需兜底）。"""
    r = _retriever()
    assert r.build_redis_query("Java") == r.build_fallback_redis_query("Java")
