#!/usr/bin/env python3
"""统计文本文件的词频，输出出现最多的 N 个词。

对应章节：第一章 1.9 节 · 案例一（最小可用脚本）

用法:
    python 01_wordcount.py README.md
    python 01_wordcount.py README.md -n 5 --ignore-case

只用标准库，零依赖。
"""
from __future__ import annotations

import argparse
import logging
import re
import sys
from collections import Counter
from pathlib import Path

logger = logging.getLogger("wordcount")

WORD_RE = re.compile(r"[A-Za-z']+")          # 只认英文单词；中文分词需要额外库


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="统计文本词频")
    parser.add_argument("path", type=Path, help="待统计的文本文件")
    parser.add_argument("-n", "--top", type=int, default=10, help="输出前几个（默认 10）")
    parser.add_argument("--ignore-case", action="store_true", help="忽略大小写")
    parser.add_argument("-v", "--verbose", action="store_true")
    return parser.parse_args(argv)


def count_words(text: str, ignore_case: bool = False) -> Counter[str]:
    """把文本切成词并计数。"""
    words = WORD_RE.findall(text)
    if ignore_case:
        words = [w.lower() for w in words]
    return Counter(words)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.WARNING,
        format="%(levelname)s: %(message)s",
    )

    if not args.path.is_file():
        logger.error("文件不存在: %s", args.path)
        return 2

    text = args.path.read_text(encoding="utf-8")
    counter = count_words(text, args.ignore_case)

    if not counter:
        print("没有找到任何单词")
        return 0

    total = sum(counter.values())
    print(f"{args.path.name}：共 {total} 个词，{len(counter)} 个不重复\n")

    for word, count in counter.most_common(args.top):
        bar = "#" * min(count, 40)
        print(f"{word:<12}{count:>5}  {bar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
