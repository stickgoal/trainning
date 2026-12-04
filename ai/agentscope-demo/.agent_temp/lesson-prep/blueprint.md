# 阶段 2 蓝图（lesson-prep）

## 1. 场景描述

华东建工集团市场部投标助理：业务员登录后，让 Agent 从本地公告库采集招标信息、对照公司资质档案做确定性评估、对"提交投标意向"这类有业务后果的动作请示人工、最后产出四段式投标简报并落盘到工作区。

主链路（同一条业务流，章节共享状态）：

```mermaid
flowchart TD
    A["登录拿 JWT"] --> B["新建 sessionId"]
    B --> C["提问：筛一批能投的项目"]
    C --> D["ReAct 循环：模型 → 工具 → 结果"]
    D --> E{"写操作?"}
    E -- "submit_bid / plan_exit" --> F["ASK 规则暂停 → 前端确认卡"]
    F --> G["POST /chat/confirm 恢复"]
    E -- "只读" --> D
    D --> H["Harness 模式：plan + 子 Agent + 压缩"]
    H --> I["save_report 落盘 reports/*.md"]
    I --> J["检查产物与 session 状态"]
```

## 2. 技术点 → 业务动作 → 观察点 → 代码落点

| 技术点 | 承载它的业务动作 | 学员看到什么 | 代码落点 |
|---|---|---|---|
| 模型 / 无状态 / 上下文 | 追问"刚才那个编号呢" | 带 sessionId 才答得出 | `RuntimeContext` + `JsonFileAgentStateStore` |
| Tool | 采集公告、查公司档案、评估 | SSE `tool_call_start` 卡片 + 工具结果 | `@Tool` 四个类 + `Toolkit.registerTool` |
| Skill | "导出成表格" / "出一份简报" | 技能被加载、脚本被执行 / 四段式简报 | `ClasspathSkillRepository("skills")` + `workspace/skills/bid-review/SKILL.md` |
| Middleware | 问"还剩几天" | 系统提示里被追加当前时间 | `deadlineMiddleware()` |
| Permission / HITL | 说"提交投标意向" | 橙色确认卡，批准后才出现"已提交" | `PermissionContextState` + `/chat/confirm` |
| 多租户与持久化 | 换账号 / 重启服务 | `.agentscope/sessions/<userId>/<sessionId>/agent_state.json` | `ReqUtil.getRuntimeCxt`、`stateStore()` |
| Workspace | 说"出一份投标简报" | `reports/*.md` 真的落盘，重启还在 | `WorkspaceInitializer` + `ReportTools` |
| Plan 模式 | "任务涉及 3 个以上项目" | 计划卡 → 批准 → 才开始执行 | `enablePlanMode()` + `plan_enter/plan_write/plan_exit` |
| 上下文压缩 | 连问 10+ 轮 | `agent_state.json` 出现 `summary`，context 变短 | `CompactionConfig` |
| 子 Agent | 逐条复核资质 | `sub-*` session 目录、`agent_send` 事件 | `subagents/qualification-auditor.md` |
| RAG / 中断 / 分布式 | 扩展章节 | 只讲 API 与选型，不改主链路 | 附录 + 第 5 章 |

## 3. 增量表（学员每章新建/修改什么）

| 章 | 新建 / 修改 | 性质 | 跑完看到什么 |
|---|---|---|---|
| 第 0 步（并入第 3 章 §1） | `pom.xml`、启动类、`application.yml`、`.gitignore` | 手写 | `mvn -DskipTests compile` 通过，浏览器 404 |
| 第 3 章 §2 | `db/schema.sql` 导入、`SysUser`/`UserMapper`/`AuthService`/`JwtTokenProvider`/`JwtInterceptor`/`WebConfig`/`AuthController`/DTO/异常 | 手写 | 登录拿到 token，未登录访问 `/chat` 返回 401 |
| 第 3 章 §3 | 四个 HTML 页面 | **素材，直接拷贝** | 登录页能打开 |
| 第 3 章 §4 | `ReqUtil`、`ChatResponse`、`ChatController`、`AppConfig`、`AgentFactory`、`SseDataFilter`、`logback-spring.xml` | 手写 | `/chat/stream` 逐字输出、工具卡片出现 |
| 第 3 章 §5-§8 | `BiddingNotice`/`CompanyProfile`/`SampleNotices`/`BidEvaluationResult`/Mapper/四个 Tools | 手写 + 数据素材 | 问业务问题查到真数据、导出 CSV、提交被拦 |
| 第 3 章 §9 | `skills/csv-exporter/*`、权限规则、`deadlineMiddleware` | 手写 | 确认卡 + 当前时间注入 |
| 第 4 章 §1-§3 | `workspace/*` 五个模板、`WorkspaceInitializer`、`ReportTools`、`AppConfig` 的 harness bean、`AgentFactory.harnessFinderAgent` | 手写 | 启动后工作区自动出现模板文件 |
| 第 4 章 §4-§6 | `plan` 与 `compaction` 配置、`subagents/*.md` | 手写 | 计划卡、压缩后 summary、子 Agent 会话 |
| 第 4 章 §7 | 案例测试脚本（curl / 页面） | 手写 | 逐项勾选验收 |
| 第 5 章 | 扩展阅读，无新增文件 | 讲解 | 能说清分布式改造点 |

## 4. 素材与教学重点边界

**学员手写**（技术点经过）：pom、配置、启动类、登录链路、`ReqUtil`、`ChatController`、`AppConfig`、`AgentFactory`、四个 Tools、domain/dto/mapper、`WorkspaceInitializer`、workspace 五个模板、日志配置。

**素材，直接拷贝**（技术点不经过，体积大）：`static/*.html`（4 个，合计约 88 KB）、`db/schema.sql`（10 KB，20 条公告 + 管理员账号）、`domain/SampleNotices.java`（离线示例数据工厂，335 行）、`skills/csv-exporter/scripts/export_to_csv.py`。

素材统一放在 `docs/lesson/materials/`，教案给出一条复制命令。

## 5. 大文件的教学处理（重要取舍）

`ChatController.java`（543 行）、`AgentFactory.java`（197 行）、`BiddingNoticeTools.java`（413 行）是真实工程文件，**一次性给出全文**，讲解按"分块 → 逐块解释 → 验收点"推进，不拆成与参考工程不一致的中间版本。理由：用户验收标准是"复现这个项目"，拆类会破坏一致性。教案中明确写出这一取舍。

## 6. 提交计划（本次不执行）

用户明确"不要改代码"，故不初始化 git、不提交、不改 `.gitignore`、不改任何现有工程文件。教案目录 `docs/lesson/` 为纯新增。`.agent_temp/` 中的分析草稿与解压源码在交付前清理。

## 7. 实证依据

- `mvn -q -DskipTests compile` → EXIT=0（2026-12-03）。
- `javap -p` 核对 `ReActAgent$Builder`、`HarnessAgent$Builder`、`OpenAIChatModel$Builder`、`PermissionContextState$Builder`、`CompactionConfig$Builder`、`RuntimeContext$Builder`、`Msg$Builder`、`Toolkit`、`JsonFileAgentStateStore`、`ClasspathSkillRepository`、`ShellCommandTool`、`PermissionMode/Behavior/Rule`、`MiddlewareBase` —— 全部与工程代码一致。
- 解压 `agentscope-core/harness/extensions-model-openai` 2.0.4 sources jar，核对 `WorkspaceConstants`、`ToolsConfigLoader`、`AgentSpecLoader`、`PlanModeMiddleware`、`CompactionMiddleware`、`MemoryConfig`、`DeepSeekModelProvider`。
- 运行产物实证：`.agentscope/sessions/1/<sessionId>/agent_state.json`（含 `summary`/`plan_mode_context`）、`harness_*` 会话、`sub-*` 子 Agent 会话、`.agentscope/workspace/reports/*.md` 三份四段式简报。
