### 05 能扛大活：HarnessAgent 与投标简报

> 本篇结束你能看到：`.agentscope/workspace/reports/` 里多一份四段式简报，是你一句话让它写出来的。
>
> 不用写新的 Java 文件，重点是看懂工作区那五个文件。

#### 一、先体验一下 ReActAgent 的极限

把任务换大一点：「帮我出一份本周投标简报，看看哪些项目值得投」。

这件事要查 20 条公告、逐条取详情、逐个评估、对照资质、最后写成文档。用 `03` 那个 ReActAgent 做，会撞上三面墙：

1. **上下文装不下**。20 条公告原文塞进来，几轮之后就到窗口上限，前面的内容被挤掉，它开始"忘记"自己查过什么。
2. **没有计划**。想到哪做到哪，中途容易跑偏，你也没法在它动手之前纠正方向。
3. **结论停在对话里**。简报是要发给领导的，得是个文件。

HarnessAgent 就是在 Agent 外面加一层工程化外壳来解决这三件事：**工作区、计划模式、上下文压缩**，顺带给了子 Agent 和长期记忆。

#### 二、workspace：给 Agent 一个工位

`WorkspaceInitializer` 在启动时把 `src/main/resources/workspace/` 复制到 `.agentscope/workspace/`（已存在的不覆盖，所以你改过的不会被冲掉）。

里面五样东西：

| 文件 | 作用 | 类比 |
|---|---|---|
| `AGENTS.md` | 身份和行为准则 | 员工手册 |
| `MEMORY.md` | 跨会话的长期记忆 | 工作笔记 |
| `tools.json` | 能用什么、不能用什么 | 工位上的工具箱 |
| `skills/` | 可复用的打法 | 操作规程 |
| `subagents/` | 可以委派的专家 | 能叫来的同事 |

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

注意这几条和 `03` 里的系统提示词是互补的：提示词管「怎么采集」，这里管「怎么做人做事」——先查事实再下结论、数字只引用工具结果、每个推荐都要带公告编号方便回查。

**（2）`MEMORY.md`：三层记忆里的那一层**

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

到这里，课程里三种"记忆"就齐了，别混：

| 层 | 存在哪 | 活多久 |
|---|---|---|
| 短期 | `AgentState.context`，当前会话的对话历史 | 这一轮任务 |
| 中期 | `AgentState.summary`，压缩出来的摘要 | 这个会话 |
| 长期 | `MEMORY.md` 和 `memory/日期.md` | 跨会话，一直在 |

「公司没有机电资质」「截止不足 7 天不放进推荐」这类事实，写在 `MEMORY.md` 里，换会话、重启都还在。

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

`allow` 是白名单，`deny` 是黑名单，**deny 优先**。这里把 `execute`、`write_file`、`edit_file`、`web_search`、`web_fetch` 全禁了——投标助理不需要任意执行命令和乱写文件，放开只会增加事故面。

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

「四段齐全，不增不减」「所有金额、分数、日期必须来自工具结果」「风险段落不允许留空」——这类硬要求写在技能里，比写在提示词里更容易被稳定执行。

> 这个技能在工作区里，`04` 那个 csv-exporter 在 classpath 里。两条通道都能用：classpath 适合随应用发布的通用技能，工作区适合这个岗位专属的打法。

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

几个要点：

- **文件名就是子 Agent 的名字**，`description` 必填，主 Agent 靠它决定什么时候委派。
- `tools` 只给了三个只读工具——审核员不需要提交和写报告的权力。
- `workspace.mode: isolated`：它有独立工作区，不会把主 Agent 的上下文搞乱。

好处很实际：逐条核对资质这种又臭又长的活儿，交给子 Agent 在隔离环境里做，主 Agent 的上下文只接收一张复核表，**这也是省上下文的一种手段**。

#### 三、plan 模式：先让它把打算说清楚

装配里那一行 `.enablePlanMode()` 开了计划模式。相关的三个工具：

- `plan_enter`：进入计划，列出「查什么、按什么顺序、产出什么」
- `plan_write`：写/改计划
- `plan_exit`：计划写完，准备开始执行

`04` 里把 **`plan_exit` 配成了 `ASK`**，所以计划写好后会停下来等你批准。这个设计很关键：**计划阶段可以随便改，执行之前必须人点头**，避免它闷头跑一堆工具、最后给你一个不想要的东西。

#### 四、上下文压缩：聊得久也不炸

```java
.compaction(CompactionConfig.builder()
        .triggerMessages(10)     // 消息超过 10 条就考虑压缩
        .triggerTokens(10_0000)  // 或 token 超过 100000
        .keepMessages(5)         // 最近 5 条原样保留
        .build())
```

`10_0000` 就是 `100000`，下划线只是 Java 的数字分隔符，看着清楚。

触发后，较早的对话会被总结成摘要存进 `AgentState.summary`，最近 5 条保留原文。这样长任务跑到后面，它还记得「我前面查过哪些项目、结论是什么」，而不是把原文全背下来。

**验证**：多聊几轮之后打开 `agent_state.json`，看到 `summary` 字段非空，说明压缩真的发生了。

#### 五、完整跑一遍

打开 `http://localhost:8087/chatStream.html?mode=harness`，登录，问：

```text
帮我出一份本周投标简报：有哪些项目值得我们投？要有结论、推荐理由、风险和下一步动作，保存成文件。
```

你应该看到这一串：

1. `plan_enter`，它列出计划
2. 弹出确认卡（`plan_exit` 的 ASK），你点确认
3. 连续调用 `fetch_BiddingNotice_list` → `fetch_BiddingNotice_detail` → `evaluate_bid_worthiness`
4. 可能派出资质审核子 Agent
5. `save_report`，返回文件路径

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

#### 六、本篇检查

- [ ] 出现 `plan_enter`，且执行前弹了确认卡
- [ ] 事件流里能看到子 Agent 相关事件，磁盘上出现 `sub-*` 会话目录
- [ ] `reports/` 下新增 md 文件，四段齐全
- [ ] 多轮之后 `agent_state.json` 里 `summary` 非空
- [ ] 重启后报告文件还在，会话还能接着聊
- [ ] 在确认卡点「拒绝」，不会继续执行
