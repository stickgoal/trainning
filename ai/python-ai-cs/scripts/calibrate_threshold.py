"""无答案判定阈值标定脚本。

**为什么需要这个脚本**：``rag.hybrid.no_answer_threshold`` 依赖精排分数的绝对分布，
而该分布**随语料变化**——照搬别的项目的阈值会误杀「确实有答案」的问题
（Java 版用 -1.5 是基于它自己的 12 份文档 / 233 分块标定的）。

本脚本用当前知识库的实际分块，对：

- **in-domain** 用例（评测集里的问题，知识库有答案）→ 正确答案的最高精排分；
- **out-domain** 用例（知识库外的问题，知识库无答案）→ 无关候选的最高精排分；

做一次全量打分，然后扫描阈值，输出「误杀 / 漏判 / 总错误」表，给出最优阈值。

用法：

    python scripts/calibrate_threshold.py

输出会直接给出建议值，写回 ``src/core/config.py`` 的 ``no_answer_threshold``。
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from src.core.config import settings  # noqa: E402
from src.core.container import get_container  # noqa: E402

# 知识库外的问题（知识库确实没有答案）——用于测「漏判」
OUT_OF_DOMAIN_QUESTIONS = [
    "今天天气怎么样",
    "帮我写一首诗",
    "推荐一部电影",
    "明天有什么安排",
    "附近有什么好吃的",
    "怎么申请护照",
]


def _load_chunks(container) -> list[str]:
    """从向量库取出全部分块正文（作为打分的候选集）。"""
    client = container.vector_store.client
    keys: list[bytes] = []
    cursor = 0
    while True:
        cursor, found = client.scan(
            cursor=cursor, match=settings.redis.prefix + "*", count=500
        )
        keys.extend(found)
        if cursor == 0:
            break

    texts: list[str] = []
    for key in sorted(keys):
        raw = client.execute_command("JSON.GET", key, "$")
        if not raw:
            continue
        documents = json.loads(raw)
        if documents and isinstance(documents[0], dict):
            text = documents[0].get("text")
            if text:
                texts.append(text)
    return texts


def main() -> None:
    """执行标定。"""
    container = get_container()
    container.start()

    model = container.scoring_provider.get()
    if model is None:
        print("精排模型不可用，无法标定（请检查 RAG_RERANK_MODEL_PATH / RAG_RERANK_TOKENIZER_PATH）")
        sys.exit(1)

    chunks = _load_chunks(container)
    if not chunks:
        print("向量库为空，无法标定（请先执行知识库重建）")
        sys.exit(1)
    print(f"候选分块数: {len(chunks)}\n")

    # ---------- in-domain ----------
    cases_path = settings.eval_cases_path()
    in_domain: list[tuple[str, float]] = []
    if cases_path.exists():
        raw = json.loads(cases_path.read_text(encoding="utf-8"))
        for case in raw:
            scores = model.score_all(chunks, case["question"])
            in_domain.append((case["id"], max(scores)))
    else:
        print(f"评测集不存在: {cases_path}")

    # ---------- out-of-domain ----------
    out_domain: list[tuple[str, float]] = []
    for question in OUT_OF_DOMAIN_QUESTIONS:
        scores = model.score_all(chunks, question)
        out_domain.append((question, max(scores)))

    print("=" * 72)
    print("in-domain（知识库有答案）—— 正确答案的最高精排分")
    print("=" * 72)
    for case_id, best in in_domain:
        print(f"  {case_id:6} {best:9.3f}")

    print()
    print("=" * 72)
    print("out-of-domain（知识库无答案）—— 无关候选的最高精排分")
    print("=" * 72)
    for question, best in out_domain:
        print(f"  {question[:28]:30} {best:9.3f}")

    if not in_domain or not out_domain:
        sys.exit(1)

    in_values = [v for _, v in in_domain]
    out_values = [v for _, v in out_domain]
    print()
    print(f"in-domain  范围: [{min(in_values):.3f}, {max(in_values):.3f}]")
    print(f"out-domain 范围: [{min(out_values):.3f}, {max(out_values):.3f}]")
    print()

    print("=" * 72)
    print("阈值扫描（误杀 in = 有答案却被拒答；漏判 out = 无答案却放行）")
    print("=" * 72)
    print(f"  {'阈值':>8}  {'误杀 in':>12}  {'漏判 out':>12}  {'总错误':>8}")
    best_threshold, best_errors = settings.no_answer_threshold, 10**9
    for threshold in [x / 2 for x in range(-20, 2)]:
        false_kill = sum(1 for v in in_values if v < threshold)
        false_pass = sum(1 for v in out_values if v >= threshold)
        total = false_kill + false_pass
        marker = ""
        if total < best_errors:
            best_errors = total
            best_threshold = threshold
            marker = "  ← 当前最优"
        print(
            f"  {threshold:8.1f}  {false_kill:6}/{len(in_values):<5} "
            f"{false_pass:6}/{len(out_values):<5}  {total:8}{marker}"
        )

    print()
    print(f"建议阈值: {best_threshold}（总错误 {best_errors}）")
    print(f"当前配置: {settings.no_answer_threshold}")
    if best_threshold != settings.no_answer_threshold:
        print(
            f"\n⚠️  建议把 src/core/config.py 的 no_answer_threshold 改为 {best_threshold}"
        )


if __name__ == "__main__":
    main()
