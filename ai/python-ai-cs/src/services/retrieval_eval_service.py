"""检索评测服务。

用于量化检索策略改动的影响：同一份评测集分别跑 ``hybrid`` 与 ``vector``
两种模式，对比 hit@1 / hit@5 / MRR 与平均耗时。

**只跑检索不跑生成**，因此一轮约 2-3 分钟、**无 LLM 生成费用**。

**命中判定按 docKey 级**：同一文档的多个分块只算一次，取该文档首次出现的名次
（与用户实际感知一致——用户只关心「答案出自哪份政策」）。
"""

from __future__ import annotations

import json
import time

from src.api.schemas import (
    RetrievalEvalCase,
    RetrievalEvalCaseResult,
    RetrievalEvalReport,
)
from src.core.config import settings
from src.core.logging import get_logger
from src.rag.hybrid_retriever import Content, HybridRetriever, dedup_by_segment

logger = get_logger("service.eval")

MODE_HYBRID = "hybrid"
MODE_VECTOR = "vector"


class RetrievalEvalService:
    """检索评测服务。"""

    def __init__(self, retriever: HybridRetriever) -> None:
        self.retriever = retriever

    def run(
        self, mode: str = MODE_HYBRID, cases: list[RetrievalEvalCase] | None = None
    ) -> RetrievalEvalReport:
        """执行检索评测。"""
        if mode not in (MODE_HYBRID, MODE_VECTOR):
            raise ValueError(f"未知评测模式: {mode}（可选 {MODE_HYBRID}|{MODE_VECTOR}）")

        eval_cases = cases if cases else self.load_cases()
        if not eval_cases:
            raise ValueError("评测集为空")

        results: list[RetrievalEvalCaseResult] = []
        for case in eval_cases:
            results.append(self._eval_case(case))

        total = len(results)
        hit_at1_count = sum(1 for r in results if r.hitAt1)
        hit_at5_count = sum(1 for r in results if r.hitAt5)
        mrr = sum(r.reciprocalRank for r in results) / total if total else 0.0
        avg_latency = sum(r.latencyMs for r in results) // total if total else 0

        report = RetrievalEvalReport(
            mode=mode,
            total=total,
            hitAt1Count=hit_at1_count,
            hitAt5Count=hit_at5_count,
            hitAt1Rate=round(hit_at1_count / total, 4) if total else 0.0,
            hitAt5Rate=round(hit_at5_count / total, 4) if total else 0.0,
            mrr=round(mrr, 4),
            avgLatencyMs=avg_latency,
            results=results,
        )
        logger.info(
            "检索评测完成: mode=%s, hit@1=%d/%d (%.2f%%), hit@5=%d/%d (%.2f%%), MRR=%.4f, 平均 %d ms",
            mode,
            hit_at1_count,
            total,
            report.hitAt1Rate * 100,
            hit_at5_count,
            total,
            report.hitAt5Rate * 100,
            report.mrr,
            avg_latency,
        )
        return report

    def load_cases(self) -> list[RetrievalEvalCase]:
        """从评测集文件读取用例。"""
        path = settings.eval_cases_path()
        if not path.exists():
            raise ValueError(f"评测集文件不存在: {path}")
        raw = json.loads(path.read_text(encoding="utf-8"))
        if isinstance(raw, dict):
            raw = raw.get("cases", [])
        return [RetrievalEvalCase(**item) for item in raw]

    def _eval_case(self, case: RetrievalEvalCase) -> RetrievalEvalCaseResult:
        """单条用例评估。"""
        start = time.time()
        contents = self._retrieve(case.question)
        latency = int((time.time() - start) * 1000)

        # 按分块去重（同文档多分块只算一次，取首次出现的名次）
        deduped = list(dedup_by_segment(contents).values())
        top_doc_keys = [c.metadata.get("docKey", "") for c in deduped]

        accepted = case.accepted_doc_keys()
        rank: int | None = None
        for i, doc_key in enumerate(top_doc_keys, start=1):
            if doc_key in accepted:
                rank = i
                break

        return RetrievalEvalCaseResult(
            id=case.id,
            question=case.question,
            expectedDocKey=case.expectedDocKey,
            rank=rank,
            hitAt1=rank == 1,
            hitAt5=rank is not None and rank <= 5,
            reciprocalRank=round(1.0 / rank, 4) if rank else 0.0,
            latencyMs=latency,
            topDocKeys=top_doc_keys[:10],
        )

    def _retrieve(self, question: str) -> list[Content]:
        """按评测模式执行检索。"""
        if settings.hybrid.enabled:
            return self.retriever.retrieve(question)
        # vector 模式：临时关闭混合检索，走单一向量召回
        original = self.retriever.config.enabled
        try:
            self.retriever.config.enabled = False
            return self.retriever.retrieve(question)
        finally:
            self.retriever.config.enabled = original


__all__ = ["MODE_HYBRID", "MODE_VECTOR", "RetrievalEvalService"]
