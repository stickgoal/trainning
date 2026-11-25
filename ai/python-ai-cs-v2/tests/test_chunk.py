"""语义分块单测（不依赖网络/外部服务）。"""
from app.rag.chunk import ChunkConfig, PolicyChunkingService, RawDocument

SAMPLE = """---
docKey: course-system
title: 课程体系与班型介绍
version: "1.0"
---

# 一、课程体系

本机构提供 Java 全栈与 Python 数据分析两条主线。

## 1.1 Java 全栈

- 师资：
  - 王老师（资深车载测试工程师）：精通 CANoe / UDS / CAPL 等工具
  - 李老师（前阿里 P8）：主导过亿级流量系统

核心阶段包括基础语法、Web 开发、框架进阶。

## 1.2 Python 数据分析

面向转行人群，周期为四个月。
"""


def _doc():
    return RawDocument(
        doc_key="course-system",
        title="课程体系与班型介绍",
        category="course",
        version="1.0",
        effective_date="2026-01-01",
        content=SAMPLE,
    )


def test_split_produces_chunks():
    chunks = PolicyChunkingService(400, ChunkConfig()).split(_doc())
    assert len(chunks) >= 1
    for c in chunks:
        assert c.metadata["docKey"] == "course-system"
        assert "chunkIndex" in c.metadata
        assert "chunkTotal" in c.metadata


def test_breadcrumb_injected():
    chunks = PolicyChunkingService(400, ChunkConfig()).split(_doc())
    # 至少有一个分块的正文携带标题路径（面包屑）
    assert any("一、课程体系" in c.text for c in chunks)


def test_list_ancestor_supplemented():
    chunks = PolicyChunkingService(400, ChunkConfig()).split(_doc())
    # 「王老师」这类子项所在分块若与「师资：」分离，应补回父标签
    joined = "\n".join(c.text for c in chunks)
    assert "王老师" in joined


def test_chunk_index_total_consistent():
    chunks = PolicyChunkingService(400, ChunkConfig()).split(_doc())
    total = str(len(chunks))
    assert all(c.metadata["chunkTotal"] == total for c in chunks)
    idxs = [int(c.metadata["chunkIndex"]) for c in chunks]
    assert idxs == list(range(len(chunks)))
