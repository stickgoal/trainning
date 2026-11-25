---
name: multi-lang-scripts
description: 多语言脚本工具集（Python / Java / Shell / Node.js 四种等价实现）。当需要演示 Agent Skill 如何捆绑可执行脚本，或需要统计某个文本文件的行数、单词数、字符数、字节数时，读取本技能，再按运行环境选择合适语言版本的脚本执行。
---

# 多语言脚本工具集（Multi-lang Scripts）

演示 Agent Skill 的第三种组成：除 SKILL.md 外，在 `scripts/` 目录捆绑多种语言的可执行脚本。四个脚本功能完全等价（wc 风格文本统计），按运行环境任选其一执行，输出口径一致。

## 1. 目录结构

```
multi-lang-scripts/
├── SKILL.md              # 本文件：技能说明 + 使用规则
└── scripts/
    ├── text_stats.py     # Python 3 实现
    ├── TextStats.java    # Java 实现（JDK 11+ 支持单文件源码直接运行）
    ├── text_stats.sh     # Shell（bash）实现
    └── text_stats.js     # Node.js 实现
```

## 2. 功能定义（四种语言口径一致）

`text_stats` 统计一个文本文件，输出：行数、单词数、字符数、字节数、文件名。

- 行数：换行符个数；文件非空且最后一个字符不是换行符时，末行额外 +1
- 单词数：连续非空白字符计为 1 个单词
- 字符数：Unicode 字符个数（含换行符）
- 字节数：文件的总字节数

## 3. 选择与执行

按当前环境可用的运行时选择对应版本：

| 环境可用运行时 | 执行命令 |
| --- | --- |
| Python 3 | `python3 scripts/text_stats.py <文件路径>` |
| JDK 11+ | `java scripts/TextStats.java <文件路径>` |
| bash | `bash scripts/text_stats.sh <文件路径>` |
| Node.js | `node scripts/text_stats.js <文件路径>` |

执行规则：

1. 只运行其中一个版本，不要重复运行多个版本。
2. 将脚本输出的统计结果原样呈现给用户，不要自行换算或修饰数字。
3. 文件不存在或读取失败时，把脚本的错误信息如实告知用户。
4. Windows 环境优先使用 Python 或 Node.js 版本；Shell 版本需要 bash（如 Git Bash）。
5. 路径含空格时，用引号包裹文件路径参数。

## 4. 输出格式示例

```
     行数      单词数     字符数     字节数      文件名
```

实际执行 `python3 scripts/text_stats.py README.md` 会得到类似下面的一行结果（数值仅为格式演示）：

```
     92    892   5312   15328 README.md
```
