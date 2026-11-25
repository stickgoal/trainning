#!/usr/bin/env python3
"""
    将CSV转换为json格式的内容

"""


import logging
import argparse
import csv
from collections import defaultdict 
from pathlib import Path
import json


logger = logging.getLogger("csv_convert")

def parse_args(argv:list[str]|None = None)-> argparse.Namespace:
    parser = argparse.ArgumentParser(description="将CSV转换为JSON格式的内容")
    parser.add_argument("file",type=Path,help="要转换的CSV文件路径")
    return parser.parse_args(argv)

def read_rows(file_path:Path)-> list[dict]:
    """将CSV内容转换为JSON格式的内容"""
    with open(file_path,'r',encoding='utf-8') as f:
        reader = csv.DictReader(f)
        return list(reader)
def stat_row(rows:list[dict])-> dict:
    """统计行数"""
    stat = defaultdict(lambda:{"total":0.0,"orders":0})
    for r in rows:
        product = r["product"]

        if stat[product]:
            stat[product]["total"] += float(r["amount"])
            stat[product]["orders"] += 1

    return stat

def main():
    logging.basicConfig(level=logging.INFO,format="%(asctime)s - %(levelname)s - %(message)s")
    args = parse_args()
    if not args.file.is_file():
        logger.error(f"文件不存在：{args.file}")
        return 2
    logger.info(f"开始将CSV {args.file}转换为JSON格式的内容")

    
    rows = read_rows(args.file)
    stat = sorted(stat_row(rows).items(), key=lambda x: x[1]["total"], reverse=True)
    print("统计结果(前三名）：")
    for product, data in stat[:3]:
        print(f"{product}: 总金额={data['total']}, 订单数={data['orders']}")    

    with open(Path("./output.json"), 'w', encoding='utf-8') as f:
        json.dump(rows, f, ensure_ascii=False, indent=2)
    logger.info(f"转换成功")

if __name__ == "__main__":
    main()