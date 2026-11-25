#!/usr/bin/env python3
"""读销售 CSV，按产品（或地区）聚合，输出 JSON 报表。

对应章节：第一章 1.9 节 · 案例二（数据聚合）

用法:
    python 02_csv_report.py sales.csv -o report.json --top 3
    python 02_csv_report.py sales.csv --group-by region

只用标准库，零依赖。
"""
from __future__ import annotations

import argparse
import csv
import json
import logging
import sys
from collections import defaultdict
from pathlib import Path

logger = logging.getLogger("csv_report")


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="销售报表生成器")
    parser.add_argument("input", type=Path, help="输入 CSV")
    parser.add_argument("-o", "--output", type=Path, default=Path("report.json"))
    parser.add_argument("--top", type=int, default=0, help="只输出前 N 名（0 = 全部）")
    parser.add_argument("--group-by", default="product", choices=["product", "region"])
    return parser.parse_args(argv)


def read_rows(path: Path) -> list[dict]:
    """读 CSV，返回 dict 列表。"""
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def aggregate(rows: list[dict], key: str) -> dict[str, dict]:
    """按 key 列聚合金额与订单数。"""
    stats: dict[str, dict] = defaultdict(lambda: {"total": 0.0, "orders": 0})

    for row in rows:
        name = row[key]
        stats[name]["total"] += float(row["amount"])
        stats[name]["orders"] += 1

    ordered = sorted(stats.items(), key=lambda kv: kv[1]["total"], reverse=True)
    return {name: v for name, v in ordered}


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")

    if not args.input.is_file():
        logger.error("输入文件不存在: %s", args.input)
        return 2

    rows = read_rows(args.input)
    if not rows:
        logger.warning("CSV 没有数据行")
        return 1

    stats = aggregate(rows, args.group_by)
    ranked = list(stats.items())
    if args.top > 0:
        ranked = ranked[: args.top]

    report = {
        "source": args.input.name,
        "group_by": args.group_by,
        "row_count": len(rows),
        "grand_total": round(sum(r["total"] for r in stats.values()), 2),
        "items": [
            {"name": name, "total": round(v["total"], 2), "orders": v["orders"]}
            for name, v in ranked
        ],
    }

    args.output.write_text(
        json.dumps(report, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    logger.info("已写入 %s（%d 组）", args.output, len(ranked))

    print(f"\n{'项目':<10}{'总额':>12}{'订单数':>8}")
    for item in report["items"]:
        print(f"{item['name']:<10}{item['total']:>12,.2f}{item['orders']:>8}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
