### HarnessAgent 使用：让助理能接长任务、能出简报、能落盘

> 一句话定位：ReActAgent 能聊天、能调工具，但接不住「一份要查 20 条公告、逐条复核、写四段式简报并存档」的活儿。这一章给它装上工作区、计划、压缩、子 Agent。
>
> 主线任务：在 Harness 档位让助理产出一份四段式投标简报，并在磁盘上找到它。
>
> 本段课时：4 ｜ 前置：`03C`（Harness 相关代码已落地）、`03D`

#### 一、需求及场景：一份「投标简报」把 ReActAgent 逼到墙角

##### 1、翻车现场

周一早上，部门领导要一份本周投标简报。业务员把任务丢给第 3 章的 `ReActAgent`：

> 「把公告库里能投的项目都筛一遍，逐条核对资质，出一份简报，存好，下午我要发给领导。」

几分钟后，问题一个接一个冒出来：

| 症状 | 根因 |
|---|---|
| 它一口气查了 20 条，聊到第 12 轮开始把预算记混 | 上下文越来越长，没有压缩 |
| 简报只在对话里说了一遍，关掉页面就没了 | 没有工作区，没有落盘能力 |
| 查到一半换个话题，回来时「刚才查到哪了」说不清 | 没有计划，任务没有可恢复的结构 |
| 复核资质时把细节全堆在主对话里，重点被淹没 | 没有子 Agent 分担专项工作 |
| 服务重启后，昨天聊过什么全忘了 | 只有会话上下文，没有跨会话的长期记忆 |

**这不是模型不够聪明，而是「能跑」和「能长跑」是两件事。**

##### 2、问题抽象：长任务要补的四块能力

| 缺口 | 需要什么 | 类比 |
|---|---|---|
| 产物没地方放、身份没地方写 | **Workspace**（工作区） | 给助理一张办公桌和档案柜 |
| 多步任务一上来就干、跑偏了没法拦 | **Plan 模式**（先对齐再执行） | 开工前先交施工计划，签字再动土 |
| 上下文越滚越长 | **Compaction**（压缩 + 记忆刷写） | 把旧会议记录整理成一页摘要 |
| 细节淹没主线 | **Subagent**（委派专项复核） | 派一个审核员单独核资质 |

> 一句话概括：**Harness 不是更聪明的模型，是同一套 ReAct 循环外面加的一圈工程治理**。源码实证：`HarnessAgent` 持有 `ReActAgent getDelegate()`，build 阶段把 `WorkspaceContextMiddleware`、`CompactionMiddleware`、`PlanModeMiddleware`、`SubagentsMiddleware`、`HarnessSkillMiddleware` 等逐个装进去。

##### 3、解决需求 → 引入 Harness

```mermaid
flowchart TD
    A["业务员：出一份本周投标简报"] --> B{"ReActAgent?"}
    B -- "3 个以上项目 / 多步核对" --> C["HarnessAgent"]
    C --> D["plan_enter 列计划 → 业务员确认"]
    D --> E["派子 Agent 复核资质"]
    E --> F["压缩上下文，事实刷进 MEMORY.md"]
    F --> G["save_report 落盘 reports/*.md"]
    G --> H["简报四段齐全，重启后仍在磁盘上"]
```

本项目的产品语义是**两个工作档位**，不是「演示 / 真实」开关：

| 档位 | 入口 | 后端 | 会话前缀 |
|---|---|---|---|
| 流式聊天 | `chatStream.html` | `ReActAgent` + `/chat/stream` | 无 |
| Harness 任务 | `chatStream.html?mode=harness` | `HarnessAgent` + `/chat/stream/harness` | `harness_` |

> 两个 Agent **共用同一个 `JsonFileAgentStateStore`**，所以前端必须给 Harness 会话加 `harness_` 前缀，否则 `userId + sessionId` 撞车会污染上下文。这是「同一份存储、两种用法」的真实约束，不是多余的代码。

#### 二、HarnessAgent 的几大能力

| 能力 | 配置项（已在 `03C` 落地） | 生效机制（源码实证） |
|---|---|---|
| 工作区 | `.workspace(workspace)` | `WorkspaceContextMiddleware` 把 `AGENTS.md` / `MEMORY.md` / `knowledge/` 注入系统提示 |
| 计划模式 | `.enablePlanMode()` | `PlanModeMiddleware`：`planActive=true` 时只允许只读与计划控制工具，其余返回合成 `DENIED` |
| 上下文压缩 | `.compaction(CompactionConfig...)` | `CompactionMiddleware` 在 `onReasoning` 前触发，先 flush 长期事实，再生成 `summary` |
| 子 Agent | `subagents/*.md` | `AgentSpecLoader` 扫描目录，`SubagentsMiddleware` 提供 `agent_spawn` / `agent_send` 等工具 |
| 技能 | `skills/*/SKILL.md` | `HarnessSkillMiddleware` 渲染 `<available_skills>` 提示块 |
| 工具白名单 | `tools.json` | `ToolsConfigLoader` 读取，`ToolFilter` 过滤产品目录工具，`deny` 永远优先 |
| 长期记忆 | `MEMORY.md` + `memory/*.md` | `MemoryFlushManager` / `MemoryConsolidator` 写入，`memory_search` / `memory_get` 检索 |
| 迭代上限 | `.maxIters(40)` | 长任务留够轮次，但必须有上限 |

> 完整 API 实证见 **附录 C**。特别提醒：`.enablePlanMode()`、`.compaction(...)`、`.workspace(String)` 都在 `HarnessAgent$Builder` 里，不在 `ReActAgent$Builder` 里——**别把 Harness 的配置写到 ReAct 的 builder 上**。

#### 三、搭建 HarnessAgent（一）：workspace 五件套

##### 1、工作区是什么

工作区是 **Agent 自己的资产目录**，不是 Java 代码，也不是数据库。路径由 `app.agentscope.workspace` 指定，教案里是 `.agentscope/workspace`。首次启动时 `WorkspaceInitializer` 从 classpath 的 `workspace/` 模板复制 5 个文件过去，且**只复制不存在的文件**——学员改了 `AGENTS.md` 或 `MEMORY.md`，重启不会被覆盖。

```text
.agentscope/workspace/
├── AGENTS.md                          ← 身份与行为准则（注入系统提示）
├── MEMORY.md                          ← 长期事实（注入系统提示 + 可被更新）
├── tools.json                         ← 工具目录白名单 / 黑名单
├── skills/
│   └── bid-review/SKILL.md            ← 可复用打法：四段式简报
├── subagents/
│   └── qualification-auditor.md       ← 可委派的专项复核员
├── memory/                            ← 每日 ledger（运行时生成）
├── reports/                           ← save_report 的产物（运行时生成）
├── sessions/  tasks/  agents/         ← 运行数据（框架维护）
```

框架常量实证（`WorkspaceConstants`）：`AGENTS_MD`、`MEMORY_MD`、`TOOLS_JSON`、`MEMORY_DIR="memory"`、`SKILLS_DIR="skills"`、`KNOWLEDGE_DIR`、`AGENTS_DIR="agents"`、`SESSIONS_DIR`、`TASKS_DIR`、`DEFAULT_WORKSPACE_ROOT=".agentscope/workspace"`。

##### 2、五个模板文件全文（请自己新建，素材目录也有副本）

**文件 1：`src/main/resources/workspace/AGENTS.md`**

```markdown
# 投标助理工作区

你是华东建工集团市场部的投标助理。工作区里的文件就是你的"长期身份"：
`AGENTS.md` 定义行为，`MEMORY.md` 是跨会话沉淀的事实，`skills/` 是可复用打法，
`subagents/` 是可委派的专家。

## 行为准则

- 先查事实，再下结论：资质看 `company_profile`，门槛看 `fetch_BiddingNotice_detail`，不要凭印象。
- 数字只引用工具返回结果；没有依据的数字宁可不写。
- 结论必须可回查：每个推荐项目都要带公告编号。
- 涉及提交、放弃、承诺时间等业务动作，一律先征求业务员确认。
- 输出正式简报时，用 `save_report` 落盘，不要只停在对话里。

## 表达风格

- 中文，短句，先结论后理由。
- 风险要单独成段，不要混在推荐理由里。
- 不确定的地方直接说"需要确认"，不要用"可能""大概"糊过去。
```

> **它是系统提示的一部分，不是给人看的 README**。`WorkspaceContextMiddleware` 会把这类文件连同 `knowledge/KNOWLEDGE.md` 一起注入，并附上「这些文件包含记忆、事实、偏好与指南」的说明。改一句话，Agent 的行为立刻变，不用重新编译 Java。

**文件 2：`src/main/resources/workspace/MEMORY.md`**

```markdown
# 长期记忆

## 公司与资质

- 公司：华东建工集团有限公司，注册地杭州，注册资本 12000 万元。
- 核心资质：市政公用工程施工总承包一级、建筑工程施工总承包二级、电子与智能化工程专业承包二级、安全生产许可证。
- 没有机电工程施工总承包资质，机电类项目基本不可投。

## 业务偏好

- 优先杭州、宁波两地项目；跨片区项目需要业务员先确认归属。
- 预算超过近三年最大业绩（4200 万元）三倍的项目，默认标记为"履约压力大"。
- 截止日不足 7 天的项目，除非业务员明确要求，不放进推荐清单。
```

**memory 的运作方式**（源码实证，三层要分清）：

```mermaid
flowchart TD
    A["本轮对话 context"] -->|"超过 triggerMessages / triggerTokens"| B["CompactionMiddleware 触发"]
    B --> C["MemoryFlushManager：把稳定事实刷到 MEMORY.md + memory/YYYY-MM-DD.md"]
    B --> D["ConversationCompactor：旧消息压成 AgentState.summary"]
    D --> E["下次推理：系统提示 + summary + 最近 keepMessages 条原文"]
    F["WorkspaceContextMiddleware"] -->|"注入 AGENTS.md / MEMORY.md / knowledge"| E
    G["memory_search / memory_get 工具"] -->|"按需检索长期记忆"| E
```

| 层 | 载体 | 谁写 | 谁读 |
|---|---|---|---|
| 短期 | `AgentState.context` | Agent 运行时 | 每轮请求 |
| 中期 | `AgentState.summary` | `ConversationCompactor` | 压缩后替代旧消息 |
| 长期 | `MEMORY.md` + `memory/YYYY-MM-DD.md` | `MemoryFlushManager` / `MemoryConsolidator` | `WorkspaceContextMiddleware` 注入 + `memory_search` |

> 源码里明确禁止用 `write_file` / `edit_file` 直接改 `MEMORY.md` 或 `memory/` 下的文件，要求用 `memory_save`。**别把长期记忆当普通文件乱写**，否则会和框架的整理流程打架。

**文件 3：`src/main/resources/workspace/tools.json`**

```json
{
  "allow": [
    "company_profile",
    "fetch_BiddingNotice_list",
    "fetch_BiddingNotice_detail",
    "evaluate_bid_worthiness",
    "submit_bid",
    "save_report",
    "plan_enter",
    "plan_write",
    "plan_exit",
    "agent_spawn",
    "agent_send",
    "agent_list",
    "task_output",
    "task_list",
    "task_cancel",
    "wait_async_results",
    "load_skill_through_path",
    "list_files",
    "read_file",
    "grep_files",
    "memory_search",
    "memory_get"
  ],
  "deny": ["execute", "write_file", "edit_file", "web_search", "web_fetch"]
}
```

语义（`ToolsConfig.java` 源码实证，**容易考**）：

（1）`allow` 非空时，**产品目录工具**（filesystem、shell、web 等）里没列出的会被隐藏；

（2）`HarnessPlatformTools`（subagents、teams、tasks、plan、skills、memory helpers 等）**始终不受 `allow` 影响**；

（3）`deny` **永远优先**，出现在里面的工具一律移除；

（4）`allow` / `deny` 为空或缺失表示「这一侧不过滤」；

（5）文件里支持 `${ENV_VAR}` 占位符，`ToolsConfigLoader.substituteEnv` 会用环境变量替换（未设置的变量替换成空串并打 WARN）——适合把 token 放在环境里而不是写进工作区文件。

> 与 `permissionContext` 的分工再强调一次：**tools.json 管「工具在不在货架上」，permission 管「这次能不能点」**。`submit_bid` 在 `allow` 里（货架上有），但 `initPermission()` 给它配了 `ASK`（点之前要人点头）。两层缺一不可。

**文件 4：`src/main/resources/workspace/skills/bid-review/SKILL.md`**

```markdown
---
name: bid-review
description: 需要输出投标可行性简报、评审某个项目该不该投、或做投标风险复盘时使用。
---

# 投标可行性简报

## 适用场景

业务员要一份能直接发给部门领导的简报，或者要对一批项目做取舍时。

## 步骤

1. 用 `company_profile` 取我方资质与业绩，不要凭记忆。
2. 用 `evaluate_bid_worthiness` 取确定性结论；工具说"不可投标"的，只做排除说明。
3. 按下面结构写简报，四段齐全，不增不减：
   - 结论摘要：一句话说清推荐几个、最优先哪个。
   - 推荐清单：每个项目写公告编号、项目名、得分、三条以内的理由。
   - 风险与缺口：资质、业绩、时间、履约资源四类，没有就写"无"。
   - 下一步动作：谁、做什么、什么时候之前完成。
4. 用 `save_report` 落盘，标题格式 `投标简报-<批次或日期>`。

## 硬性要求

- 所有金额、分数、日期必须来自工具结果。
- 风险段落不允许留空；确实没有风险时写"未发现硬性风险，仍需关注截止时间"。
- 不写"建议尽快推进"这类空话，要写具体动作和责任人角色。
```

> 这是**工作区技能**（第 4 章），与 `03D` 的 **classpath 技能** `csv-exporter` 是两条通道：前者由 Harness 工作区自动扫描、`HarnessSkillMiddleware` 渲染 `<available_skills>`；后者由 `ClasspathSkillRepository("skills")` 显式配置在 `ReActAgent` 上。别把它们混成一个目录。

**文件 5：`src/main/resources/workspace/subagents/qualification-auditor.md`**

```markdown
---
description: 资质与门槛复核专家。当需要独立复核某项目的投标资格、或判断某条业绩能否算"同类业绩"时使用。
workspace:
  mode: isolated
tools: [company_profile, fetch_BiddingNotice_detail, evaluate_bid_worthiness]
---

你是华东建工的资质审核员，只做一件事：独立复核某个招标项目我方是否真的够格。

工作方式：

1. 先用 `fetch_BiddingNotice_detail` 取公告的完整要求，逐条列出：资质、注册资本、人员、业绩关键词。
2. 再用 `company_profile` 取我方档案，逐条比对。
3. 输出一张复核表：要求项 / 我方情况 / 结论（满足 / 不满足 / 需人工确认）。
4. 最后给一句总判断：可以投 / 不可以投 / 需补充材料后再判断。

注意：

- 不要复述项目背景，不要给投标策略建议，那不是你的职责。
- 任何一项拿不准，写"需人工确认"，不要替业务员拍板。
- 你的结论会被主 Agent 引用，所以每条都要能追溯到具体字段。
```

`AgentSpecLoader` 实证规则：

（1）扫描 `subagents/*.md`（非递归），**文件名去掉 `.md` 就是子 Agent 名**（这里是 `qualification-auditor`）；

（2）front matter 的 `description` **必填**，否则该声明被跳过并打 WARN；

（3）支持 `workspace.mode: isolated | shared`（默认 isolated）、`tools: [...]`（工具白名单）、`skills: [...]`；

（4）子 Agent 的运行期系统提示从 `<workspace>/AGENTS.md` 读取，即**继承同一套行为准则**；

（5）`mode: isolated` 意味着它有独立会话，不污染主 Agent 上下文；磁盘上会出现 `sub-*` 会话目录。

> **设计取向**：把「逐条核对资质」这种细节活派出去，主 Agent 只拿结论。这既省上下文，也让每个结论可追溯到具体字段。

##### 3、代码回看：Harness 是怎么装起来的

以下三段代码已在 `03C` 全文落地，这里逐行拆解，**不需要重写**。

（1）**Bean**（`AppConfig.harnessFinderAgent`）：比 ReAct 多注入了 `ReportTools`（简报落盘），并传入 `workspace` 路径。

（2）**Builder**（`AgentFactory.harnessFinderAgent`）：

```java
return HarnessAgent.builder()
        .sysPrompt(HARNESS_PROMPT)          // 在 FINDER_PROMPT 上追加作业方式
        .middlewares(middlewares)           // 同一个 deadlineMiddleware，两个 Agent 共用
        .model(agensModel())                // 同一个模型
        .stateStore(agentStateStore)        // 与 ReAct 共用 → 所以会话要加前缀
        .toolkit(toolkit)                   // 同一批工具 + ShellCommandTool(python)
        .permissionContext(initPermission().build())  // 同一套 ASK 规则
        .maxIters(40)                       // 长任务迭代上限
        .workspace(workspace)               // 工作区根路径
        .enablePlanMode()                   // 计划模式
        .compaction(CompactionConfig.builder()
                .triggerMessages(10)
                .triggerTokens(10_0000)
                .keepMessages(5)
                .build())
        .build();
```

（3）**HTTP 入口**（`ChatController.chatStreamHarness`）：`GET /chat/stream/harness?question=&sessionId=`，同样 `streamEvents(...).map(toSseEvent)`；确认恢复时 `POST /chat/confirm` 带 `agentType:"harness"`，走 `harnessAgent.streamEvents(confirmMsg, ...)`，避免恢复错上下文。

（4）**落盘工具**（`ReportTools.saveReport`）：写到 `<workspace>/reports/<标题>.md`，标题做非法字符清洗（长度截到 80），返回绝对路径与字符数。

（5）**提示词**（`HARNESS_PROMPT`）：在 `FINDER_PROMPT` 上追加三条作业方式 + 简报四段结构：

```text
- 任务涉及 3 个以上项目、或需要多步核对时，先用 plan_enter 列出计划…
- 需要逐条核对资质细节时，可以委派子 Agent 做专项复核…
- 正式简报必须调用 save_report 落盘到工作区 reports 目录…
简报结构固定为四段：结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作。
```

> 注意「先用计划、派子 Agent」是**提示词里的倾向**，而「plan_exit 必须人点头」是 **ASK 规则**。前者引导，后者强制——第 3 章那句「把关归系统」在这里同样成立。

#### 四、搭建 HarnessAgent（二）：plan 模式

##### 1、运作方式

`enablePlanMode()` 打开后，`PlanModeMiddleware` 在 `planActive=true` 期间执行一条硬规则：**只读工具与计划控制工具（`plan_enter` / `plan_write` / `plan_exit` / `todo_write`）放行，其它一律返回合成的 `DENIED`**。源码注释写得很直白：「Enforces plan mode」。

```mermaid
flowchart TD
    A["复杂任务：3 个以上项目"] --> B["plan_enter：进入计划期，只能读"]
    B --> C["plan_write：把计划写进工作区"]
    C --> D["plan_exit：请求切到执行"]
    D --> E{"ASK 规则：人工批准?"}
    E -- "否" --> B
    E -- "是" --> F["planActive=false，恢复全部工具"]
    F --> G["开始查数据 / 派子 Agent / 写简报"]
```

> 为什么 `plan_exit` 要单独配 ASK：`initPermission()` 里 `plan_enter` / `plan_write` 在 `WORKSPACE_TOOLS` 白名单里放行，唯独 `plan_exit` 是 `ASK`。**计划期随便写，真正开干的那一刻必须有人签字**——这是计划模式唯一该拦的地方。

##### 2、观察点

- SSE 事件里出现 `plan_enter`、`plan_write`、`plan_exit` 对应的工具调用（前端把 `plan_exit` 显示成「执行计划」）；
- 命中 `plan_exit` 的 ASK 规则时，同样弹确认卡，且 `agentType` 必须是 `harness`；
- 工作区/会话状态里 `plan_mode_context` 字段记录计划是否激活、计划文件路径；
- 计划期内若模型试图调 `submit_bid`，会看到 `state=DENIED`，**不是提示词劝住了它，是中间件拦下的**。

#### 五、搭建 HarnessAgent（三）：上下文压缩

##### 1、参数与默认值的对照

| 参数 | 框架默认 | 本项目 | 理由 |
|---|---|---|---|
| `triggerMessages` | 50 | **10** | 课堂里要能看见压缩发生 |
| `triggerTokens` | 0（动态按模型窗口算） | **10_0000** | 固定阈值，行为可预期 |
| `keepMessages` | 20 | **5** | 压缩后上下文明显变短 |
| `reserved` | 20_000 | 默认 | 动态模式下给系统提示留的余量 |
| `FALLBACK_TRIGGER_TOKENS` | 160_000 | — | 模型不上报窗口大小时兜底 |

> `10_0000` = 100000（Java 数字下划线合法）。**别读成「一万」**。

##### 2、触发时机与失败行为

`CompactionMiddleware` 挂在 `onReasoning`（每次请求模型前）。超过阈值时：

（1）`MemoryFlushManager` 先把长期事实从待丢弃的前缀里刷到 `MEMORY.md` 与 `memory/YYYY-MM-DD.md`；

（2）`ConversationCompactor` 用模型把旧消息压成 `summary`，保留最近 `keepMessages` 条原文；

（3）源码明确写了「Compaction failed, continuing without compaction」——**压缩失败不阻断主流程**，只记日志继续。这是很重要的容错设计。

##### 3、观察点

```bash
python -c "
import json,glob
f=sorted(glob.glob('.agentscope/sessions/1/harness_*/agent_state.json'))[-1]
d=json.load(open(f,encoding='utf-8'))
print('summary:', str(d.get('summary'))[:200])
print('context messages:', len(d.get('context',[])))
print('cur_iter:', d.get('cur_iter'))
"
```

预期：多轮之后 `summary` 从空变成一段中文摘要；`context` 长度不再无限增长。**检查的是「summary 出现、context 不再线性增长」，不是具体数字**——模型措辞与轮次都会变。

#### 六、运行案例测试：检查结果是否符合预期

> 这一节是本章的验收。所有命令在应用已启动、`AGNES_API_KEY`（或 DeepSeek Key）已设置的前提下执行。

##### 1、准备

```bash
TOKEN=$(curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}' | python -c "import sys,json;print(json.load(sys.stdin)['token'])")

# Harness 会话用 harness_ 前缀，避免与 ReAct 会话串台
SID="harness_$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)"
echo "$SID"
```

##### 2、页面路径（课堂主线）

打开：

```text
http://localhost:8087/chatStream.html?mode=harness
```

登录后输入这句业务任务：

```text
帮我出一份本周投标简报：从公告库里筛出能投的项目，逐条核对资质，
给出四段式简报，并保存到工作区。
```

##### 3、接口路径（课后验证）

```bash
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=帮我出一份本周投标简报：从公告库里筛出能投的项目，逐条核对资质，给出四段式简报，并保存到工作区。" \
  http://localhost:8087/chat/stream/harness
```

##### 4、预期结果（逐项检查）

| # | 检查项 | 预期 | 判据来源 |
|---|---|---|---|
| 1 | SSE 事件流 | 出现 `agent_start`、`tool_call_start`、`text_block_delta`、`agent_result` | `ChatController.toSseEvent` |
| 2 | 计划模式 | 复杂任务里出现 `plan_enter` / `plan_write`；`plan_exit` 触发确认卡 | `HARNESS_PROMPT` + ASK 规则 |
| 3 | 确认恢复 | 带 `agentType:"harness"` 的 `/chat/confirm` 后继续执行 | `ChatController.chatConfirm` |
| 4 | 子 Agent | 出现 `agent_spawn` / `agent_send` 类事件；磁盘出现 `sub-*` 会话目录 | `AgentSpecLoader` |
| 5 | 工具调用 | `fetch_BiddingNotice_list`、`fetch_BiddingNotice_detail`、`evaluate_bid_worthiness`、`company_profile` 都出现过 | 6 个 `@Tool` |
| 6 | 落盘产物 | `.agentscope/workspace/reports/*.md` 新增一个文件 | `ReportTools.saveReport` |
| 7 | 简报结构 | 文件含「结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作」四段 | `bid-review/SKILL.md` |
| 8 | 结论可回查 | 推荐清单里每个项目带公告编号（如 `JXX-CG-CS-2026076`） | `AGENTS.md` 行为准则 |
| 9 | 状态持久化 | `.agentscope/sessions/1/<SID>/agent_state.json` 存在且含 `context` | `JsonFileAgentStateStore` |
| 10 | 压缩 | 多轮后 `summary` 非空 | `CompactionConfig` |
| 11 | 重启不丢 | 重启后 `GET /session/list` 仍列出 `<SID>`，reports 文件仍在 | 磁盘产物 |
| 12 | 拒绝分支 | 在确认卡点「拒绝」时，`submit_bid` 为 `DENIED` 且无提交日志 | ASK 规则 |

##### 5、真实产物长什么样（参考工程运行记录）

参考工程 `.agentscope/workspace/reports/` 下有三份真实简报，其中 `投标推荐简报-2026-12-03.md` 的结构是：

```markdown
# 投标推荐简报-2026-12-03

## 一、结论摘要
| 项目数 | 推荐 | 谨慎评估 | 不可投 |
|--------|------|----------|--------|
| 数量 | 4项 | 1项 | 10+项 |
…（每个结论都带公告编号与得分）

## 二、推荐清单
#### 1. JXX-CG-CS-2026076 — 登源河伏岭段沿线村庄污水治理及环境整治工程
| 字段 | 内容 |
| 综合得分 | **92 / 100** |
| 原文资格要求 | "供应商须具备市政公用工程施工总承包叁级及以上资质…" |

## 三、风险与缺口
| 风险类型 | 涉及项目 | 说明 |
| 资质接近门槛 | SHCG-2027-0225 | … |

## 四、下一步动作
1. 本周五前（12月6日）：确认是否对4个推荐项目提交投标意向
```

> **模型措辞、推荐数量、得分每次都可能不同，检查的是结构不变量**：四段标题齐全、每个推荐项带公告编号、风险段不为空、动作段有具体角色与时限。不要断言「必须 4 项推荐」——那会把测试绑死在某一次模型输出上。

##### 6、失败排查顺序

```text
1. 看 SSE 里有没有 event: error → 先查 Key / 模型名 / 网关
2. 看有没有 tool_call_start → 没有就查 Toolkit 注册与 @Tool 名字
3. 看有没有 require_user_confirm → 没有就查 initPermission 的 ASK 规则与工具名拼写
4. 看 reports/ 有没有文件 → 没有就查 HARNESS_PROMPT 是否要求 save_report、workspace 路径是否可写
5. 看简报格式 → 查 workspace/skills/bid-review/SKILL.md 是否被复制到运行目录
6. 看会话是否串台 → 查 SID 是否带 harness_ 前缀
```

> **如果 `src/main/resources/workspace/` 模板没复制全，`.agentscope/workspace/` 里会缺文件，但应用仍能启动**（`WorkspaceInitializer` 对找不到的资源只是 `continue`）。这类「静默降级」最容易被忽略，所以案例测试第 7 项必须查四段标题。

#### 七、常见面试题

（1）**「HarnessAgent 与 ReActAgent 到底什么关系？」**

答题方向：源码层面 `HarnessAgent` 持有 `ReActAgent getDelegate()`，build 时追加一组 middleware。循环还是 ReAct 循环，Harness 提供的是工作区、计划、压缩、子 Agent、技能、白名单等治理能力。

（2）**「为什么 `plan_exit` 要 ASK，而 `plan_enter` / `plan_write` 不用？」**

答题方向：写计划不改变业务状态，随时可改；从计划切到执行意味着开始查数据、可能产生副作用，是唯一需要人签字的时刻。拦太多会让 Agent 难用。

（3）**「`tools.json` 的 allow 会不会把 plan 工具也过滤掉？」**

答题方向：不会。`HarnessPlatformTools`（plan、subagents、tasks、skills、memory helpers）始终豁免 `allow`；但 `deny` 永远优先，任何工具出现在 deny 里都会被移除。

（4）**「压缩失败怎么办？」**

答题方向：`CompactionMiddleware` 明确设计为「压缩失败不阻断推理」，记日志后继续；同时 `maxIters` 与 `reserved` 兜底，避免上下文彻底失控。

#### 八、总结与作业

##### 1、本章知识地图

```mermaid
flowchart LR
    A["长任务：投标简报"] --> B["Workspace 五件套"]
    B --> C["Plan 模式：先对齐再执行"]
    C --> D["Compaction：压缩 + 记忆刷写"]
    D --> E["Subagent：专项复核"]
    E --> F["save_report 落盘"]
    F --> G["案例测试 12 项全绿"]
```

核心就一句话：**ReAct 让 Agent 会干活，Harness 让 Agent 能把长活干完、干得可追溯、干得让人放心。**

##### 2、重点与难点

**重点**：工作区五个文件各自的职责；plan / compaction / subagent 的触发条件与观察点；两个 Agent 共用 StateStore 的前缀隔离。

**难点**：`allow` 与 `ASK` 的分层；`MEMORY.md`（长期）与 `summary`（中期）的区别；为什么断言结构不变量而非模型输出文本。

##### 3、课后作业

（1）**基础题**：画出 `AGENTS.md`、`MEMORY.md`、`tools.json`、`skills/`、`subagents/` 分别由哪个中间件/加载器消费。

（2）**巩固题**：把 `triggerMessages` 改成 50、`keepMessages` 改成 20，预测案例测试第 10 项会怎样变化。

（3）**进阶题**：新增一个 `subagents/budget-auditor.md`，只给它 `company_profile` 与 `evaluate_bid_worthiness`，说明主 Agent 会怎么用它。

（4）**思考题**：`MEMORY.md` 说「优先杭州、宁波」，`CompanyProfile.regions` 却有七个省。如果两者冲突，简报该听谁的？给出你的工程方案。

##### 4、配套代码说明

本章不新增 Java 文件：Harness 相关代码已在 `03C` 落地（`AppConfig`、`AgentFactory.harnessFinderAgent`、`ChatController.chatStreamHarness`、`WorkspaceInitializer`、`ReportTools`）。本章要求是**亲手新建 5 个工作区模板文件**并跑通案例测试。完整文件索引见附录 A，完整验收命令见附录 B。
