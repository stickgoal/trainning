### 05 能扛大活：HarnessAgent 与投标简报

> 本篇结束你能看到：`.agentscope/workspace/reports/` 里多一份四段式简报，是你一句话让它写出来的。
>
> 不用写新的 Java 文件，重点是看懂工作区那五个文件，以及它们背后各自是谁在处理。

#### 一、先体验一下 ReActAgent 的极限

把任务换大一点：「帮我出一份本周投标简报，看看哪些项目值得投」。

这件事要查 20 条公告、逐条取详情、逐个评估、对照资质、最后写成文档。用 `03` 那个 ReActAgent 做，会撞上三面墙：

1. **上下文装不下**。20 条公告原文塞进来，几轮之后就到窗口上限，前面的内容被挤掉，它开始"忘记"自己查过什么。
2. **没有计划**。想到哪做到哪，中途容易跑偏，你也没法在它动手之前纠正方向。
3. **结论停在对话里**。简报是要发给领导的，得是个文件。

HarnessAgent 就是来解决这三件事的。

#### 二、Harness 到底是什么

Harness 这个词本义是**马的缰绳**——马很有力气，但你要能牵着它走。放到 Agent 上：**ReAct 循环是马，Harness 是缰绳**，它不给 Agent 新的本事，而是让这匹马跑得久、跑得直、跑不出圈。

回头看 `AgentFactory.harnessFinderAgent` 的装配，每一项配置背后都是一个具名的中间件：

```java
HarnessAgent.builder()
        .sysPrompt(HARNESS_PROMPT)              // 在 FINDER_PROMPT 后面追加了「作业方式」
        .workspace(workspace)                   // → WorkspaceContextMiddleware：注入工作区文件
        .enablePlanMode()                       // → PlanModeMiddleware：提供计划工具
        .compaction(CompactionConfig...)        // → CompactionMiddleware：自动压缩上下文
        .maxIters(40)                           // 最多转 40 圈，防止无限绕
        .toolkit(...)  .model(...)  .stateStore(...)  .permissionContext(...)
        .build();
```

**所以 Harness 不是一个全新的 Agent，而是 ReActAgent 外面套了一层中间件。** `04` 讲 middleware 时你见过 `onReasoning` / `onActing` 这些钩子，上面那几个中间件就是挂在同样的钩子上干活的。下面逐个看它们怎么运作。

#### 三、workspace：给 Agent 一个工位

`WorkspaceInitializer` 在启动时把 `src/main/resources/workspace/` 复制到 `.agentscope/workspace/`（已存在的不覆盖，所以你改过的不会被冲掉）。

里面五样东西：

| 文件 | 作用 | 类比 |
|---|---|---|
| `AGENTS.md` | 身份和行为准则 | 员工手册 |
| `MEMORY.md` | 跨会话的长期记忆 | 工作笔记 |
| `tools.json` | 能用什么、不能用什么 | 工位上的工具箱 |
| `skills/` | 可复用的打法 | 操作规程 |
| `subagents/` | 可以委派的专家 | 能叫来的同事 |

**关键认知：这个目录是 Agent 的资产，不是 Java 代码。** 改一句话，行为立刻变，不用重新编译。

**（1）`AGENTS.md`：它是个什么样的人**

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

**运作方式**：`WorkspaceContextMiddleware` 在组装系统提示词时，把 `AGENTS.md`（和 `MEMORY.md`）的全文注入进去。**它就是系统提示的一部分，不是给人看的 README。**

所以这个文件和 `03` 里的 `FINDER_PROMPT` 是互补的：提示词管「怎么采集」，这里管「怎么做人做事」——先查事实再下结论、数字只引用工具结果、每个推荐都要带公告编号方便回查。

**（2）`MEMORY.md`：三层记忆里的最外一层**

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

到这里，课程里三种"记忆"就齐了，它们的区别是**活多久、存在哪**：

| 层 | 存在哪 | 活多久 | 怎么进去 | 怎么被用 |
|---|---|---|---|---|
| 短期 | `AgentState.context` | 这一轮任务 | 每条消息自动追加 | 每次调模型全带上 |
| 中期 | `AgentState.summary` | 这个会话 | 压缩时自动生成 | 替代被压缩的旧消息 |
| 长期 | `MEMORY.md` + `memory/日期.md` | **跨会话，一直在** | Agent 自己写入（`MemoryFlushManager`） | 启动注入 + `memory_search` 按需检索 |

**运作方式**：长期记忆有两条路被用到——

- 每次启动，`MEMORY.md` 全文和 `AGENTS.md` 一起注入系统提示；
- 对话过程中，Agent 可以调 `memory_search` / `memory_get` 工具去翻更早的记忆（`memory/` 下的日志文件）。

「公司没有机电资质」「截止不足 7 天不放进推荐」这类事实，写在 `MEMORY.md` 里，换会话、重启都还在。**这就是为什么它和「系统提示词写死」不一样：这些事实 Agent 自己能改、能追加，不需要动代码。**

**（3）`tools.json`：它能碰什么**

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

**运作方式**：启动时 `ToolsConfigLoader` 读这个文件，`ToolFilter` 据此过滤可用工具。规则：

- `allow` 是白名单：只有列出来的工具对这个 Agent 可见。
- `deny` 是黑名单，**永远优先于 allow**——两边都写了，以 deny 为准。
- 文件里可以写 `${ENV_VAR}`，加载时用环境变量替换（适合放 token，不写进工作区）。

这里把 `execute`、`write_file`、`edit_file`、`web_search`、`web_fetch` 全禁了——投标助理不需要任意执行命令和乱写文件，放开只会增加事故面。

这份名单是**按工具名**过滤的。以后每加一个新工具（比如 `06` 篇的 MCP 工具），都得把它写进 `allow`，否则 Harness 看不到——`06` 第五节会踩这个坑，还会教你一个自查办法：启动日志里搜 `tools.json filter applied`，有这一行过滤器才真的跑了。

**和 `04` 的 permission 是什么关系？** 两层不同的门：`tools.json` 决定「工位上摆哪些工具」（可见性），`permissionContext` 决定「摆出来的工具哪些要问人」（执行许可）。先过滤可见，再管执行。

**（4）`skills/bid-review/SKILL.md`：简报的套路**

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

和 `04` 的 csv-exporter 是同一种东西，只是位置不同：那个在 classpath（随应用发布的通用技能），这个在工作区（这个岗位专属的打法）。

「四段齐全，不增不减」「所有金额、分数、日期必须来自工具结果」「风险段落不允许留空」——这类硬要求写在技能里，模型按步骤执行时一条条对照，比堆在提示词里更稳。

**（5）`subagents/`：把专项活儿派出去**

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

**运作方式**：启动时 `AgentSpecLoader` 扫描 `subagents/` 目录，每个 `.md` 文件变成一个可派出的子 Agent：

- **文件名就是子 Agent 的名字**。`description` 必填，主 Agent 靠它决定什么时候委派。
- `tools` 是这个子 Agent 的工具白名单——审核员只拿到三个只读工具，没有提交和写报告的权力。
- `workspace.mode: isolated`：它有**自己独立的会话**，磁盘上会出现 `sub-*` 目录。`shared` 则和主 Agent 共用上下文。
- 子 Agent 的系统提示同样从 `AGENTS.md` 读，**继承同一套行为准则**。

主 Agent 用 `agent_spawn` 派活、`agent_send` 追加指令、`task_output` 取结果。派出去之后，子 Agent 在自己的会话里翻公告、比资质，最后只回传一张复核表。

**好处很实际**：逐条核对资质这种又臭又长的活儿，所有中间过程都留在子 Agent 的上下文里，主 Agent 只收一张表。**这是比压缩更主动的省上下文手段——不让垃圾进家门。**

#### 四、plan 模式：先让它把打算说清楚

`.enablePlanMode()` 背后是 `PlanModeMiddleware`，它给 Agent 三个工具：

| 工具 | 干什么 | 谁批准 |
|---|---|---|
| `plan_enter` | 进入计划状态 | 自动 |
| `plan_write` | 写或改计划 | 自动 |
| `plan_exit` | 计划定稿，**准备开始执行** | **ASK，必须人点头** |

**运作方式**：模型接到复杂任务 → `plan_enter` → 用 `plan_write` 把「查什么、按什么顺序、产出什么」写出来 → `plan_exit` → 撞上 ASK 规则暂停 → 你看到计划、点确认或拒绝 → 确认了才开始真跑工具。

为什么 `plan_exit` 要拦、`plan_write` 不拦？**计划阶段改一百次都没后果，执行的那一步才有。** 拦在「从想到做」的跃迁点上，你有一次完整看清它打算干什么的机会。

`HARNESS_PROMPT` 里那段「任务涉及 3 个以上项目、或需要多步核对时，先用 `plan_enter` 列出计划」就是在告诉它什么时候该用这个模式。

#### 五、上下文压缩：聊得久也不炸

```java
.compaction(CompactionConfig.builder()
        .triggerMessages(10)     // 消息超过 10 条就考虑压缩
        .triggerTokens(10_0000)  // 或 token 超过 100000
        .keepMessages(5)         // 最近 5 条原样保留
        .build())
```

`10_0000` 就是 `100000`，下划线只是 Java 的数字分隔符，看着清楚。

**运作方式**：`CompactionMiddleware` 挂在 `onReasoning` 上——每轮模型推理**之前**先检查：

```text
这一轮 context 的消息数 > 10 或 token > 100000 ？
   │
   ├─ 没超 → 原样放行
   │
   └─ 超了 → ① 先把值得长期保留的事实刷进 MEMORY.md
             ② ConversationCompactor 调一次模型，把较早的消息压成一段摘要
             ③ 摘要存进 AgentState.summary
             ④ 之后的推理只带：系统提示 + summary + 最近 5 条原文
```

注意第 ① 步：**压缩不只是删，还会先捞。** 有价值的事实先存进长期记忆，再压缩，这样信息不是丢了而是换了地方。

**验证**：多聊几轮之后打开 `agent_state.json`，看到 `summary` 字段非空、`context` 不再线性增长，说明压缩真的发生了。

#### 六、完整跑一遍

打开 `http://localhost:8087/chatStream.html?mode=harness`，登录，问：

```text
帮我出一份本周投标简报：有哪些项目值得我们投？要有结论、推荐理由、风险和下一步动作，保存成文件。
```

你应该看到这一串，**每一步都能对上前面的某个机制**：

| 你看到的 | 背后是什么 |
|---|---|
| `plan_enter`，它列出计划 | 第四节：PlanModeMiddleware |
| 弹出确认卡 | 第四节：`plan_exit` 的 ASK 规则 |
| 连续调 `fetch_BiddingNotice_list` → `_detail` → `evaluate_bid_worthiness` | `02`：你的工具 + `bid-review` 技能的步骤 |
| 出现子 Agent 相关事件，磁盘上多出 `sub-*` 目录 | 第三节（5）：AgentSpecLoader |
| `save_report`，返回文件路径 | `02`：写工作区，permission 里配的 ALLOW |

命令行也行：

```bash
HSID=$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$HSID" \
  --data-urlencode "question=帮我出一份本周投标简报，保存成文件" \
  http://localhost:8087/chat/stream/harness
```

**检查产物**：

```bash
ls .agentscope/workspace/reports/
grep -nE "结论摘要|推荐清单|风险与缺口|下一步动作" .agentscope/workspace/reports/*.md
```

四个标题都在，推荐项目带公告编号，金额和得分能在工具返回里找到出处——这份简报才算合格。

#### 七、本篇检查

- [ ] 出现 `plan_enter`，且执行前弹了确认卡
- [ ] 事件流里能看到子 Agent 相关事件，磁盘上出现 `sub-*` 会话目录
- [ ] `reports/` 下新增 md 文件，四段齐全
- [ ] 多轮之后 `agent_state.json` 里 `summary` 非空
- [ ] 重启后报告文件还在，会话还能接着聊
- [ ] 在确认卡点「拒绝」，不会继续执行
