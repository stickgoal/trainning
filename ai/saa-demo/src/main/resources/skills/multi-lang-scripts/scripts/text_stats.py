#!/usr/bin/env python3
"""text_stats.py — 统计文本文件的行数、单词数、字符数、字节数（wc 风格输出）。

用法: python3 text_stats.py <文件路径>

口径（与 multi-lang-scripts 技能中其他语言版本保持一致）:
- 行数   = 换行符个数; 文件非空且末字符不是换行符时, 末行 +1
- 单词数 = 连续非空白字符为 1 个单词
- 字符数 = Unicode 字符个数（含换行符）
- 字节数 = 文件的总字节数
"""
import sys


def count_lines(text: str) -> int:
    lines = text.count("\n")
    if text and not text.endswith("\n"):
        lines += 1
    return lines


def main() -> int:
    if len(sys.argv) != 2:
        print(f"用法: {sys.argv[0]} <文件路径>", file=sys.stderr)
        return 1

    path = sys.argv[1]
    try:
        with open(path, "rb") as f:
            data = f.read()
    except OSError as e:
        print(f"错误: 无法读取文件 {path}: {e}", file=sys.stderr)
        return 1

    text = data.decode("utf-8", errors="replace")
    lines = count_lines(text)
    words = len(text.split())
    chars = len(text)
    byte_count = len(data)
    print(f"{lines:>7} {words:>7} {chars:>7} {byte_count:>7} {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
