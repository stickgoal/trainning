#!/usr/bin/env python3
"""访问日志分析：状态码分布、Top 路径、慢请求、错误率门禁。

对应章节：第一章 1.9 节 · 案例三（正则 + 统计 + 退出码门禁）

用法:
    python 03_log_analyzer.py access.log --slow-ms 1000 --max-error-rate 0.05

退出码：0 = 错误率达标；1 = 超阈值或数据异常；2 = 参数/文件错误。
（可直接挂进 CI 或定时任务，靠退出码判断成败。）

只用标准库，零依赖。
"""
from __future__ import annotations

import argparse
import logging
import re
import sys
from collections import Counter
from pathlib import Path

logger = logging.getLogger("log_analyzer")

LOG_RE = re.compile(
    r'^(?P<ip>\S+) \S+ \S+ \[(?P<time>[^\]]+)\] '
    r'"(?P<method>[A-Z]+) (?P<path>\S+) [^"]*" '
    r"(?P<status>\d{3}) (?P<bytes>\d+) (?P<seconds>[\d.]+)$"
)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="访问日志分析")
    parser.add_argument("path", type=Path, help="日志文件")
    parser.add_argument("--top", type=int, default=5, help="Top 路径数量")
    parser.add_argument("--slow-ms", type=int, default=1000, help="慢请求阈值（毫秒）")
    parser.add_argument(
        "--max-error-rate",
        type=float,
        default=0.05,
        help="错误率上限，超过则退出码为 1（供 CI 门禁）",
    )
    parser.add_argument("-v", "--verbose", action="store_true")
    return parser.parse_args(argv)


def parse_lines(path: Path):
    """生成器：逐行解析，坏行跳过（大日志不占内存）。"""
    bad = 0
    with path.open(encoding="utf-8", errors="replace") as f:
        for lineno, line in enumerate(f, 1):
            m = LOG_RE.match(line)
            if m is None:
                bad += 1
                logger.debug("第 %d 行无法解析，已跳过", lineno)
                continue
            rec = m.groupdict()
            yield {
                "ip": rec["ip"],
                "path": rec["path"],
                "status": int(rec["status"]),
                "seconds": float(rec["seconds"]),
            }
    if bad:
        logger.warning("共跳过 %d 行无法解析的内容", bad)


def analyze(records: list[dict], slow_ms: int, top: int) -> dict:
    status_counter = Counter(r["status"] for r in records)
    path_counter = Counter(r["path"] for r in records)
    slow = [r for r in records if r["seconds"] * 1000 >= slow_ms]

    total = len(records)
    errors = sum(c for s, c in status_counter.items() if s >= 400)
    durations = sorted(r["seconds"] for r in records)

    return {
        "total": total,
        "status": status_counter,
        "top_paths": path_counter.most_common(top),
        "slow": sorted(slow, key=lambda r: r["seconds"], reverse=True)[:top],
        "error_rate": errors / total if total else 0.0,
        "p95_ms": durations[int(len(durations) * 0.95) - 1] * 1000 if durations else 0.0,
    }


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(levelname)s: %(message)s",
    )

    if not args.path.is_file():
        logger.error("日志文件不存在: %s", args.path)
        return 2

    records = list(parse_lines(args.path))
    if not records:
        logger.error("没有解析出任何有效记录")
        return 1

    r = analyze(records, args.slow_ms, args.top)

    print(f"\n总请求数: {r['total']}    P95 耗时: {r['p95_ms']:.0f} ms")
    print(f"错误率:   {r['error_rate']:.2%}\n")

    print("状态码分布:")
    for status, count in sorted(r["status"].items()):
        print(f"  {status}  {count:>6}  {count / r['total']:>6.1%}")

    print(f"\nTop {args.top} 路径:")
    for path, count in r["top_paths"]:
        print(f"  {count:>6}  {path}")

    if r["slow"]:
        print(f"\n慢请求（>= {args.slow_ms} ms）:")
        for rec in r["slow"]:
            print(f"  {rec['seconds'] * 1000:>8.0f} ms  {rec['status']}  {rec['path']}")

    if r["error_rate"] > args.max_error_rate:
        logger.error(
            "错误率 %.2f%% 超过阈值 %.2f%%", r["error_rate"] * 100, args.max_error_rate * 100
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
