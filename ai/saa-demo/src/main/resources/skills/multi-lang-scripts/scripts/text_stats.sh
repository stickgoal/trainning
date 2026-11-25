#!/usr/bin/env bash
# text_stats.sh — 统计文本文件的行数、单词数、字符数、字节数（wc 风格输出）。
#
# 用法: bash text_stats.sh <文件路径>
#
# 口径（与 multi-lang-scripts 技能中其他语言版本保持一致）:
# - 行数   = 换行符个数; 文件非空且末字符不是换行符时, 末行 +1
# - 单词数 = 连续非空白字符为 1 个单词
# - 字符数 = Unicode 字符个数（含换行符, 需 UTF-8 locale, 否则退化为字节数）
# - 字节数 = 文件的总字节数
set -euo pipefail

if [ "$#" -ne 1 ]; then
    echo "用法: $0 <文件路径>" >&2
    exit 1
fi

file="$1"
if [ ! -f "$file" ]; then
    echo "错误: 文件不存在或不可读: $file" >&2
    exit 1
fi

bytes=$(wc -c < "$file" | tr -d ' ')
words=$(wc -w < "$file" | tr -d ' ')
newlines=$(tr -cd '\n' < "$file" | wc -c | tr -d ' ')

lines=$newlines
# 文件非空且最后一个字符不是换行符时，末行也要计入
# （命令替换会吃掉末尾换行符，非空即代表末字符不是换行符）
if [ "$bytes" -gt 0 ] && [ -n "$(tail -c 1 "$file")" ]; then
    lines=$((lines + 1))
fi

chars=$(LC_ALL=C.UTF-8 wc -m < "$file" | tr -d ' ')

printf '%7s %7s %7s %7s %s\n' "$lines" "$words" "$chars" "$bytes" "$file"
