#!/usr/bin/env node
/**
 * text_stats.js — 统计文本文件的行数、单词数、字符数、字节数（wc 风格输出）。
 *
 * 用法: node text_stats.js <文件路径>
 *
 * 口径（与 multi-lang-scripts 技能中其他语言版本保持一致）:
 * - 行数   = 换行符个数; 文件非空且末字符不是换行符时, 末行 +1
 * - 单词数 = 连续非空白字符为 1 个单词
 * - 字符数 = Unicode 字符个数（含换行符）
 * - 字节数 = 文件的总字节数
 */
'use strict';

const fs = require('fs');

const file = process.argv[2];
if (!file || process.argv.length !== 3) {
    console.error('用法: node text_stats.js <文件路径>');
    process.exit(1);
}

let data;
try {
    data = fs.readFileSync(file);
} catch (e) {
    console.error(`错误: 无法读取文件 ${file}: ${e.message}`);
    process.exit(1);
}

const text = data.toString('utf8');

const newlines = (text.match(/\n/g) || []).length;
const lines = (text.length > 0 && !text.endsWith('\n')) ? newlines + 1 : newlines;
const words = text.split(/\s+/).filter(w => w.length > 0).length;
const chars = [...text].length;
const bytes = data.length;

console.log(
    String(lines).padStart(7) + ' ' +
    String(words).padStart(7) + ' ' +
    String(chars).padStart(7) + ' ' +
    String(bytes).padStart(7) + ' ' +
    file
);
