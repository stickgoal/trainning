### 04 给 Agent 立规矩

> 本篇不写新文件，把 `03` 里已经写进去的三块配置看懂、跑通：middleware、skill、permission。
>
> 做完你会看到：它知道今天几号、能把结果导成 CSV、提交投标前会停下来等你点确认。

这三样东西解决的是同一类问题：**Agent 光"能干活"不够，还得"干得对"。** 一个管它知道什么，一个管它怎么干，一个管它敢不敢干。

#### 一、middleware：每次开口前，往它耳朵里塞一句话

**要解决的问题**：模型不知道今天几号。你问「这个项目还有几天截止」，它要么瞎编，要么用训练数据里的某个日期算——因为它确实不知道。

**middleware 是什么**：Agent 执行流程上的一个拦截点。你写过 Spring 的 `Interceptor`——在请求进 Controller 前后插一段自己的逻辑。middleware 是同一个思路，只是插的位置换成了「Agent 调模型的前后」。

`AgentFactory.deadlineMiddleware()` 重写的是 `onSystemPrompt`，意思是「每次框架要组装系统提示词时，先经过我这一道」：

```java
@Override
public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
    String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    return Mono.just(currentPrompt + "\n\n## 当前时间\n今天是 " + now + "。计算投标截止时间剩余天数时以此为准。");
}
```

原来的提示词原样传进来，我们在后面追加一段「今天是 X」，再交回去。**模型每次看到的提示词都是带着当前时间的。**

**为什么不在 `FINDER_PROMPT` 里直接写日期？** 因为写死了明天就错。**凡是"每次调用都可能变"的信息，都不能写进静态提示词，要用 middleware 在运行时拼。**

**其他几个钩子，分别卡在哪**：

| 钩子 | 什么时候触发 | 对应 ReAct 的哪一步 |
|---|---|---|
| `onAgent` | 一次完整的 Agent 调用（你调一次 `call` / `streamEvents`） | 整个循环的外层 |
| `onReasoning` | 每一轮「模型推理」 | **R** |
| `onActing` | 每一轮「执行工具」 | **A**（Act） |
| `onModelCall` | 每一次真正发 HTTP 请求给模型 | R 里面更细的那层 |
| `onSystemPrompt` | 组装系统提示词时 | 循环开始前 |

**钩子的名字就是 ReAct 的两个阶段。** `onReasoning` 卡在「模型想」的前后，`onActing` 卡在「工具做」的前后——你想审查它每次打算调什么工具，就写 `onReasoning`；想给每次工具执行记审计日志，就写 `onActing`。

看一下这几个方法的签名，会发现它们都长这样：

```java
Flux<AgentEvent> onActing(Agent agent, RuntimeContext ctx, ActingInput input,
                          Function<ActingInput, Flux<AgentEvent>> next)
```

最后那个参数 `next` 是「下一个处理器」。你可以调它（放行）、不调（拦截），或者在它前后多做点事。**这和 Spring MVC 的 `HandlerInterceptor.preHandle / postHandle` 是同一个套路**，写过拦截器的话应该很眼熟。

**验证**：问它「今天几号？最近截止的项目是哪天？还剩几天？」日期应该和你电脑一致。

#### 二、skill：把"怎么干活"写成文件，别塞进提示词

**要解决的问题**：导出 CSV 有固定套路——拿数据、拼命令、跑脚本、报路径。写简报也有套路——先查资质、再评估、按四段写。这些全写进系统提示词会怎样？

- 提示词越来越长，**每次调用都要全部发一遍**，贵。
- 99% 的对话用不到其中 90% 的内容，但模型每次都得读一遍，**真正重要的指令被稀释**。

**skill 是什么**：一份 `SKILL.md`，平时模型只看到它的一行简介，**在需要的时候才去读正文**。像一本工具书：书脊上的标题一直在你眼前，具体哪一页是翻到才看。

看 `src/main/resources/skills/csv-exporter/SKILL.md`：

```yaml
---
name: csv-exporter
description: 将结构化数据（JSON 数组或键值对列表）导出为 CSV 文件。当用户要求"导出为 CSV"、"保存成表格文件"或"生成 CSV"时使用。
---
```

这一段叫 frontmatter，**`description` 就是「书脊上的标题」**，模型靠它判断现在该不该翻这本书。所以它要写清「这个技能做什么」和「什么情况下用」——跟 `@Tool` 的 `description` 一个道理。

正文则是操作步骤，教它怎么做：

```bash
python scripts/export_to_csv.py --data '<JSON字符串>' --output <输出路径>
```

装配时就一行：

```java
.skillRepository(new ClasspathSkillRepository("skills"))
```

**和 Tool 的分工**：

| | Tool | skill |
|---|---|---|
| 是什么 | 一个 Java 方法 | 一份 Markdown 文档 |
| 粒度 | **一个动作**（查公告、提交投标） | **一套打法**（导出 CSV 的完整流程） |
| 谁执行 | JVM 跑代码 | 模型读文档，按步骤调 Tool |
| 关系 | 原子能力 | 把多个 Tool 串起来用 |

这个导出技能里就要用到 `ShellCommandTool`（跑 Python）——**一个 skill 往往会用到好几个 Tool。**

两个坑：

- **`skills` 目录必须真实存在**。`ClasspathSkillRepository` 找不到资源会直接抛 `IOException`，整个 Spring 上下文起不来。底座铺好了就有。
- **Windows 上没有 `/tmp`**。技能文档里默认输出路径是 `/tmp/export.csv`，在 Windows 上会被解析成 `C:\tmp\export.csv`。练习时明确告诉它输出到工程目录下。

**验证**：先让它查公告，再说「把刚才这些导出成 CSV，保存到工程根目录的 export.csv」。过程栏应该出现执行 Python 命令的卡片，目录下多出一个 CSV。

#### 三、permission：把关归系统，不归模型自觉

**要解决的问题**：你在提示词里写「提交前请先征得用户同意」，模型大多数时候会照做。但「大多数」在生产环境等于「会出事」——它总有一次会忘，而且你不知道是哪一次。

**permission 是什么**：框架层面的门禁。三档：

| 行为 | 含义 |
|---|---|
| `ALLOW` | 直接放行 |
| `ASK` | **暂停**，等人点了确认才继续 |
| `DENY` | 直接拒绝，模型会收到「此操作被禁止」 |

和提示词的区别：**提示词是"劝"，权限规则是"管"。** 模型可能不听劝，但框架规则它绕不过去——因为执行工具的不是模型，是框架。

本项目的配置在 `AgentFactory.initPermission()`，分三类：

```java
READ_ONLY_TOOLS       → ALLOW   // 查公告、看档案、评估：不改任何东西
WORKSPACE_TOOLS       → ALLOW   // 写简报、写计划：助手本职工作
ORCHESTRATION_TOOLS   → ALLOW   // 派子 Agent、读文件、查任务：自己调度自己

"submit_bid"  → ASK   // 改业务数据，必须人点头
"plan_exit"   → ASK   // 从"写计划"切到"真执行"，必须人点头
```

**为什么只拦这两个？** 想想 `agent_spawn`、`read_file`、`task_list` 这些——它们是助手在调度自己，不改变业务状态，拦下来只会让流程变得难用，用户点确认点到烦。

**该拦的是两类：有业务后果的动作，和阶段跃迁的时刻。** 「提交投标」是前者——一旦提交就撤不回；「计划写完开始执行」是后者——执行前是你最后的机会改方向，执行后它就跑出去了。

#### 四、人工确认是怎么转起来的

整个链路走一遍：

```text
模型想调 submit_bid
  → 框架查权限表：ASK
  → 暂停执行，推出 require_user_confirm 事件（带 replyId 和工具调用参数）
  → SSE 流在这里结束
  → 前端弹出确认卡：显示它想干什么，给你「确认 / 拒绝」
  → 你点了之后，前端 POST /chat/confirm
  → 后端把结果包成一条特殊消息喂回 Agent
  → Agent 从暂停处继续：确认就真跑工具，拒绝就告诉模型"用户不同意"
```

> `06` 篇会把 `submit_bid` 搬到另一个服务里，改名为 `add_bid_record`。到那时这条链路一步不变，只有权限表里的工具名要换——先记住这条链路。

后端恢复的关键代码：

```java
Msg confirmMsg = Msg.builderForRole(MsgRole.USER)
        .textContent("confirm")
        .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))   // ← 框架靠这个认出"这是确认结果"
        .build();
```

**Agent 不是被"唤醒"的，是被"喂了一条新消息"才继续的。** 这条消息长得像用户说的，但 metadata 里装着每个工具调用的确认结果，框架看到这个标记就知道该恢复执行。

想自己用命令行试：

```bash
curl -sN -X POST http://localhost:8087/chat/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$SID\",\"replyId\":\"<replyId>\",\"decisions\":[{\"toolCallId\":\"<call_id>\",\"confirmed\":true}]}"
```

`replyId` 和 `call_id` 从 `require_user_confirm` 事件的 payload 里拿。`confirmed` 填 `false` 就是拒绝。

**重启之后还能不能点确认？** 能，但这里踩过一个真实的坑。

后端有两条找待确认记录的路：

1. **内存表** `pendingConfirms`：事件推过来时顺手存一份，正常情况走这条，最快。
2. **持久化状态**：`findPendingConfirm(...)` 从 `AgentState` 里倒查最后一条待确认的助手消息，把 `replyId` 和工具调用恢复出来。

第一条路重启就没了。如果只有它，你重启服务后点确认，后端会报「没有提供确认信息」——前端明明显示了确认卡，后端却说不认识。所以必须有第二条路。**这又是 `03` 讲的 `stateStore` 在兜底：只要状态在磁盘上，内存里丢什么都不怕。**

#### 五、本篇检查

- [ ] 问日期，回答与当前时间一致
- [ ] 让它导出 CSV，文件真的生成
- [ ] 说「帮我提交 GC-GCG261055X 的投标意向」，弹出确认卡而不是直接提交
- [ ] 点「确认」，日志出现 `[bid] 已提交投标意向`
- [ ] 重新来一次，点「拒绝」，没有提交日志
- [ ] 重启服务后，对历史里那张未处理的确认卡点确认，仍能续跑
