#!/usr/bin/env python3
"""将 JSON 格式的记录列表导出为 CSV 文件。"""

import argparse
import csv
import json
import sys
from pathlib import Path


def export(data_json: str, output_path: str) -> str:
    # 解析 JSON
    try:
        records = json.loads(data_json)
    except json.JSONDecodeError as e:
        raise ValueError(f"数据不是合法的 JSON：{e}")

    if not isinstance(records, list):
        raise ValueError("数据必须是数组（列表）形式，每个元素代表一行记录。")
    if not records:
        raise ValueError("数据为空，没有可导出的记录。")
    if not all(isinstance(r, dict) for r in records):
        raise ValueError("数组中的每个元素都必须是对象（键值对）。")

    # 收集所有出现过的字段名，保持首次出现的顺序
    fieldnames = []
    for rec in records:
        for key in rec.keys():
            if key not in fieldnames:
                fieldnames.append(key)

    # 写出 CSV
    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)

    with open(out, "w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for rec in records:
            # 缺失字段自动留空
            writer.writerow({k: rec.get(k, "") for k in fieldnames})

    return f"已导出 {len(records)} 行记录到：{out.resolve()}"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="将 JSON 记录列表导出为 CSV")
    parser.add_argument("--data", required=True, help="JSON 格式的记录列表")
    parser.add_argument("--output", default="export.csv", help="输出 CSV 文件路径")
    args = parser.parse_args()

    try:
        msg = export(args.data, args.output)
        print(msg)
    except Exception as e:
        print(f"导出失败：{e}", file=sys.stderr)
        sys.exit(1)