# saa-demo — Spring AI Alibaba ReactAgent / Agent Skill 演示 + 电商智能客服业务场景

基于 **Spring Boot 3.5.3 + Spring AI 1.1.2 + Spring AI Alibaba 1.1.2.3** 的 Agent 开发演示工程。

> 版本对齐关系：spring-ai-alibaba 采用 `A.B.C.D` 四位版本号，`A.B.C` 与所基于的 Spring AI 版本严格对齐。
> 本项目 `1.1.2.3` 基于 Spring AI `1.1.2`，要求 Spring Boot `>= 3.5.0 and < 4.0.0`，因此选用 **Spring Boot 3.5.3**。
> 环境要求：JDK 17+、Maven 3.6.3+。

## 一、工程内容

| 模块 | 位置 | 说明 |
| --- | --- | --- |
| ReactAgent 基础演示 | `DemoAgentConfig#reactDemoAgent` + `DemoController` | 最小 ReAct 循环：模型自主决定何时调用工具（时间查询 / 数学计算），支持多轮记忆 |
| Agent Skill 演示 | `resources/skills/*` + `SkillsAgentHook` + `DemoController` | 渐进式披露：模型先看到技能清单，按需 `read_skill` 加载 SKILL.md 全文；含 `multi-lang-scripts` 多语言脚本示例（Python / Java / Shell / Node.js） |
| 真实业务场景 | `CustomerServiceAgent` + `CustomerServiceAgentController` | 电商智能客服：订单 / 物流 / 退款 / 商品工具 + 售后政策 / 优惠计算技能 |
| 多工作流编排演示 | `workflow/*` + `WorkflowController` | 七种 Agent 工作流（高级封装版）：顺序 / 条件 / 循环 / Supervisor / Plan-Execute / 并行 / HITL，详见 [docs/workflow-guide.md](docs/workflow-guide.md) |

## 二、快速开始

### 1. 配置 API Key

DashScope（阿里云百炼）API Key 通过环境变量注入：

```powershell
# Windows PowerShell
$env:AI_DASHSCOPE_API_KEY="sk-你的key"
```

```bash
# Linux / macOS
export AI_DASHSCOPE_API_KEY="sk-你的key"
```

也可在 `application.yml` 中直接修改 `spring.ai.dashscope.api-key`（不推荐提交到仓库）。

### 2. 启动

```bash
mvn spring-boot:run
```

或打包后运行：

```bash
mvn package
java -jar target/saa-demo-1.0.0.jar
```

### 3. 体验 API

#### (1) ReactAgent 基础演示

```bash
curl -X POST http://localhost:8080/api/demo/react \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"demo-1","message":"现在几点了？顺便帮我算一下 (128+799)*2"}'
```

第二轮不重复信息，体验 threadId 多轮记忆：

```bash
curl -X POST http://localhost:8080/api/demo/react \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"demo-1","message":"那再减去 100 等于多少？"}'
```

#### (2) Agent Skill 演示（渐进式披露）

```bash
# 命中 after-sale-policy 技能：模型会先 read_skill 再按政策回答
curl -X POST http://localhost:8080/api/demo/skills \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"demo-2","message":"7天无理由退货的运费谁承担？笔记本电脑适用吗"}'

# 命中 promotion-calculator 技能
curl -X POST http://localhost:8080/api/demo/skills \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"demo-2","message":"满1000减100和品类券可以叠加吗？"}'

# 命中 multi-lang-scripts 技能：演示技能捆绑 Python/Java/Shell/Node.js 四种等价脚本
curl -X POST http://localhost:8080/api/demo/skills \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"demo-2","message":"帮我统计一下 README.md 的行数、单词数和字符数"}'

# 查看技能注册中心已加载的技能（第一层元数据）
curl http://localhost:8080/api/demo/skills
```

#### (3) 电商智能客服（真实业务场景）

```bash
# Agent 能力概览
curl http://localhost:8080/api/agent/info

# 订单查询（Agent 自动调用订单工具）
curl -X POST http://localhost:8080/api/agent/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"帮我查一下订单 SO20261015001 的状态和金额"}'

# 物流跟踪
curl -X POST http://localhost:8080/api/agent/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"这个订单现在到哪了？什么时候能到"}'

# 退款申请（背后是带业务规则的退款服务）
curl -X POST http://localhost:8080/api/agent/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"订单 SO20261015003 的鞋子尺码不合适，我要退款"}'

# 售后政策（命中 after-sale-policy 技能）
curl -X POST http://localhost:8080/api/agent/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"食品类支持7天无理由吗？退款多久到账"}'

# 优惠计算（命中 promotion-calculator 技能）
curl -X POST http://localhost:8080/api/agent/chat \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"订单 SO20261015001 用了满1000减100后最终应付多少钱"}'

# 流式对话（SSE）
curl -N -X POST http://localhost:8080/api/agent/chat/stream \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"user-1001","message":"介绍一下你们的保修政策"}'
```

#### (4) 多工作流编排（七种模式，需 API Key）

> 高级封装版：每个工作流由 SAA 预置/自定义 Flow Agent 构成，子步骤为 LLM 调用。
> 详细用法、常见坑与选型见 [docs/workflow-guide.md](docs/workflow-guide.md)。

```bash
# 工作流目录
curl http://localhost:8080/api/workflow

# ① 顺序：订单履约流水线（SequentialAgent，子 Agent 顺序执行）
curl -X POST http://localhost:8080/api/workflow/sequential-order \
  -H "Content-Type: application/json" \
  -d '{"input":{"orderId":"SO20261019001","amount":1055,"coupon":100}}'

# ② 条件：金额 > 5000 转人工，否则自动通过（FlowAgent + buildConditionalGraph）
curl -X POST http://localhost:8080/api/workflow/conditional-routing \
  -H "Content-Type: application/json" \
  -d '{"input":{"orderId":"SO20261019002","amount":5499,"category":"笔记本电脑"}}'

# ③ 循环：物流轮询直到签收或超时（FlowAgent + buildLoopGraph）
curl -X POST http://localhost:8080/api/workflow/logistics-poll-loop \
  -H "Content-Type: application/json" \
  -d '{"input":{"orderId":"SO20261019001","maxRounds":8}}'

# ④ Supervisor：总控分派订单/物流/优惠工人（ReactAgent + AgentTool）
curl -X POST http://localhost:8080/api/workflow/supervisor-dispatch \
  -H "Content-Type: application/json" \
  -d '{"input":{"input":"帮我查订单 SO20261019001 的状态和金额"}}'

# ⑤ Plan-Execute：大额退款失败→重规划为转人工→完成（自定义 FlowAgent）
curl -X POST http://localhost:8080/api/workflow/plan-execute-refund \
  -H "Content-Type: application/json" \
  -d '{"input":{"issue":"笔记本有问题我要退款","orderId":"SO20261019002","amount":5499}}'

# ⑥ 并行：支付/拣货/优惠并行后汇合（ParallelAgent + MergeStrategy）
curl -X POST http://localhost:8080/api/workflow/parallel-fulfillment \
  -H "Content-Type: application/json" \
  -d '{"input":{"orderId":"SO20261019001","amount":1055,"coupon":100,"needWarehouse":true}}'

# ⑦ Human-in-the-Loop：启动（模型发起退款，停在人工审批前）
curl -X POST http://localhost:8080/api/workflow/hitl/start \
  -H "Content-Type: application/json" \
  -d '{"input":{"orderId":"SO20261019002","amount":5499,"reason":"尺码不合适"}}'

# ⑦ 提交人工决策，从审批点继续执行
curl -X POST http://localhost:8080/api/workflow/hitl/resume \
  -H "Content-Type: application/json" \
  -d '{"threadId":"上一步返回的threadId","approved":true,"comment":"情况属实，同意退款"}'

# ⑦ 查询待审批快照
curl http://localhost:8080/api/workflow/hitl/上一步的threadId
```

## 三、模拟业务数据

无需数据库，内置以下模拟数据（`MockDataService`）：

| 用户 | 订单号 | 状态 | 金额 | 说明 |
| --- | --- | --- | --- | --- |
| U1001 | SO20261015001 | 已发货 | ¥1055 | 耳机×1 + 咖啡×2，带完整物流轨迹 |
| U1001 | SO20261015002 | 已签收（16天前） | ¥5499 | 笔记本，超过 5000 元退款转人工；无理由退货已超期 |
| U1002 | SO20261015003 | 已付款待发货 | ¥459 | 跑鞋，低于 5000 元可自动退款 |
| U1002 | SO20261015004 | 待付款 | ¥297 | T恤×3，不可退款（会触发业务规则拦截） |

## 四、核心实现说明

### 1. ReactAgent（ReAct 循环）

```java
ReactAgent agent = ReactAgent.builder()
        .name("customer-service-agent")
        .model(chatModel)                       // DashScope ChatModel
        .methodTools(orderTools, ...)           // 扫描 @Tool 注解的 Spring Bean 注册工具
        .hooks(skillsAgentHook)                 // 挂载技能系统
        .systemPrompt(SYSTEM_PROMPT)
        .saver(new MemorySaver())               // 会话记忆
        .build();

// 同步：完整「推理→工具→观察」循环后一次性返回
AssistantMessage reply = agent.call(message, RunnableConfig.builder().threadId(sessionId).build());

// 流式：逐段输出
Flux<Message> chunks = agent.streamMessages(message, config);
```

要点：
- **工具定义**：在 Spring Bean 方法上加 `@Tool(description = ...)`，通过 `methodTools(bean...)` 注册（内部走 `ToolCallbacks.from()`）。
- **多轮记忆**：`MemorySaver` 按 `RunnableConfig.threadId` 隔离会话；换一个 threadId 就是一段全新对话。生产环境可替换为 Redis/MySQL 持久化 Saver。
- **流式输出**：`streamMessages()` 返回模型增量，SSE 推送时过滤空片段与工具中间态。

### 2. Agent Skill（渐进式披露）

技能是带 YAML front matter 的 Markdown 目录：

```
src/main/resources/skills/
├── after-sale-policy/
│   └── SKILL.md          # name + description 元数据 + 政策正文
├── promotion-calculator/
│   └── SKILL.md          # 计算流程、叠加规则、示例
└── multi-lang-scripts/
    ├── SKILL.md          # 多语言脚本技能说明 + 使用规则
    └── scripts/          # 同一功能（文本统计）的四种语言等价实现
        ├── text_stats.py     # Python 3
        ├── TextStats.java    # Java（JDK 11+ 单文件源码直接运行）
        ├── text_stats.sh     # Shell（bash）
        └── text_stats.js     # Node.js
```

```java
SkillRegistry registry = ClasspathSkillRegistry.builder().classpathPath("skills").build();
SkillsAgentHook hook = SkillsAgentHook.builder().skillRegistry(registry).build();
```

工作流程（三层渐进式披露）：
1. 启动时只把技能的 **name + description** 注入系统提示，模型知道「有什么技能」；
2. 用户问题命中某技能时，模型调用 `read_skill(name)` 工具加载 SKILL.md 全文；
3. 模型按 SKILL.md 中的流程/规则组织回答。

除 SKILL.md 外，技能目录还可以捆绑 `scripts/` 可执行脚本（见 `multi-lang-scripts` 技能：
同一功能提供 Python / Java / Shell / Node.js 四种语言实现，模型按运行环境选择版本执行，
四种实现输入输出口径完全一致）。

与 LangChain4j 的差异：SAA 中 **Tools 走 `.tools()/methodTools()`，Skills 走 `.hooks()`**，两套体系独立。

### 3. 技能加载策略（`AgentConfig#skillRegistry`）

- 配置了 `saa.skills.directory` 且目录存在 → `FileSystemSkillRegistry`（开发期改 SKILL.md 即时生效）；
- 否则 → `ClasspathSkillRegistry`（classpath:skills/，IDE 与 jar 包均可运行，1.1.2.x 已修复 jar 内加载问题）。

### 4. 真实业务闭环

```
用户提问
  → ReactAgent 推理
    → 调用业务工具（OrderTools / LogisticsTools / RefundTools / ProductTools）
      → MockDataService / RefundService（含业务规则校验：状态机、7天时限、金额分级）
    → 或 read_skill 加载售后政策 / 优惠计算技能
  → 基于真实数据 + 政策口径生成回复
```

退款业务规则示例（`RefundService`）：
- 待付款 / 已取消 / 退款中的订单不可重复申请；
- 已签收订单申请 7 天无理由时校验签收时间是否超期；
- 金额 ≤ 5000 元自动退款，> 5000 元转人工审核。

### 5. 多工作流编排（`workflow` 包，高级封装版）

七种工作流全部基于 SAA **Agent Framework 高级封装**构建（预置 Flow Agent +
自定义 `FlowAgent` + 内置 Hook），不手写节点与边；子步骤为 LLM 调用，
执行需要 API Key。完整用法、常见坑与选型见 [docs/workflow-guide.md](docs/workflow-guide.md)：

| 模式 | 实现类 | 核心 API | 场景 |
| --- | --- | --- | --- |
| 顺序 Sequential | `SequentialOrderFlowAgent` | `SequentialAgent.subAgents()` | 订单履约：校验→计价→开票→通知 |
| 条件 Conditional | `ConditionalRoutingFlowAgent` | `FlowAgent` + `buildConditionalGraph` | 订单审核按金额分流自动/人工 |
| 循环 Loop | `LogisticsPollLoopAgent` | `FlowAgent` + `buildLoopGraph` | 物流轮询直到签收/超时 |
| Supervisor | `SupervisorDispatchAgent` | `ReactAgent` + `AgentTool` | 总控分派订单/物流/优惠工人 |
| Plan-Execute | `PlanExecuteRefundAgent` | 自定义 `FlowAgent`（planner→executor⇄replanner） | 退款失败→重规划→转人工 |
| 并行 Fan-out/Fan-in | `ParallelFulfillmentAgent` | `ParallelAgent` + `MergeStrategy` | 支付/拣货/优惠并行后汇合 |
| Human-in-the-Loop | `HumanInTheLoopRefundAgent` | `ReactAgent` + `HumanInTheLoopHook` | 大额退款执行前人工审批 |

最小骨架（顺序模式，其余模式见指南第四节）：

```java
ReactAgent step1 = ReactAgent.builder()
        .name("step1").model(chatModel)
        .description("……").instruction("……{input}……")
        .outputKey("step1_output")            // 写入 State，供后续占位符引用
        .build();
SequentialAgent agent = SequentialAgent.builder()
        .name("my-flow")
        .subAgents(List.of(step1, step2, step3))   // 顺序执行，无需画边
        .build();
agent.invoke(jsonInput);                            // → Optional<OverAllState>
```

**分层选型原则**：预置模式（顺序/并行/路由/Supervisor）→ 自定义 `FlowAgent`
（条件/循环/Plan-Execute）→ 裸图 `StateGraph`（流程完全自定义，`asNode()`
可把智能体嵌为节点）。常见坑（1.1.2.3 无 `SupervisorAgent`、循环退出解析
LLM 文本不可靠、自循环竞态、同名图污染等 10 条）集中在指南第五节。

## 五、测试

```bash
# 无 API Key 可跑：模拟数据 + 退款业务规则 + 工作流装配/纯逻辑（共 17 个用例）
mvn test -Dtest='MockDataServiceTest,WorkflowWiringTest,WorkflowLogicTest'

# 全量（需真实 Key）：三个 Agent 装配 + 端到端对话 + 七种工作流 invoke
$env:AI_DASHSCOPE_API_KEY="sk-真实key"; mvn test
```

工作流测试分三层：**装配层**（`WorkflowWiringTest`：七个 Bean + 目录，build() 只搭图不调模型）、
**逻辑层**（`WorkflowLogicTest`：条件阈值、循环轮次解析、计划修订等纯函数）、
**端到端**（`WorkflowIntegrationTest`：各模式 invoke 冒烟 + HITL 三段式，`@EnabledIfEnvironmentVariable` 门控）。

## 六、目录结构

```
saa-demo/
├── pom.xml                                    # Spring Boot 3.5.3 + spring-ai 1.1.2 + saa 1.1.2.3
├── docs/
│   └── workflow-guide.md                      # 工作流实战指南（用法/常见坑/选型）
└── src/
    ├── main/
    │   ├── java/com/demo/saa/
    │   │   ├── SaaDemoApplication.java
    │   │   ├── config/
    │   │   │   ├── AgentConfig.java           # SkillRegistry + SkillsAgentHook + 客服 Agent
    │   │   │   └── DemoAgentConfig.java       # ReactAgent 演示 + Skill 演示 Agent
    │   │   ├── agent/
    │   │   │   ├── CustomerServiceAgent.java  # 业务门面：会话管理 + 同步/流式
    │   │   │   └── tools/                     # @Tool 业务工具（订单/物流/退款/商品/演示）
    │   │   ├── controller/
    │   │   │   ├── CustomerServiceAgentController.java
    │   │   │   └── DemoController.java
    │   │   ├── domain/                        # Order / Product / LogisticsTrace / Refund ...
    │   │   ├── service/                       # MockDataService + RefundService（业务规则）
    │   │   ├── workflow/                      # 多工作流编排演示（高级封装版，见 docs/workflow-guide.md）
    │   │   │   ├── WorkflowDemo.java          #   统一接口（name/description/run）
    │   │   │   ├── WorkflowSupport.java       #   JSON 输入序列化 + State 读取辅助
    │   │   │   ├── WorkflowConfig.java        #   七个工作流 Bean + 目录
    │   │   │   ├── WorkflowController.java    #   /api/workflow/* REST 入口
    │   │   │   ├── dto/                       #   请求 DTO
    │   │   │   ├── sequential/                #   ① SequentialOrderFlowAgent（SequentialAgent）
    │   │   │   ├── conditional/               #   ② ConditionalRoutingFlowAgent（buildConditionalGraph）
    │   │   │   ├── loop/                      #   ③ LogisticsPollLoopAgent（buildLoopGraph）
    │   │   │   ├── supervisor/                #   ④ SupervisorDispatchAgent（ReactAgent + AgentTool）
    │   │   │   ├── planexecute/               #   ⑤ PlanExecuteRefundAgent（自定义 FlowAgent）
    │   │   │   ├── parallel/                  #   ⑥ ParallelFulfillmentAgent（ParallelAgent）
    │   │   │   └── hitl/                      #   ⑦ HumanInTheLoopRefundAgent（HumanInTheLoopHook）
    │   │   └── dto/
    │   └── resources/
    │       ├── application.yml
    │       └── skills/                        # Agent Skill（SKILL.md）
    │           ├── after-sale-policy/SKILL.md
    │           ├── promotion-calculator/SKILL.md
    │           └── multi-lang-scripts/        # 多语言脚本示例
    │               ├── SKILL.md
    │               └── scripts/               # text_stats.py / TextStats.java / text_stats.sh / text_stats.js
    └── test/java/com/demo/saa/
        ├── service/MockDataServiceTest.java   # 9 个业务规则单元测试
        ├── workflow/                          # 工作流测试：装配/逻辑（无 Key）+ 端到端（需 Key）
        └── agent/AgentWiringTest.java         # 装配 + 端到端（需 Key）
```

## 七、常见问题

1. **`InvalidApiKey` / HTTP 401**：`AI_DASHSCOPE_API_KEY` 未设置或无效；Key 需开通百炼（DashScope）服务。
2. **模型选择**：`spring.ai.dashscope.chat.options.model` 默认 `qwen-plus`，可按账号权限换 `qwen-max`（复杂推理）或 `qwen-turbo`（快省）。
3. **调试**：将 `logging.level.com.alibaba.cloud.ai.graph` 调到 `DEBUG` 可看到图节点流转与工具调用细节。
4. **换模型供应商**：`ReactAgent.builder().model(...)` 接受任意 Spring AI `ChatModel`（OpenAI / Ollama 等），替换 Bean 即可。
