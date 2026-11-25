from __future__ import annotations

import argparse
import logging
import re
import sys
from collections import Counter
from pathlib import Path


logger = logging.getLogger("wordcount")

def parse_args(argv:list[str]|None = None)-> argparse.Namespace:
    parser = argparse.ArgumentParser(description="统计文本文件中单词的数量")
    parser.add_argument("file",type=Path,help="要统计的文本文件路径")
    return parser.parse_args(argv)

def count(text:str)->Counter[str]:
    """统计文本中单词的数量"""
    words = re.findall(r"\w+",text)
    return Counter(words)

def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(level=logging.DEBUG
                        ,format="%(asctime)s - %(levelname)s - %(message)s")
    logger.info(f"待统计的文件：{args.file}")
    if not args.file.is_file():
        logger.error(f"文件不存在：{args.file}")
        return 2

    text = args.file.read_text(encoding="utf-8")
    logger.debug(f"文件内容：{text}")
    counter= count(text)
    logger.info(f"单词数量：{sum(counter.values())},去重后为：{len(counter)}")
    logger.info(f"高频词汇：")
    for word,freq in counter.most_common(3):
        bar = "#" * min(freq,30) # 重复N次，N是freq和30之间较小的值
        print(f"{word:>10}:{freq:<3} {bar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
