# 章节规划 · 30 页

> 培训讲义型 PPT：以内容呈现为核心，简约科技感配色，代码语法着色。
> 14 章结构：第 3 章「Agent Loop 核心循环」为新增主线章（2026-09），第 4 章起沿用原第 3-13 章内容顺延。
> 注：架构图页与合并播放版见 frontend/dist-slides/，总页数 43。

## Page 1: 封面
- **Page Type**: Cover
- **Page Title**: Python AI Agent 开发前沿技术快速扫盲
- **Content Structure**: 主标题 + 副标题（面向 Java 后端工程师的生态认知教程）+ 讲师/日期 + 共 43 页 · 覆盖 14 章 · 4 阶段

## Page 2: 课程定位
- **Page Type**: Content
- **Page Title**: 这门课是什么 / 不是什么
- **Content Structure**: 三栏：目标听众 / 不是（语法课·ML课·数学课）/ 是（生态认知教程）；底部关键提示

## Page 3: 章节地图
- **Page Type**: TOC
- **Page Title**: 四阶段 14 章 · 三大核心问题
- **Content Structure**: 四阶段卡片（各章列表）+ 三大核心问题（Q1→第1-2章 / Q2→第3-12章 / Q3→第13-14章）

## Page 4: 过渡 · 阶段 A
- **Page Type**: Transition
- **Page Title**: 阶段 A · 认知地基（第 1-2 章）

## Page 5: 第 1 章 · 为什么是 Python
- **Page Type**: Content
- **Page Title**: 为什么 AI 项目都用 Python
- **Content Structure**: 4 个原因 + 五层技术栈 + Java 类比表

## Page 6: 第 1 章 · 代码
- **Page Type**: Content
- **Page Title**: 8 行代码调通 LLM（Hello World）
- **Content Structure**: 左侧代码（语法着色）+ 右侧要点

## Page 7: 第 2 章 · 8 个术语
- **Page Type**: Content
- **Page Title**: 8 个核心术语 + Tool Calling 四步闭环
- **Content Structure**: 8 术语卡片 + Tool Calling 闭环（收尾桥接：第 3 章把这个闭环循环起来 → Agent Loop）

## Page 8: 第 2 章 · 代码
- **Page Type**: Content
- **Page Title**: Tool Calling 四步闭环
- **Content Structure**: 左侧代码（语法着色）+ 右侧四步说明

## Page 9: 第 3 章 · Agent Loop 核心循环（新增）
- **Page Type**: Content
- **Page Title**: Agent Loop：所有 Agent 共用的核心循环
- **Content Structure**: 四步循环图（Observe→Reason→Act→Observe + 循环回边与终止条件）+ 三问卡片（环里装什么 / 什么时候停 / 谁能打断）+ 锚点句"所有 Agent 都是这个环"

## Page 10: 第 3 章 · 代码（新增）
- **Page Type**: Content
- **Page Title**: Agent Loop 最小实现：循环 + 终止条件
- **Content Structure**: 左侧代码 examples/01_agent_loop.py（语法着色）+ 右侧要点（终止条件 / messages 持续追加 = Memory 雏形 / MAX_ITER 保险丝）

## Page 11: 过渡 · 阶段 B
- **Page Type**: Transition
- **Page Title**: 阶段 B · 核心组件（第 3-7 章）
- **Content Structure**: 5 张章节卡片：03 Agent Loop / 04 LangChain / 05 LangGraph / 06 RAG / 07 LlamaIndex

## Page 12: 第 4 章 · LangChain
- **Page Type**: Content
- **Page Title**: LangChain：组件化 + LCEL
- **Content Structure**: 解决什么 + 9 大组件 + LCEL 精髓

## Page 13: 第 4 章 · 代码
- **Page Type**: Content
- **Page Title**: LCEL 管道符 `|`
- **Content Structure**: 代码（语法着色）+ 要点

## Page 14: 第 5 章 · LangGraph
- **Page Type**: Content
- **Page Title**: LangGraph：为什么 Chain 不够
- **Content Structure**: 循环/状态/人工介入 + 4 原语；要点：LangGraph = 对第 3 章 Agent Loop 的显式建模（循环=Graph、条件=Conditional Edge、状态=State）

## Page 15: 第 5 章 · 代码
- **Page Type**: Content
- **Page Title**: StateGraph + 条件边 + 人工介入
- **Content Structure**: 代码（语法着色）+ 要点

## Page 16: 第 6 章 · RAG
- **Page Type**: Content
- **Page Title**: RAG 六步管线 + 多路召回
- **Content Structure**: 6 步管线 + 多路召回/Rerank

## Page 17: 第 6 章 · 代码
- **Page Type**: Content
- **Page Title**: RAG 管线代码
- **Content Structure**: 代码（语法着色）+ 防幻觉提示

## Page 18: 第 7 章 · LlamaIndex
- **Page Type**: Content
- **Page Title**: LlamaIndex 与 LangChain 的分工
- **Content Structure**: 分工 + 核心抽象 + 三种召回形态

## Page 19: 过渡 · 阶段 C
- **Page Type**: Transition
- **Page Title**: 阶段 C · 工程化（第 8-12 章）

## Page 20: 第 8 章 · MCP
- **Page Type**: Content
- **Page Title**: MCP：N×M → N+M
- **Content Structure**: 适配地狱 + 三件套

## Page 21: 第 8 章 · 代码
- **Page Type**: Content
- **Page Title**: @mcp.tool() 一行暴露工具
- **Content Structure**: 代码（语法着色）+ 要点

## Page 22: 第 9 章 · A2A
- **Page Type**: Content
- **Page Title**: A2A：多 Agent 协作三问题
- **Content Structure**: 三大问题 + 三种模式 + 微服务类比

## Page 23: 第 10 章 · Harness
- **Page Type**: Content
- **Page Title**: Harness：上生产的七子能力
- **Content Structure**: 7 子能力 + Claude Code 案例；收口：Agent Loop 是模式，Harness 是让这个环在生产里安全转起来的运行时

## Page 24: 第 11 章 · Skill
- **Page Type**: Content
- **Page Title**: Skill：把专家经验封装成能力
- **Content Structure**: 三层（Tool/Prompt/Skill）+ 对照

## Page 25: 第 12 章 · 框架选型
- **Page Type**: Content
- **Page Title**: 框架选型：决策三问 + 速查表
- **Content Structure**: 三问 + 速查表

## Page 26: 过渡 · 阶段 D
- **Page Type**: Transition
- **Page Title**: 阶段 D · 架构实战（第 13-14 章）

## Page 27: 第 13 章 · 企业级架构
- **Page Type**: Content
- **Page Title**: 企业级 Agent 六层架构
- **Content Structure**: 分层 + 每层职责

## Page 28: 第 14 章 · 综合案例
- **Page Type**: Content
- **Page Title**: 两个端到端案例对比
- **Content Structure**: 案例 1（知识库）/ 案例 2（研发）+ 选型原则

## Page 29: 回顾
- **Page Type**: Content
- **Page Title**: 三个核心问题回顾
- **Content Structure**: 三问对照（Q2→第3-12章 / Q3→第13-14章）+ 收束句：一切 Agent 的内核都是第 3 章的 Agent Loop

## Page 30: 结束页
- **Page Type**: Ending
- **Page Title**: 学习路径 + 推荐资料 + Q&A
- **Content Structure**: 四周路线 + 官方文档 + 致谢
