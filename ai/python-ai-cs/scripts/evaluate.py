"""检索评测脚本（脱离服务运行）。

跑全量评测集，输出 hit@1 / hit@5 / MRR 与平均耗时，并可与上次结果对比。

用法：

    python scripts/evaluate.py                 # 跑 hybrid 模式
    python scripts/evaluate.py --mode vector   # 跑单一向量召回基线
    python scripts/evaluate.py --verbose       # 打印每条用例明细
    python scripts/evaluate.py --no-expansion  # 关闭查询扩展（消融实验用）

⚠️ **消融实验必须关掉查询扩展**：查询扩展调 LLM 改写检索式，**每次采样不同**——
同一配置连跑两次 hit@1 会相差 2 条用例。在这种噪声上比较分块策略没有意义。
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from src.core.config import settings  # noqa: E402
from src.core.container import get_container  # noqa: E402
from src.services.retrieval_eval_service import MODE_HYBRID, MODE_VECTOR  # noqa: E402

BASELINE_PATH = ROOT / "docs" / "eval" / "report.json"


def _run(mode: str, verbose: bool) -> dict:
    """执行评测并返回报告。"""
    container = get_container()
    container.start()

    from src.services.retrieval_eval_service import RetrievalEvalService

    service = RetrievalEvalService(container.retriever)
    start = time.time()
    report = service.run(mode)
    elapsed = int((time.time() - start) * 1000)

    print("=" * 68)
    print(f"python-ai-cs 检索评测报告（mode={mode}）")
    print("=" * 68)
    for item in report.results:
        mark = "OK  " if item.hitAt5 else "MISS"
        if verbose or not item.hitAt5:
            print(
                f"  [{mark}] {item.id or '-':5} rank={str(item.rank):>4} "
                f"rr={item.reciprocalRank:.3f} {item.latencyMs:>5}ms  {item.question}"
            )
    print("-" * 68)
    print(f"hit@1       : {report.hitAt1Count}/{report.total} = {report.hitAt1Rate * 100:.2f}%")
    print(f"hit@5       : {report.hitAt5Count}/{report.total} = {report.hitAt5Rate * 100:.2f}%")
    print(f"MRR         : {report.mrr}")
    print(f"平均耗时    : {report.avgLatencyMs} ms（整轮 {elapsed} ms）")
    print(f"候选池大小  : vector_top_k={settings.hybrid.vector_top_k}, "
          f"bm25_top_k={settings.hybrid.bm25_top_k}, "
          f"rerank_limit={settings.hybrid.rerank_candidate_limit}")
    print(f"无答案阈值  : {settings.hybrid.no_answer_threshold}")

    baseline = None
    if BASELINE_PATH.exists():
        baseline = json.loads(BASELINE_PATH.read_text(encoding="utf-8"))
        print("-" * 68)
        print("对比基线（↑ 提升 / ↓ 下降 / → 持平）:")
        for key, label in (
            ("hitAt1Rate", "hit@1"),
            ("hitAt5Rate", "hit@5"),
            ("mrr", "MRR"),
        ):
            old = baseline.get(key, 0)
            new = getattr(report, key)
            diff = new - old
            arrow = "↑" if diff > 0.0001 else ("↓" if diff < -0.0001 else "→")
            print(f"  {label:<10} {old:.4f} → {new:.4f}  {arrow}")

    BASELINE_PATH.write_text(
        json.dumps(
            {
                "mode": mode,
                "total": report.total,
                "hitAt1Rate": report.hitAt1Rate,
                "hitAt5Rate": report.hitAt5Rate,
                "mrr": report.mrr,
                "avgLatencyMs": report.avgLatencyMs,
                "noAnswerThreshold": settings.hybrid.no_answer_threshold,
            },
            ensure_ascii=False,
            indent=2,
        ),
        encoding="utf-8",
    )
    print("=" * 68)
    print(f"报告已保存: {BASELINE_PATH}")
    return report.model_dump()


def main() -> None:
    """命令行入口。"""
    parser = argparse.ArgumentParser(description="python-ai-cs 检索评测")
    parser.add_argument("--mode", default=MODE_HYBRID, choices=[MODE_HYBRID, MODE_VECTOR])
    parser.add_argument("--verbose", action="store_true", help="打印每条用例明细")
    parser.add_argument(
        "--no-expansion",
        action="store_true",
        help="关闭查询扩展（消融实验用，消除 LLM 采样噪声）",
    )
    args = parser.parse_args()

    if args.no_expansion:
        settings.hybrid.query_expansion_count = 1
        print("⚠️  已关闭查询扩展（消融模式）—— 检索结果可复现\n")

    _run(args.mode, args.verbose)


if __name__ == "__main__":
    main()
