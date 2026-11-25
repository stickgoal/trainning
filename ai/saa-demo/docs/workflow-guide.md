# Spring AI Alibaba 工作流（Workflow）实战指南

> 面向 SAA 1.1.2.x（本项目锁定 1.1.2.3）的 Agent 工作流编排。
> 本文覆盖：API 层次与选型、七种模式的用法、常见坑、典型场景。
> 对应代码：`src/main/java/com/demo/saa/workflow/`（高级封装版演示）。

---

## 一、先搞清楚：SAA 的三层 API

SAA（spring-ai-alibaba）的 Agent 能力分三层，**从上手难度递增、控制力也递增**：

| 层次 | 是什么 | 什么时候用 |
| --- | --- | --- |
| **① Agent Framework（高级封装）** | `ReactAgent` + Flow Agent 家族（`SequentialAgent` / `ParallelAgent` / `LlmRoutingAgent` / 自定义 `FlowAgent`）+ 内置 Hook | 多智能体分工协作、常见编排模式，**几行代码搞定，不用碰图** |
| **② Hook / Interceptor** | `SkillsAgentHook`、`SummarizationHook`、`ModelCallLimitHook`、`HumanInTheLoopHook`、`AgentTool` 等 | 给 Agent 加横切能力（技能、限额、人工审批、子 Agent 即工具） |
| **③ Graph 引擎（StateGraph）** | `StateGraph` / `CompiledGraph` / `OverAllState` / `Command` / `addConditionalEdges` | 流程完全自定义：条件扇出、循环熔断、断点恢复、代码级可控节点 |

**本项目的 workflow 包全部用第 ①② 层实现**（即「高级封装版」）；
早期版本用第 ③ 层裸图实现过同样的七种模式，两者可对照学习
（对照结论见第六节）。

> 一句话选型：**能用预置模式就别造轮子；预置满足不了再下沉到图引擎；图引擎里也随时可以用 `ReactAgent.asNode()` 把智能体当节点**——三层是渐变关系，不是二选一。

---

## 二、七种工作流速查

| # | 模式 | 高级封装写法 | demo 位置（包） | 业务场景 |
| --- | --- | --- | --- | --- |
| 1 | 顺序 Sequential | `SequentialAgent.subAgents(List.of(a,b,c))` | `sequential/` | 订单履约：校验→计价→开票→通知 |
| 2 | 条件 Conditional | 自定义 `FlowAgent` + `FlowGraphBuilder.buildConditionalGraph` | `conditional/` | 订单审核：金额>5000 转人工，否则自动通过 |
| 3 | 循环 Loop | 自定义 `FlowAgent` + `FlowGraphBuilder.buildLoopGraph` | `loop/` | 物流轮询：直到签收或超轮次熔断 |
| 4 | Supervisor | `ReactAgent` + `AgentTool`（子 Agent 即工具） | `supervisor/` | 客服总控分派订单/物流/优惠工人 |
| 5 | Plan-Execute | 自定义 `FlowAgent`（planner→executor⇄replanner→report） | `planexecute/` | 退款申请：失败步骤重规划为转人工 |
| 6 | 并行 Fan-out/Fan-in | `ParallelAgent` + `mergeOutputKey`/`MergeStrategy` | `parallel/` | 支付/拣货/优惠三路并行后汇合 |
| 7 | Human-in-the-Loop | `ReactAgent` + `HumanInTheLoopHook` | `hitl/` | 大额退款执行前人工审批 |

统一入口：`POST /api/workflow/{name}`（body：`{"input": {...}}`），
HITL 是三段式（start / resume / state），详见第四节。

---

## 三、环境准备

```powershell
# Windows PowerShell
$env:AI_DASHSCOPE_API_KEY="sk-你的key"
```

```bash
# Linux / macOS
export AI_DASHSCOPE_API_KEY="sk-你的key"
```

```bash
mvn spring-boot:run
```

> **重要前提**：高级封装版的每个子步骤都是 **LLM 调用**，
> 没有 Key 时工作流无法执行（装配测试除外，见第七节）。
> 这与裸图版「无 Key 可跑」是本质差异——LLM 驱动换来的是
> 「开放式任务的处理能力」，代价是成本、延迟与不确定性。

---

## 四、逐模式用法

### 1. 顺序：SequentialAgent

```java
ReactAgent validate = ReactAgent.builder()
        .name("order_validator").model(chatModel)
        .description("校验订单参数")
        .instruction("输入 JSON：{orderId, amount}。请校验……")
        .outputKey("validate_output")     // 写入 State 的键
        .build();
ReactAgent price = ReactAgent.builder()
        .instruction("已知校验结论：{validate_output}，请计算……")  // 占位符引用前序输出
        .outputKey("price_output")
        .build();

SequentialAgent agent = SequentialAgent.builder()
        .name("sequential-order")
        .subAgents(List.of(validate, price, invoice, notify))   // 顺序执行
        .build();
agent.invoke("{\"orderId\":\"SO1\",\"amount\":1055}");
```

要点：
- 前者结果通过 `outputKey` 入 State，后者用 `{outputKey}` 占位符读取——**不用手写任何边**；
- 每个子 Agent 的 `description` 要写清楚，Supervisor/Routing 模式靠它选人；
- 输入统一是字符串（demo 里把 Map 序列化成 JSON 传入）。

### 2. 条件：FlowAgent + buildConditionalGraph

预置模式里没有「代码谓词条件路由」（`LlmRoutingAgent` 是**模型**路由），
用自定义 FlowAgent 三步搞定：

```java
public class ConditionalRoutingFlowAgent extends FlowAgent {
    @Override
    protected StateGraph buildSpecificGraph(FlowGraphBuilder.FlowGraphConfig config) {
        return FlowGraphBuilder.buildConditionalGraph(config, condition, trueAgent, falseAgent);
    }
    // Builder 继承 FlowAgentBuilder<T, Self>，提供 build() 与 self()
}

// condition 是 Predicate<Map<String,Object>>，读的是 State（输入在 "input" 键）
Predicate<Map<String, Object>> highRisk = state -> {
    Object input = state.get("input");
    return input instanceof String s && parseAmount(s) > 5000;
};
```

适用：分流规则确定（金额/等级/类型），要**可单测、零额外模型调用**。
规则本身模糊时才用 `LlmRoutingAgent`。

### 3. 循环：FlowAgent + buildLoopGraph

```java
return FlowGraphBuilder.buildLoopGraph(config, exitCondition, maxIterations);
// exitCondition: Predicate<Map<String,Object>>；maxIterations: 熔断上限
```

退出条件读的是子 Agent 写入 State 的 `outputKey`。**必须双保险**：
业务条件（已签收）+ 轮次熔断（maxIterations），两者缺一不可
（详见坑 #2）。

### 4. Supervisor：ReactAgent + AgentTool

> **版本注意**：1.1.2.3 的 jar 里**没有** `SupervisorAgent` 类
> （官方文档里的 SupervisorAgent 属于更新版本）。本版本 Supervisor 的
> 标准实现就是「总控 ReactAgent + 若干 AgentTool」：

```java
ReactAgent orderWorker = ReactAgent.builder().name("order_worker")
        .description("订单查询工人：……").outputKey("order_worker_output").build();

AgentTool orderTool = AgentTool.builder()
        .agent(orderWorker).description("查询订单状态与金额。输入：订单号").build();

ReactAgent supervisor = ReactAgent.builder()
        .name("supervisor-dispatch")
        .systemPrompt("你是总控，可调用三个工人工具……")
        .tools(orderTool, logisticsTool, promoTool)   // 子 Agent 即工具
        .build();
```

总控由模型自主决定调用哪个工人、是否继续派活，是**多步循环**路由；
想要单次路由用 `LlmRoutingAgent`。

### 5. Plan-Execute：自定义 FlowAgent

没有预置的 Plan-Execute，用 FlowAgent 完全手搭（demo：`planexecute/`）：

```
START → planner → executor ⇄ replanner → report → END
```

- `planner`/`report`：`ReactAgent.asNode()`——智能体直接作为图节点；
- `executor`/`replanner`：`AsyncCommandAction`——节点内「读状态→调模型→
  写状态→`Command(goto, update)` 决定下一跳」，把执行与路由放同一个节点，
  规避条件边异步读状态的竞态（裸图版的踩坑记录，见坑 #4）。

### 6. 并行：ParallelAgent

```java
ParallelAgent agent = ParallelAgent.builder()
        .name("parallel-fulfillment")
        .subAgents(List.of(payment, warehouse, coupon))   // 同时处理相同输入
        .mergeOutputKey("fulfillment_summary")            // 汇合到哪个键
        .mergeStrategy(new ParallelAgent.DefaultMergeStrategy())
        .build();
```

- 内置三种合并策略：`DefaultMergeStrategy`（各 outputKey 收拢成 Map）、
  `ConcatenationMergeStrategy`（文本拼接）、`ListMergeStrategy`（列表）；
- 需要**条件扇出**（只并行部分分支）时，预置的 ParallelAgent 不支持，
  改用自定义 FlowAgent 手搭（裸图版 demo 的 `MultiCommand` 写法可参考）。

### 7. Human-in-the-Loop：ReactAgent + HumanInTheLoopHook

```java
HumanInTheLoopHook hook = HumanInTheLoopHook.builder()
        .interactionHandler(myHandler)              // 人工交互处理器
        .toolConfigs(List.of(ToolConfig.builder()
                .toolName("submit_refund").build())) // 哪些工具需审批
        .build();

ReactAgent agent = ReactAgent.builder()
        .systemPrompt("……先用 submit_refund 提交退款申请……")
        .tools(refundTool)                          // Spring AI FunctionToolCallback
        .hooks(List.of(hook))
        .build();
```

REST 化的三段式交互（demo：`hitl/HumanInTheLoopRefundAgent`）：

| 端点 | 作用 |
| --- | --- |
| `POST /api/workflow/hitl/start` | 后台线程执行 Agent；命中审批点登记 pending 并**立即返回**（不挂起 HTTP） |
| `POST /api/workflow/hitl/resume` | 提交 `approved/comment`，唤醒阻塞的交互处理器 |
| `GET /api/workflow/hitl/{threadId}` | 查询快照（waiting_human / completed） |

Hook 支持 approve / edit / reject 三种决策；交互处理器在 Web 场景
自定义实现（demo 的 `RestHumanInteractionHandler`：pending 登记 +
`CompletableFuture` 阻塞 + 决策唤醒）。

---

## 五、常见坑（按踩坑频率排序）

### 坑 1：以为高级封装「不需要 Key」——每个子步骤都是 LLM 调用

Flow Agent 的 `subAgents` 是 ReactAgent，`invoke` 必然调模型。
后果：无 Key 不能跑、有 token 成本、有秒级延迟、结果有不确定性。
**对策**：流程固定、要可控可测的环节（计价、风控、对账）别塞进
Flow Agent 的节点，放到工具里或下沉到图引擎代码节点；
测试用 `@EnabledIfEnvironmentVariable` 门控（见 demo 的
`WorkflowIntegrationTest`）。

### 坑 2：循环退出条件解析 LLM 自由文本——不可靠

`buildLoopGraph` 的 `exitCondition` 读的是子 Agent 的 `outputKey` 文本。
模型一次格式漂移（少一个分号、多一句话）就会导致退出条件失效，
循环空转到熔断。**对策**：
- instruction 里**强制固定输出格式**（demo：`轮次:N;状态:xxx`）；
- 熔断上限必须设（`maxIterations`）；
- 生产上把「轮次/状态」放进工具或代码节点，别解析自然语言。

### 坑 3：1.1.2.3 没有 SupervisorAgent

官方在线文档（1.1.2.2+ 版本）里的 `SupervisorAgent` 不在 1.1.2.3 的
jar 中，直接 import 会编译失败。**对策**：用 `ReactAgent + AgentTool`
实现等效 Supervisor（release notes 明确这是该版本的标准模式），
或升级到含 `SupervisorAgent` 的版本。

### 坑 4：自循环 + 条件边 = 状态合并竞态（图引擎层）

在 `StateGraph` 里用 `addConditionalEdges` 让节点回到自身时，边动作
异步读取节点刚写入的状态，存在合并竞态（裸图版 demo 实测：循环多跑
一轮、trace 丢失一条）。**对策**：路由决策收进节点内部，用
`Command(goto, update)` 自路由（demo 的 executor/replanner 即此写法）。

### 坑 5：Command 节点不能再加同源普通边

`addNode(id, AsyncCommandAction, mappings)` 内部已注册条件边；
若再 `addEdge(同一源, ...)`，两条边合并成 parallel 边，编译期触发
引擎 NPE（`Edge.validate` 按 `EdgeValue.id()` 分组，条件边的 id 为 null）。
**对策**：Command 的路由完全由 `goto` 表达，别再画边。

### 坑 6：同名图多实例互相污染

引擎内部存在按图名/节点名的静态状态，同一 JVM `new` 多个同名图
（测试里每个方法新建实例）会导致含环的图循环多跑一轮。
**对策**：图名加实例唯一后缀。生产里每个模式只有一个 Bean，
影响主要在测试。

### 坑 7：断点恢复时未注册的键会丢

`OverAllState.input()`（检查点恢复时用）只应用「显式注册了
KeyStrategy」的键，仅依赖 `defaultStrategy` 的键恢复后消失。
**对策**：做 HITL/断点恢复时，把全部状态键显式注册
（`ReplaceStrategy`/`AppendStrategy`）。

### 坑 8：占位符与 outputKey 约定

- `{input}` = Agent 的输入字符串；`{outputKey}` = 前序子 Agent 写入
  State 的值；子 Agent 的 `description` 是 Supervisor/Routing 选人的
  唯一依据，必须写具体；
- 两个子 Agent 用同一个 `outputKey` 会互相覆盖（Replace 语义），
  需要累积用 `AppendStrategy`（图引擎层）。

### 坑 9：并行合并策略选错

三个子 Agent 输出都是长文本时用 `ConcatenationMergeStrategy` 会得到
一坨；需要结构化汇总用 `DefaultMergeStrategy`（Map）或自定义
`MergeStrategy`（实现 `merge(mergedState, state)`）。

### 坑 10：API 签名以 jar 为准，文档可能超前

官方在线文档更新快于发布版（如 SupervisorAgent）。拿不准时：
解压 `spring-ai-alibaba-agent-framework` jar 看类是否存在
（`agent/flow/agent/`、`agent/hook/`），或让 IDE 直接补全。
demo 中标注了「编译校准提示」的位置（HITL 的 Hook/Handler 部分）
按实际签名微调即可，交互模型不变。

---

## 六、典型使用场景与选型

| 场景特征 | 推荐模式 | 理由 |
| --- | --- | --- |
| 步骤固定的业务流程（履约、对账、结算） | 顺序 Sequential | 结构即代码；每步可单独换 Agent |
| 规则确定的分流（金额/等级/类型） | 条件 FlowAgent（代码谓词） | 确定、可单测、零额外调用 |
| 规则模糊的分流（意图不清） | `LlmRoutingAgent` | 让模型按 description 选人 |
| 反复重试直到成功（轮询、审批重试） | 循环 buildLoopGraph + 熔断 | 退出条件 + maxIterations 双保险 |
| 多工种协作、步骤动态决定 | Supervisor（AgentTool） | 模型自主派活，多步循环 |
| 开放式任务、步骤事后才明确 | Plan-Execute 自定义 FlowAgent | 计划可修订，失败可重规划 |
| 互相独立的子任务 | 并行 ParallelAgent | 扇出 + 合并策略 |
| 不可逆动作（退款、支付、删库） | HITL（HumanInTheLoopHook） | 人工审批是最后一道闸 |

组合示例（电商售后全景，即本项目客服 Agent 的演进方向）：

```
用户请求
  → LlmRoutingAgent 粗分流（售后 / 物流 / 商品）
    → 售后分支：Plan-Execute（查单→核政策→提交退款）
      → submit_refund 命中 HumanInTheLoopHook（金额>5000）
        → 人工 approve → 执行 + notify；reject → 告知用户
```

---

## 七、测试策略（三层）

| 层 | 测试 | 需要 Key | 内容 |
| --- | --- | --- | --- |
| 装配层 | `WorkflowWiringTest` | 否 | 七个 Bean 装配、目录接口、元数据（build() 只搭图不调模型） |
| 逻辑层 | `WorkflowLogicTest` | 否 | 条件阈值、循环轮次解析、计划修订等纯函数 |
| 端到端 | `WorkflowIntegrationTest` | **是** | 各模式 invoke 冒烟 + HITL 三段式（`@EnabledIfEnvironmentVariable` 门控） |

```bash
mvn test -Dtest='WorkflowWiringTest,WorkflowLogicTest'          # 无 Key 可跑
$env:AI_DASHSCOPE_API_KEY="sk-..."; mvn test                    # 全量（含端到端）
```

---

## 八、与裸图版（StateGraph）的对照

同一批七种模式，早期用裸图实现过（git 历史可查），对照结论：

| 维度 | 高级封装版（当前） | 裸图版 |
| --- | --- | --- |
| 代码量 | 每个模式一个 builder 链 | 每个模式 200+ 行（节点+边+策略+恢复） |
| 无 Key 可跑 | 否（LLM 驱动） | 是（纯代码节点） |
| 可测试性 | 端到端需 Key；逻辑层可单测 | 全量可单测、逐步断言 |
| 开放性任务 | 强（模型理解自由输入） | 弱（节点逻辑写死） |
| 精细控制 | 中（asNode/Command 可下沉） | 强（完全掌控每个边） |
| 引擎坑 | 少（预置模式已封装） | 多（同名图污染、Command 边冲突、恢复丢键、自循环竞态） |

**结论**：默认用高级封装；当「步骤固定 + 要无 Key 可测 + 要完全可控」
（如教学演示、核心资金流程）时下沉裸图。两种实现在 git 历史中互为参考。
