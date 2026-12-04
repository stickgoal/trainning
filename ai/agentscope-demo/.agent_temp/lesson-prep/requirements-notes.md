# 阶段 1 需求澄清记录（lesson-prep）

> 中间产物，不交付。依据：用户给出的《教程大纲》+ 现有工程 `agentscope-demo` 实证勘察（2026-12-03）。

| # | 问题 | 答案 | 依据 |
|---|---|---|---|
| 1 | 技术领域与新技术点 | Java 版 **AgentScope 2.0.4**：`ReActAgent` 与 `HarnessAgent`；围绕模型、工具、Skill、Middleware、Permission/HITL、StateStore、Workspace、Plan 模式、上下文压缩、子 Agent | `pom.xml`、`AgentFactory.java`、javap 实证 |
| 2 | 目标学员画像 | 会 Spring Boot / Java 17 的后端开发者；已听过 chat、RAG、Function Calling、MCP，**没写过 Agent 循环与 Harness 工程**；不需要提前掌握 AgentScope、Reactor、SSE | 大纲明确要求"介绍与 chat/rag/function-calling/mcp 的区别"、对比 spring-ai/spring-ai-alibaba/langchain4j |
| 3 | 课时/篇幅 | 按大纲完整展开，建议 **14 课时（每课时 45 分钟）**：第 1 章 1、第 2 章 3、第 3 章 5、第 4 章 4、第 5 章 1；教案按章拆文件，便于按课时取用 | 用户未给上限，按大纲体量取"完整覆盖" |
| 4 | 实战项目业务场景 | **政府采购招标公告采集与投标可行性助理**：登录 → 采集公告 → 核对公司资质 → 评估该不该投 → 提交投标意向（需人工确认）→ 输出四段式投标简报并落盘 | `readme.md`、`FINDER_PROMPT`、`workspace/AGENTS.md`、`schema.sql`、`.agentscope/workspace/reports/` 真实产物 |
| 5 | 交付形态 | **只产出教案文档，不改任何现有代码**；教案内嵌全部可运行代码全文 + `materials/` 素材副本，保证学员从空目录复现 | 用户明确："不要改代码""用户拿到教案可以根据教案复现我的这个项目" |
| 6 | 运行环境约束 | JDK 17、Maven 3.9+、MySQL 8（手动导入 schema.sql）、Python 3.10+（csv-exporter）、外部 OpenAI 兼容 LLM（默认工程用 Agnes，`AGNES_API_KEY`；教案同时给 DeepSeek 官方 API 替换方案，`DEEPSEEK_API_KEY`）；需要外网或内网可达模型网关 | `pom.xml`、`AgentFactory.agensModel()`、`export_to_csv.py`、实证 `DeepSeekModelProvider` |
| 7 | 验收标准 | 学员关掉参考仓库，仅凭教案 + materials 从空目录搭出工程：`mvn -DskipTests compile` 通过、能登录、能流式对话、能触发工具调用与人工确认、Harness 模式能出计划+落盘简报；案例测试逐项可勾选 | 用户原话："最终验收标准是，用户拿到教案可以根据教案复现我的这个项目" |

## 复述确认（交付时向用户复述）

1. 教的是 **AgentScope Java 2.0.4**，不是 Python 版，也不是 Spring AI / LangChain4j；对比章节只做选型参照。
2. 学员是 **有 Spring Boot 基础、没做过 Agent 的 Java 后端**。
3. 篇幅按 **14 课时**组织，5 份章节文档 + 3 份附录。
4. 业务壳是 **招投标投标助理**，所有技术点都长在同一条业务流上，不做独立演示脚本。
5. 交付 **只有文档与素材副本**，`src/`、`pom.xml`、`readme.md` 一律不动。
6. 环境依赖 MySQL + 外部模型 Key；教案给出可替换的 DeepSeek 配置。
7. 验收以"从空目录复现 + 案例测试全绿"为准。

## 待确认清单（不阻塞，按最合理假设执行，交付时请用户复核）

- 模型供应商：教案**保留 Agnes 作为复现基线**（与现有工程一致），另附 DeepSeek 官方 API 替换方法；若课堂统一用 DeepSeek，只需改 `AgentFactory.agensModel()` 三行。
- 端口：教案统一用 `8087`；参考工程实际端口由学员自建的 `application.yml` 决定。
- 数据库名：教案用 `agentscope_demo`、账号 `root`、密码环境变量 `MYSQL_PASSWORD`；与参考工程实现无关，只要 schema 一致即可。
- 课时数：可由讲师按 1 章 = 1 个半天自行压缩。
