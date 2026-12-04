### 04 给 Agent 立规矩

> 本篇不写新文件，把 `03` 里已经写进去的三块配置看懂、跑通：middleware、skill、permission。
>
> 做完你会看到：它知道今天几号、能把结果导成 CSV、提交投标前会停下来等你点确认。

#### 一、middleware：每次开口前，往它耳朵里塞一句话

**要解决的问题**：模型不知道今天几号。你问「这个项目还有几天截止」，它要么瞎编，要么用训练数据里的某个日期算。

`AgentFactory.deadlineMiddleware()` 干的事就是在每次调模型之前，往系统提示词后面追加一段：

```java
@Override
public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
    String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    return Mono.just(currentPrompt + "\n\n## 当前时间\n今天是 " + now + "。计算投标截止时间剩余天数时以此为准。");
}
```

注意是**运行时拼接**，不是把日期写死在 `FINDER_PROMPT` 里——写死的话，明天它就错了。

**什么时候该用 middleware**：凡是「每次调用都要动态注入的东西」，比如当前时间、当前用户身份、租户配置、灰度开关。除了 `onSystemPrompt`，还有 `onModelCall`、`onReasoning`、`onActing`、`onAgent` 几个钩子，分别卡在调模型、思考、执行动作、整个 Agent 生命周期的不同位置。

**验证**：问它「今天几号？最近截止的项目是哪天？还剩几天？」日期应该和你电脑一致。

#### 二、skill：把"怎么干活"写成文件，别塞进提示词

**要解决的问题**：导出 CSV 这种活儿有固定套路——拿数据、拼命令、跑脚本、报路径。全写进系统提示词，提示词会越来越长，而且大部分时候用不上。

skill 就是一份 `SKILL.md`，模型**在需要的时候才去读**。看 `src/main/resources/skills/csv-exporter/SKILL.md` 的开头：

```yaml
---
name: csv-exporter
description: 将结构化数据（JSON 数组或键值对列表）导出为 CSV 文件。当用户要求"导出为 CSV"、"保存成表格文件"或"生成 CSV"时使用。
---
```

`description` 决定了模型什么时候会想起这个技能，跟 `@Tool` 的 description 一个道理。正文则是操作步骤，教它执行：

```bash
python scripts/export_to_csv.py --data '<JSON字符串>' --output <输出路径>
```

装配时就一行：

```java
.skillRepository(new ClasspathSkillRepository("skills"))
```

**和 Tool 的分工**：Tool 是「一个动作」，skill 是「一套打法」。一个 skill 里往往会用到好几个 Tool（这个技能就要用 `ShellCommandTool` 跑 Python）。

两个坑：

- **`skills` 目录必须真实存在**。`ClasspathSkillRepository` 找不到资源会直接抛 `IOException`，整个 Spring 上下文起不来。底座铺好了就有。
- **Windows 上没有 `/tmp`**。技能文档里写的默认输出路径 `/tmp/export.csv`，在 Windows 上会被解析成 `C:\tmp\export.csv`。练习时明确告诉它输出到工程目录下，比如「导出到 `export.csv`」。

**验证**：先让它查公告，再说「把刚才这些导出成 CSV，保存到工程根目录的 export.csv」。过程栏应该出现执行 Python 命令的卡片，目录下多出一个 CSV。

#### 三、permission：把关归系统，不归模型自觉

**要解决的问题**：你在提示词里写「提交前请先征得用户同意」，模型大多数时候会照做——但"大多数时候"在生产环境等于"会出事"。

权限规则把这件事变成**框架强制**的。本项目的配置在 `AgentFactory.initPermission()`：

- 一大批只读工具、工作区工具、编排工具 → `ALLOW`，直接放行。
- **`submit_bid` → `ASK`**：改业务数据，必须人点头。
- **`plan_exit` → `ASK`**：从「写计划」切到「真执行」的那一刻，必须人点头。

为什么只拦这两个？因为 `agent_spawn`、`read_file`、`task_list` 这些是助手自己调度自己，不改变业务状态，拦下来只会让流程难用。**该拦的是"产生后果"和"阶段跃迁"，不是所有动作。**

#### 四、人工确认是怎么转起来的

整个链路走一遍：

```text
模型想调 submit_bid
  → 权限系统判定 ASK，暂停执行
  → 推出 require_user_confirm 事件（带 replyId 和工具调用参数）
  → 前端弹出确认卡：确认 / 拒绝
  → 你点了之后，前端 POST /chat/confirm
  → 后端把确认结果包成一条 USER 消息，metadata 里带 METADATA_CONFIRM_RESULTS
  → Agent 从暂停处继续跑
```

后端恢复的关键代码：

```java
Msg confirmMsg = Msg.builderForRole(MsgRole.USER)
        .textContent("confirm")
        .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))
        .build();
```

想自己用命令行试：

```bash
curl -sN -X POST http://localhost:8087/chat/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$SID\",\"replyId\":\"<replyId>\",\"decisions\":[{\"toolCallId\":\"<call_id>\",\"confirmed\":true}]}"
```

`replyId` 和 `call_id` 从 `require_user_confirm` 事件的 payload 里拿。`confirmed` 填 `false` 就是拒绝。

**重启之后还能不能点确认？** 能。`ChatController.findPendingConfirm(...)` 会从持久化的会话状态里倒查最后一条待确认的助手消息，把 `replyId` 和工具调用恢复出来。因为内存里那张 `pendingConfirms` 表重启就没了，光靠它，重启后点确认会报「没有提供确认信息」。这是真实踩过的坑。

#### 五、本篇检查

- [ ] 问日期，回答与当前时间一致
- [ ] 让它导出 CSV，文件真的生成
- [ ] 说「帮我提交 GC-GCG261055X 的投标意向」，弹出确认卡而不是直接提交
- [ ] 点「确认」，日志出现 `[bid] 已提交投标意向`
- [ ] 重新来一次，点「拒绝」，没有提交日志
- [ ] 重启服务后，对历史里那张未处理的确认卡点确认，仍能续跑
