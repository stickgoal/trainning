### 03 让 Agent 开口说话

> 本篇结束你能看到：页面上问一句「最近有哪些招标公告」，它一边想一边答，中间真的去调了你写的工具。
>
> 这是整个课程最重要的一篇，8 个文件。但真正要弄懂的只有三个：`AgentFactory`、`ReqUtil`、`ChatController`。

#### 一、装配一个 Agent 只要想清楚三件事

`ReActAgent` 的 builder 能配很多东西，但真正决定行为的是三样：

| 配什么 | 回答的问题 | 本项目怎么配 |
|---|---|---|
| `model` | 用哪个脑子 | OpenAI 兼容接口，指向 Agnes 或 DeepSeek |
| `sysPrompt` | 它是谁、该干什么 | 「你是一名政府采购信息采集员…」 |
| `stateStore` | 对话记在哪 | 存成 JSON 文件，按用户和会话分目录 |

其余的 `toolkit`、`middlewares`、`skillRepository`、`permissionContext` 都是在这三样之上**加能力**的，`04` 会逐个讲。先看三要素。

#### 二、核心装配：AgentFactory

```java
package me.maiz.prepare.agentscopedemo.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.coding.ShellCommandTool;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import org.jetbrains.annotations.NotNull;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

public class AgentFactory {
    public static final String FINDER_PROMPT = """
            你是一名政府采购信息采集员。
            
            职责：
            1. 调用 fetch_BiddingNotice_list 获取招标公告列表（排除中标公告、成交公告、更正公告、终止公告）
            2. 对每条感兴趣的公告调用 fetch_BiddingNotice_detail 获取详情与原文
            3. 输出结构化 JSON 数组，每个元素包含：
               noticeId, title, method, budget, region, purchaser,
               bidDeadline, documentDeadline, contractDurationDays,
               acceptsConsortium, requirements (字符串数组),
               sourceUrl, rawText
            4. 如果用户要求导出，调用csv-exporter技能执行导出操作
            
            要求：requirements 必须逐字引用公告原文，不得改写或概括。
            """;

    public static final String HARNESS_PROMPT =  FINDER_PROMPT+ """

                    作业方式：
                    - 任务涉及 3 个以上项目、或需要多步核对时，先用 plan_enter 列出计划，
                      写清"查什么、按什么顺序、产出什么"，等业务员确认后再执行。
                    - 需要逐条核对资质细节时，可以委派子 Agent 做专项复核，不要自己一口气全查。
                    - 正式简报必须调用 save_report 落盘到工作区 reports 目录，不要只停在对话里。

                    简报结构固定为四段：结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作。
                    """;

    /** 只读工具：读数据不产生业务后果，直接放行。 */
    private static final List<String> READ_ONLY_TOOLS =
            List.of(
                    "company_profile",
                    "session_list",
                    "fetch_BiddingNotice_list",
                    "fetch_BiddingNotice_detail",
                    "evaluate_bid_worthiness",
                    "get_company_profile");

    /** 写工作区不算业务后果，助手本职，放行。 */
    private static final List<String> WORKSPACE_TOOLS =
            List.of("save_report", "plan_enter", "plan_write", "load_skill_through_path");

    /**
     * 内部编排动作：读文件、派子 Agent、查任务。
     *
     * <p>这些是助手自己调度自己，不改变业务状态，拦下来只会让流程变得难用。
     * 真正需要人把关的只有两类：<b>改变业务数据的动作</b>（提交投标）和
     * <b>从计划切到执行的那一刻</b>（plan_exit）。
     */
    private static final List<String> ORCHESTRATION_TOOLS =
            List.of(
                    "agent_spawn",
                    "agent_send",
                    "agent_list",
                    "task_output",
                    "task_list",
                    "task_cancel",
                    "wait_async_results",
                    "list_files",
                    "read_file",
                    "grep_files",
                    "memory_search",
                    "memory_get");



    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore) {

        try {

            PermissionContextState.Builder permissionContextStateBuilder = initPermission();

            return ReActAgent.builder()
                    .name("BiddingFinderAgent")
                    .sysPrompt(FINDER_PROMPT)
                    .toolkit(createToolkit(tools)) // 注册工具
                    .model(agensModel()) // 使用哪个模型
                    .skillRepository(new ClasspathSkillRepository("skills")) // 处理skill
                    .stateStore(agentStateStore)//处理持久化
                    .middlewares(middlewares) // 注册中间件,运行时添加数据
                    .permissionContext(permissionContextStateBuilder.build())
                    .build();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @NotNull
    private static Toolkit createToolkit(List tools) {
        Toolkit toolkit = new Toolkit();
        tools.stream().forEach(toolkit::registerTool);
        toolkit.registerTool(new ShellCommandTool(
                Set.of("python"), null
        ));
        return toolkit;
    }

    private static OpenAIChatModel agensModel() {
        OpenAIChatModel agnesModel = OpenAIChatModel.builder()
                .modelName("agnes-2.5-flash") // 替换为你要用的 Agnes 模型名，如 agnes-3.0-flash
                .baseUrl("https://apihub.agnes-ai.com/v1") // 替换为 Agnes 实际的 API Base URL
                .apiKey(System.getenv("AGNES_API_KEY")) // 从环境变量读取 Key
                .build();
        return agnesModel;
    }

    @NotNull
    private static PermissionContextState.Builder initPermission() {
        PermissionContextState.Builder permissionContextStateBuilder = PermissionContextState.builder().
                mode(PermissionMode.DEFAULT);
        for (String tool : READ_ONLY_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        for (String tool : WORKSPACE_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        for (String tool : ORCHESTRATION_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        // 改业务数据：必须人工点头
        permissionContextStateBuilder.addAskRule("submit_bid", new PermissionRule("submit_bid", null,PermissionBehavior.ASK,"project"));

        // 从"写计划"切到"真执行"的那一刻：这是计划模式唯一该拦的地方
        permissionContextStateBuilder.addAskRule("plan_exit", new PermissionRule("plan_exit", null,PermissionBehavior.ASK,"project"));
        return permissionContextStateBuilder;
    }

//    public static void initOtelTraincing() {
//        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
//                .addSpanProcessor(BatchSpanProcessor.builder(OtlpGrpcSpanExporter.builder().build()).build())
//                .build();
//
//        OpenTelemetrySdk openTelemetry = OpenTelemetrySdk.builder()
//                .setTracerProvider(tracerProvider)
//                .buildAndRegisterGlobal();
//    }


    public static MiddlewareBase deadlineMiddleware() {
        return new MiddlewareBase() {

            @Override
            public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
                LocalDateTime now = LocalDateTime.now();
                String formattedNow = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                return Mono.just(currentPrompt + "\n\n## 当前时间\n今天是 " + formattedNow
                        + "。计算投标截止时间剩余天数时以此为准。");
            }
        };
    }

    public static HarnessAgent harnessFinderAgent(List<MiddlewareBase> middlewares, List<Object> tools, AgentStateStore agentStateStore, String workspace) {
        Toolkit toolkit = createToolkit(tools);
        return HarnessAgent.builder()
                .sysPrompt(HARNESS_PROMPT)
                .middlewares(middlewares)
                .model(agensModel())
                .stateStore(agentStateStore)
                .toolkit(toolkit)
                .permissionContext(initPermission().build())
                .maxIters(40)
                .workspace(workspace) // 添加工作区，用于存放长任务产出的产物
                .enablePlanMode() // 开启计划模式
                .compaction(CompactionConfig.builder()
                        .triggerMessages(10)
                        .triggerTokens(10_0000)
                        .keepMessages(5)
                        .build()) // 上下文压缩
                .build();
    }
}
```

**（1）model：为什么三个参数就能接上一个大模型**

```java
private static OpenAIChatModel agensModel() {
    return OpenAIChatModel.builder()
            .modelName("agnes-2.5-flash")                    // 用哪个模型
            .baseUrl("https://apihub.agnes-ai.com/v1")       // 服务在哪
            .apiKey(System.getenv("AGNES_API_KEY"))          // 凭证，从环境变量读
            .build();
}
```

这里没有「Agnes 专用类」「DeepSeek 专用类」，只有一个 `OpenAIChatModel`。原因是业界有个事实标准：**OpenAI 的接口格式被几乎所有模型厂商兼容了。** 只要对方提供「OpenAI 兼容接口」，换模型就只是换这三个参数。

想用 DeepSeek，就把这个方法整个换成：

```java
private static OpenAIChatModel agensModel() {
    return OpenAIChatModel.builder()
            .modelName("deepseek-chat")
            .baseUrl("https://api.deepseek.com")
            .apiKey(System.getenv("DEEPSEEK_API_KEY"))
            .build();
}
```

其他地方一行不用动。Key 从环境变量读而不是写死，是为了不把密钥提交进代码库。

**（2）sysPrompt：提示词的四段式**

`FINDER_PROMPT` 看着是一段话，其实结构很清楚，每一段都有用：

```text
你是一名政府采购信息采集员。                              ← ① 角色：限定视角，它只从这个岗位出发回答

职责：
1. 调用 fetch_BiddingNotice_list 获取招标公告列表（排除…）  ← ② 有哪些工具、按什么顺序用
2. 对每条感兴趣的公告调用 fetch_BiddingNotice_detail …
3. 输出结构化 JSON 数组，每个元素包含：noticeId, title…    ← ③ 输出格式：字段固定，方便程序处理
4. 如果用户要求导出，调用csv-exporter技能执行导出操作        ← ④ 什么时候用哪个技能

要求：requirements 必须逐字引用公告原文，不得改写或概括。    ← ⑤ 硬约束
```

这就是写系统提示词的通用套路：**角色 → 可用的工具和顺序 → 输出格式 → 硬约束**。

最后那句「不得改写或概括」值得单独说。没有它，模型很容易把公告里的资格要求"润色"一遍——把「须具备市政公用工程施工总承包叁级及以上资质」缩成「需要相关资质」。投标场景下，这四个字的差别可能就是几百万的标能不能投。**凡是不能让模型自由发挥的地方，提示词里要明确写死。**

**（3）stateStore：为什么重启之后对话还在**

```java
.stateStore(agentStateStore)   // 传进来的是 JsonFileAgentStateStore，指向 .agentscope/sessions
```

先说 `AgentState` 是什么：**一个会话的全部记忆。** 里面主要有三样东西——

- `context`：这个会话到目前为止的所有消息（你说的、它说的、工具调了什么、返回了什么）
- `summary`：对话太长时压缩出来的摘要（`05` 讲）
- 一些元信息：版本号、中断标记等

`JsonFileAgentStateStore` 做的事很朴素：**每轮对话结束，把这个对象序列化成 JSON 写到磁盘；下次带着同样的 `userId + sessionId` 来，先从磁盘把它读回来。**

所以「重启不丢」不是什么魔法，就是「存了文件、下次再读出来」。换成 MySQL 版、Redis 版的 `AgentStateStore`，接口一样，只是存的地方不同（`08` 讲）。

**（4）四个扩展点各管什么**

```java
return ReActAgent.builder()
        .name("BiddingFinderAgent")
        .sysPrompt(FINDER_PROMPT)
        .toolkit(createToolkit(tools))                              // 有哪些工具
        .model(agensModel())
        .skillRepository(new ClasspathSkillRepository("skills"))    // 去哪找技能文件
        .stateStore(agentStateStore)
        .middlewares(middlewares)                                   // 调用前后插一段处理
        .permissionContext(permissionContextStateBuilder.build())   // 哪些工具要拦
        .build();
```

| 扩展点 | 管什么 | 类比 | 哪篇讲透 |
|---|---|---|---|
| `toolkit` | Agent 能调用哪些工具 | 给它配哪些手 | `02` |
| `skillRepository` | 去哪个目录找 `SKILL.md` | 操作手册放在哪个书架 | `04` |
| `middlewares` | 每次调模型前后插一段自己的逻辑 | Spring 的拦截器 | `04` |
| `permissionContext` | 哪些工具放行、哪些要问人、哪些禁止 | 门禁规则 | `04` |

`createToolkit` 里除了注册你写的工具，还挂了一个 `ShellCommandTool(Set.of("python"), null)`——**只允许执行 `python` 这一种命令**，是给 CSV 导出技能用的。白名单写死，模型没法借它执行别的东西。

**（5）先照抄的部分**

`harnessFinderAgent(...)` 里的 `.workspace(...)`、`.enablePlanMode()`、`.compaction(...)` 现在照抄就行，`05` 会逐行拆。它们必须在这次一起写上，因为 Spring 要同时装配两个 Agent。

#### 三、把 Agent 交给 Spring：AppConfig

```java
package me.maiz.prepare.agentscopedemo.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.harness.agent.HarnessAgent;
import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import me.maiz.prepare.agentscopedemo.agent.tools.BiddingNoticeTools;
import me.maiz.prepare.agentscopedemo.agent.tools.CompanyProfileTools;
import me.maiz.prepare.agentscopedemo.agent.tools.ReportTools;
import me.maiz.prepare.agentscopedemo.agent.tools.SubmitBidTools;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Paths;
import java.util.List;

@Configuration
public class AppConfig {

    @Value("${app.agentscope.workspace}")
    private String workspace;

    @Bean
    @Qualifier("biddingFinderAgent")
    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools, CompanyProfileTools companyProfileTools) {
        return AgentFactory.bidFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, submitBidTools, companyProfileTools),
                agentStateStore());
    }

    @Bean
    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools, ReportTools reportTools, CompanyProfileTools companyProfileTools) {
        return AgentFactory.harnessFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, submitBidTools, reportTools, companyProfileTools),
                agentStateStore(),
                workspace);
    }

    @Bean
    public MiddlewareBase deadlineMiddleware() {
        return AgentFactory.deadlineMiddleware();
    }

    @Bean
    public AgentStateStore agentStateStore() {
        return new JsonFileAgentStateStore(Paths.get(".agentscope/sessions"));
    }
}
```

这里**一次建了两个 Agent**，区别在挂的工具：

| Bean | 类型 | 挂了什么工具 | 走哪个接口 |
|---|---|---|---|
| `biddingFinderAgent` | ReActAgent | 公告、提交、公司档案 | `/chat/stream` |
| `harnessFinderAgent` | HarnessAgent | 上面三个 + `save_report` | `/chat/stream/harness` |

两者共用同一个 `agentStateStore` 和同一个 `deadlineMiddleware`。

为什么要两个？ReActAgent 负责「你问一句它答一句」的日常交互；HarnessAgent 负责「出一份简报」这种多步骤长任务。**同一个助理，两种工作模式**，前端用 `?mode=harness` 切换，会话 ID 用 `harness_` 前缀区分，避免两个 Agent 写乱同一份状态。

#### 四、多租户隔离就靠这两行

```java
package me.maiz.prepare.agentscopedemo.common;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.harness.agent.gateway.SessionIdUtils;
import me.maiz.prepare.agentscopedemo.exception.AuthException;
import me.maiz.prepare.agentscopedemo.interceptor.JwtInterceptor;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public class ReqUtil {

    public static String getUserId() {
        // 静态获取request
        RequestAttributes requestAttributes = RequestContextHolder.getRequestAttributes();
        if (!(requestAttributes instanceof ServletRequestAttributes attributes)) {
            throw new AuthException("请先登录");
        }

        // 从request中获取userId
        Object userId = attributes.getRequest().getAttribute(JwtInterceptor.CURRENT_USER_ID);
        if (userId == null) {
            throw new AuthException("请先登录");
        }
        return String.valueOf(userId);
    }

   public static RuntimeContext getRuntimeCxt(String sessionId) {
        return RuntimeContext.builder()
                .userId(getUserId())
                .sessionId(sessionId)
                .build();
   }
}
```

```java
RuntimeContext.builder()
        .userId(getUserId())   // 从 JWT 里来，01 篇那条登录链路
        .sessionId(sessionId)  // 前端传的会话号
        .build();
```

**`RuntimeContext` 是「这一次调用是谁、在哪个会话里」的身份证。** 每次调 Agent 都带上它，框架就知道该去 `.agentscope/sessions/<userId>/<sessionId>/` 下读哪份状态、写回哪里。

**隔离不是靠 if 判断实现的，是靠路径实现的。** 张三的 userId 是 1，李四是 2，物理上就在不同目录，想串都串不了。这也是为什么 `01` 里非要有登录——没有 userId，这条路就走不通。

`getUserId()` 是从当前请求的 `request` 属性里取的，那个属性是 `JwtInterceptor` 放进去的。**登录链路和 Agent 之间，就是靠这一个属性接上的。**

#### 五、接上 HTTP：流式接口

```java
package me.maiz.prepare.agentscopedemo.controller;

import cn.hutool.core.util.IdUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.*;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.ToolCallState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.state.AgentState;
import io.agentscope.harness.agent.HarnessAgent;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.common.ReqUtil;
import me.maiz.prepare.agentscopedemo.dto.ChatResponse;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * <p>聊天服务控制器，对接 AgentScope 的 ReActAgent。</p>
 *
 * <h3>三种调用模式</h3>
 * <ol>
 *   <li><b>同步单次</b> — {@link #chat(String, String)}：一次性返回完整回复，阻塞等待 agent 执行完毕。</li>
 *   <li><b>流式 SSE</b> — {@link #chatStream(String, String)}：返回 Flux SSE，前端通过 text_block_delta 做逐字打字机效果。</li>
 *   <li><b>用户确认恢复</b> — {@link #chatConfirm(ConfirmRequest)}：当 agent 遇到 ASK 级别的工具调用权限规则时，AgentScope 内部会抛出 PermissionGate。
 *       本端点接收前端的确认/拒绝决策，把 ConfirmResult 塞回 Msg metadata，让 agent 从 ASKING 状态继续或放弃。</li>
 * </ol>
 *
 * <h3>事件到前端的契约</h3>
 * <p>AgentScope 内部事件类型全是大写枚举（如 TEXT_BLOCK_DELTA），{@link #toSseEvent} 会把它们统一转成小写下划线，
 * 前端 switch-case 直接匹配即可。payload 字段名由 {@link #extractPayload} 定义。</p>
 */
@RestController
@Slf4j
public class ChatController {

    /**
     * 主对话 Agent，负责招投标场景的规划和工具调用编排
     */
    @Autowired
    private  ReActAgent biddingFinderAgent;

    /**
     * AgentEvent → JSON 序列化工具
     */
    @Autowired
    private  ObjectMapper objectMapper;

    @Autowired
    private HarnessAgent harnessAgent;

    /**
     * 待用户确认的工具调用缓存，key 为 replyId。仅在当前 JVM 存活期间有效
     */
    private final Map<String, List<ToolUseBlock>> pendingConfirms = new ConcurrentHashMap<>();



    /**
     * 同步聊天接口：阻塞等待 agent 执行完毕后一次性返回完整回复。
     * 适合简单问答或不需要流式体验的场景。
     */
    @GetMapping("chat")
    public ChatResponse chat(@RequestParam("question") String question,
                             @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("用户问题：{}", question);

        // call() 返回 Mono<Msg>，block() 同步等待最终结果
        Msg msg = biddingFinderAgent.call(question, ReqUtil.getRuntimeCxt(sessionId)).block();
        if (msg == null) {
            return new ChatResponse("assistant", "", List.<ContentBlock>of(), null, sessionId, null, Map.of());
        }
        return ChatResponse.fromMsg(msg, sessionId);
    }

    /**
     * 生成一个新的会话 ID。前端新建会话时先调此接口拿到 sessionId，
     * 再用它发起 chat/stream 请求。
     */
    @GetMapping("/session/new")
    public String newSession() {
        log.info("创建 session，新建 sessionId");
        return IdUtil.nanoId();
    }

    /**
     * <p>流式聊天接口，返回 Server-Sent Events。</p>
     *
     * <h3>SSE 事件格式</h3>
     * <pre>
     * event: event-type              // 小写下划线，如 text_block_delta
     * data: {"type":"...", "payload":{...}, "eventId":"...", "createdAt":"..."}
     * </pre>
     *
     * <h3>典型事件序列</h3>
     * <pre>
     * agent_start → model_call_start → thinking_block_start
     * → thinking_block_delta ×N       → thinking_block_end
     * → model_call_end → text_block_start
     * → text_block_delta ×N           → text_block_end        ← 前端用它做打字机
     * → agent_result (带完整 content) → agent_end
     * </pre>
     *
     * <p>如果 agent 触发了 ASKING 级别的权限规则，中间会插入 require_user_confirm，此时 SSE 流结束，
     * 前端需要调 {@link #chatConfirm(ConfirmRequest)} 恢复执行。</p>
     */
    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@RequestParam("question") String question,
                                                    @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("用户问题：{}，sessionId：{}", question, sessionId);

        return biddingFinderAgent.streamEvents(question, ReqUtil.getRuntimeCxt(sessionId))
                .map(this::toSseEvent)
                // 任何异常（网络、模型、agent 内部错误）都转成 error 事件推给前端，不让流直接断开
                .onErrorResume(handleError("stream error"));
    }

    @GetMapping(value = "/chat/stream/harness", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStreamHarness(@RequestParam("question") String question,
                                                        @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("harness,用户问题：{}，sessionId：{}", question, sessionId);

        return harnessAgent.streamEvents(question, ReqUtil.getRuntimeCxt(sessionId))
                .map(this::toSseEvent)
                .onErrorResume(handleError("harness stream error"))
                ;
    }



    @NotNull
    private Function<Throwable, Publisher<? extends ServerSentEvent<String>>> handleError(String errorMessage) {
        return err -> {
            log.error(errorMessage, err);
            Map<String, Object> errMap = new LinkedHashMap<>();
            errMap.put("type", "error");
            errMap.put("payload", Map.of("message", err.getMessage()));
            try {
                String json = objectMapper.writeValueAsString(errMap);
                return Flux.just(ServerSentEvent.<String>builder().event("error").data(json).build());
            } catch (Exception ex) {
                return Flux.just(ServerSentEvent.<String>builder().event("error").data(err.getMessage()).build());
            }
        };
    }

    /**
     * <p>用户确认/拒绝工具调用，恢复 agent 执行。</p>
     *
     * <p>通过 {@code agentType=harness} 可以让 Harness 任务页的确认恢复 HarnessAgent；
     * 不传时仍恢复原来的 ReActAgent，现有流式聊天行为不变。</p>
     *
     * <h3>两种恢复路径</h3>
     * <ol>
     *   <li><b>内存缓存</b>：优先从 {@link #pendingConfirms} 取 RequireUserConfirmEvent 推过来时存的 ToolUseBlock 列表。
     *       正常 SSE 流没断的话走这条路，最快。</li>
     *   <li><b>持久化状态</b>：如果 pendingConfirms 里没数据（比如 JVM 重启、前端刷新页面、SSE 已断开很久），
     *       就从 AgentScope 的 AgentState 里扫描最后一条 ASKING 状态的 ToolUseBlock 恢复。</li>
     * </ol>
     *
     * <h3>恢复原理</h3>
     * AgentScope 的 ReActAgent 内部在遇到 ASK 规则时会暂停（Flux 结束），并把 pending 的 ToolUseBlock 状态存进 AgentState。
     * 要让它继续，必须构造一个带 {@link Msg#METADATA_CONFIRM_RESULTS} metadata 的 Msg 作为"用户输入"，
     * 里面放每个 ToolUseBlock 对应的 ConfirmResult（confirmed=true/false + 拒绝原因）。
     */
    @PostMapping(value = "/chat/confirm", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatConfirm(@RequestBody ConfirmRequest req) {
        String sessionId = req.sessionId;
        log.info("用户确认 session={}, replyId={}, decisions={}", sessionId, req.replyId, req.decisions);

        String userId = ReqUtil.getUserId();

        //获取到待确认数据
        List<ToolUseBlock> pending = getPending(req, userId, sessionId);
        //根据前端返回， 构建 ConfirmResult 列表
        List<ConfirmResult> confirmResults = constructConfirmResults(req, pending);

        //准备AgentScope需要的确认消息
        Msg confirmMsg = Msg.builderForRole(MsgRole.USER)
                .textContent("confirm")
                .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))
                .build();

        // 发送确认消息给 AgentScope：Harness 任务和普通聊天走各自的 Agent，避免恢复错上下文
        Flux<AgentEvent> eventFlux;
        if ("harness".equalsIgnoreCase(req.agentType)) {
            eventFlux = harnessAgent.streamEvents(confirmMsg, ReqUtil.getRuntimeCxt(sessionId));
        } else {
            eventFlux = biddingFinderAgent.streamEvents(confirmMsg, ReqUtil.getRuntimeCxt(sessionId));
        }
        return eventFlux
                .map(this::toSseEvent)
                .onErrorResume(handleError("confirm stream error"));
    }

    @NotNull
    private static List<ConfirmResult> constructConfirmResults(ConfirmRequest req, List<ToolUseBlock> pending) {
        // 把前端的 decisions（toolCallId → confirmed 布尔）映射成 AgentScope 要的 ConfirmResult 列表
        List<ConfirmResult> confirmResults = new ArrayList<>();
        if (pending != null) {
            Map<String, Boolean> decisionMap = new HashMap<>();
            if (req.decisions != null) {
                for (ConfirmDecision d : req.decisions) {
                    if (d != null && d.toolCallId != null) {
                        decisionMap.put(d.toolCallId, d.confirmed);
                    }
                }
            }
            // 以后端缓存的 pending 列表为准（顺序、完整性由后端保证），用 decisionMap 查表填充决策
            for (ToolUseBlock tb : pending) {
                Boolean confirmed = decisionMap.get(tb.getId());
                boolean decision = confirmed != null && confirmed;
                String reason = decision ? null : "Permission denied by user";
                confirmResults.add(new ConfirmResult(decision, tb, null, reason));
            }
        }
        return confirmResults;
    }

    @Nullable
    private List<ToolUseBlock> getPending(ConfirmRequest req, String userId, String sessionId) {
        List<ToolUseBlock> pending = null;
        // 路径 1：从内存缓存取toolCalls（SSE 正常连接时这条最快）
        if (req.replyId != null) {
            pending = pendingConfirms.remove(req.replyId);
        }

        // 路径 2：从持久化 AgentState 恢复（刷新页面 / 重启 JVM 后兜底）
        if (pending == null || pending.isEmpty()) {
            AgentState state = biddingFinderAgent.getAgentState(userId, sessionId);
            PendingConfirm restored = state == null ? null : findPendingConfirm(state);
            if (restored != null) {
                log.info("从持久化状态恢复待确认工具调用 replyId={}, tools={}",
                        restored.replyId(), restored.toolCalls().size());
                pending = restored.toolCalls();
            }
        }
        return pending;
    }

    /**
     * POST /chat/confirm 的请求体结构
     */
    public static class ConfirmRequest {
        /**
         * 会话 ID
         */
        public String sessionId;
        /**
         * 触发待确认的那一轮 agent 回复 ID，用于从 pendingConfirms 缓存查找
         */
        public String replyId;
        /**
         * 每个工具调用的决策列表
         */
        public List<ConfirmDecision> decisions;
        /**
         * 恢复哪个 Agent：harness = HarnessAgent；留空或其他值 = 原 ReActAgent（默认，兼容旧前端）
         */
        public String agentType;
    }

    /**
     * 单个工具调用的确认决策
     */
    public static class ConfirmDecision {
        /**
         * 对应 ToolUseBlock.getId()
         */
        public String toolCallId;
        /**
         * true = 允许执行，false = 拒绝
         */
        public boolean confirmed;
    }

    /**
     * 从 AgentScope 持久化的 AgentState 中找回最后一条仍处于 ASKING 状态的助手消息。
     *
     * <p>AgentScope 在触发 RequireUserConfirm 时，会把一个 replyId 写进助手消息的 metadata 的
     * {@link Msg#METADATA_CONFIRM_REQUEST_REPLY_ID} 键里。同时，该消息的 content 里会包含
     * ToolCallState.ASKING 的 ToolUseBlock。遍历对话上下文，找最近一条同时满足这两个条件的消息即可。</p>
     *
     * <h3>为什么要倒序遍历？</h3>
     * 对话上下文是按时间升序存的，最新一轮的 ASKING 消息一定在列表末尾，倒序扫第一命中就是目标。
     */
    private PendingConfirm findPendingConfirm(AgentState state) {
        List<Msg> context = state.getContext();
        if (context == null) {
            return null;
        }
        for (int i = context.size() - 1; i >= 0; i--) {
            Msg msg = context.get(i);
            if (msg == null || msg.getRole() != MsgRole.ASSISTANT || msg.getMetadata() == null) {
                continue;
            }
            // 助手消息的 metadata 里有 replyId，是 AgentScope 在触发确认时写进去的
            Object rawReplyId = msg.getMetadata().get(Msg.METADATA_CONFIRM_REQUEST_REPLY_ID);
            if (!(rawReplyId instanceof String replyId) || replyId.isBlank()) {
                continue;
            }
            // 从 content blocks 中筛选出 ASKING 状态的 ToolUseBlock
            List<ToolUseBlock> asking = new ArrayList<>();
            if (msg.getContent() != null) {
                for (ContentBlock block : msg.getContent()) {
                    if (block instanceof ToolUseBlock tb && tb.getState() == ToolCallState.ASKING) {
                        asking.add(tb);
                    }
                }
            }
            if (!asking.isEmpty()) {
                return new PendingConfirm(replyId, asking);
            }
        }
        return null;
    }

    /**
     * 从 AgentState 恢复出的待确认信息
     */
    private record PendingConfirm(String replyId, List<ToolUseBlock> toolCalls) {
    }

    /**
     * 把 AgentScope 内部事件序列化成 SSE 事件。
     *
     * <h3>类型规范</h3>
     * AgentScope 的 {@link AgentEventType#getValue()} 返回的是全大写（如 {@code TEXT_BLOCK_DELTA}），
     * 这里统一 toLowerCase 成小写下划线（如 {@code text_block_delta}），前端直接按这个值做 switch-case。
     *
     * <h3>SSE envelope 结构</h3>
     * <pre>{
     *   "type":       "text_block_delta",   // 小写下划线
     *   "payload":    { ... },              // 由 extractPayload 填充
     *   "eventId":    "uuid-xxx",
     *   "createdAt":  "2025-01-01T00:00:00Z"
     * }</pre>
     */
    private ServerSentEvent<String> toSseEvent(AgentEvent event) {
        String type = event.getType().getValue().toLowerCase();
        Map<String, Object> payload = extractPayload(event);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("type", type);
        envelope.put("payload", payload);
        envelope.put("eventId", event.getId());
        envelope.put("createdAt", event.getCreatedAt());
        try {
            String json = objectMapper.writeValueAsString(envelope);
            return ServerSentEvent.<String>builder().event(type).data(json).build();
        } catch (Exception e) {
            log.error("serialize event error", e);
            // 序列化失败时的兜底：只保留 type，不返回 null 避免 Flux 中断
            return ServerSentEvent.<String>builder().event(type).data("{\"type\":\"" + type + "\"}").build();
        }
    }

    /**
     * <p>按事件类型提取关键字段，作为 SSE envelope 的 payload。</p>
     *
     * <h3>为什么返回 LinkedHashMap？</h3>
     * 保证字段在 JSON 里按插入顺序输出，前端调试面板显示时更直观。
     *
     * <h3>特殊处理</h3>
     * <ul>
     *   <li>{@link RequireUserConfirmEvent} — 除了填充 payload，还会把 ToolUseBlock 列表存进
     *       {@link #pendingConfirms}，给 chatConfirm 接口直接用，避免每次都扫 AgentState。</li>
     *   <li>{@link AgentResultEvent} — 用 {@link Msg#getTextContent()} 而非 {@code getContent()}，
     *       后者返回的是 ContentBlock 列表，直接序列化会变成数组。</li>
     *   <li>{@link ToolCallState} — 是枚举，序列化成 {@code .name()} 字符串。</li>
     * </ul>
     *
     * @param event AgentScope 内部事件
     * @return 可直接 JSON 序列化的 payload 映射
     */
    private Map<String, Object> extractPayload(AgentEvent event) {
        Map<String, Object> p = new LinkedHashMap<>();

        // —— Agent 生命周期 —— //
        // AgentScope 开始执行，前端可用于显示"Agent 启动"卡片、初始化回复气泡
        if (event instanceof AgentStartEvent e) {
            p.put("name", e.getName());
            p.put("sessionId", e.getSessionId());
            p.put("replyId", e.getReplyId());

            // AgentScope 执行完毕（正常结束），SSE 流即将关闭
        } else if (event instanceof AgentEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 模型调用周期 —— //
            // AgentScope 内部向 LLM 发起一次请求，前端通常渲染为"📡 调用模型中..."卡片
        } else if (event instanceof ModelCallStartEvent e) {
            p.put("replyId", e.getReplyId());

            // LLM 请求返回，可能紧接着是 thinking_block 或 text_block 事件
        } else if (event instanceof ModelCallEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 文本输出周期 —— //
            // LLM 开始输出最终回答文本。text_block_start → text_block_delta ×N → text_block_end
            // blockId 用于前端在多 block 场景下识别同一段文本（大部分对话场景只有一个 block）
        } else if (event instanceof TextBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // 前端打字机效果的核心：每次携带一小段增量文本追加到气泡末尾
        } else if (event instanceof TextBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

            // 最后一段文本输出完毕，前端可以结束打字机动画
        } else if (event instanceof TextBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 思考过程（reasoning） —— //
            // 开启了 thinking 能力的模型（如 deepseek-r1、o1）会输出思考过程
            // 思考过程与正式回答是独立的两个 block，前端渲染为可折叠的"💭 思考中"卡片
        } else if (event instanceof ThinkingBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // 思考过程的增量文本，前端实时追加到折叠区域内
        } else if (event instanceof ThinkingBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

            // 思考结束，正式回答（text_block）事件即将开始
        } else if (event instanceof ThinkingBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 工具调用周期 —— //
            // AgentScope 内部决定调用某个工具（tool），前端渲染为"🔧 准备调用 xxx"卡片
            // 此时工具还没真正执行，只是规划好了
        } else if (event instanceof ToolCallStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // 工具调用结束（可能是正常执行完毕，也可能是被用户拒绝执行）
        } else if (event instanceof ToolCallEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // —— 工具结果输出 —— //
            // 工具返回结果，如果结果很长会走 ToolResultTextDeltaEvent 增量推送
        } else if (event instanceof ToolResultStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // 工具结果的文本增量。AgentScope 会把工具返回的长文本切片推送，
            // 前端可以边收边渲染，避免等到完整结果返回才显示
        } else if (event instanceof ToolResultTextDeltaEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("delta", e.getDelta());

            // 工具结果输出完毕。state 表示工具调用的最终状态：
            // SUCCESS — 正常执行；ASKING — 等待用户确认（中间态，随后会触发 RequireUserConfirmEvent）；DENIED — 被用户拒绝
        } else if (event instanceof ToolResultEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("state", e.getState() != null ? e.getState().name() : null);

            // —— 用户确认 —— //
            // AgentScope 触发了 ASK 级别的权限规则，暂停执行等待前端返回确认决策。
            // SSE 流到这里会结束，前端需要渲染确认卡片（列出每个工具的名称和入参），
            // 用户点击"允许"或"拒绝"后，前端调 POST /chat/confirm 恢复 agent 执行。
            //
            // 这里除了填充 payload 给前端展示，还把完整 ToolUseBlock 列表存进 pendingConfirms，
            // chatConfirm 接口会优先从内存取；JVM 重启/刷新页面时走 findPendingConfirm 的 AgentState 扫描兜底。
        } else if (event instanceof RequireUserConfirmEvent e) {
            p.put("replyId", e.getReplyId());
            // 把 ToolUseBlock 展开成扁平的 id / name / input，前端直接渲染
            List<Map<String, Object>> calls = new ArrayList<>();
            if (e.getToolCalls() != null) {
                for (ToolUseBlock tb : e.getToolCalls()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", tb.getId());
                    m.put("name", tb.getName());
                    m.put("input", tb.getInput());
                    calls.add(m);
                }
            }
            p.put("toolCalls", calls);
            if (e.getReplyId() != null && e.getToolCalls() != null) {
                pendingConfirms.put(e.getReplyId(), new ArrayList<>(e.getToolCalls()));
            }

            // AgentScope 处理完用户的确认决策后发出此事件，前端可用于更新卡片状态：
            // 标记哪些工具被允许、哪些被拒绝、拒绝原因是什么
        } else if (event instanceof UserConfirmResultEvent e) {
            p.put("replyId", e.getReplyId());
            List<Map<String, Object>> results = new ArrayList<>();
            if (e.getConfirmResults() != null) {
                for (ConfirmResult cr : e.getConfirmResults()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("confirmed", cr.isConfirmed());
                    if (cr.getToolCall() != null) {
                        m.put("toolCallId", cr.getToolCall().getId());
                        m.put("toolCallName", cr.getToolCall().getName());
                    }
                    m.put("reason", cr.getReason());
                    results.add(m);
                }
            }
            p.put("confirmResults", results);

            // —— 其他辅助事件 —— //
            // HintBlock：AgentScope 内部发出的提示消息，比如"正在规划步骤..."、"已检索到 N 条结果..."
            // hintSource 标记是谁发出的提示（AgentScope 内部模块或自定义扩展）
        } else if (event instanceof HintBlockEvent e) {
            p.put("hint", e.getHint());
            p.put("hintSource", e.getHintSource());

            // Agent 执行完毕，携带最终完整的助手回复 Msg。
            // 注意 getTextContent() 返回拼接后的纯文本，getContent() 返回 ContentBlock 列表不能直接给前端。
            // 前端如果流式 delta 丢了，可通过此事件兜底写入消息气泡。
        } else if (event instanceof AgentResultEvent e) {
            Msg result = e.getResult();
            if (result != null) {
                p.put("role", result.getRole());
                p.put("content", result.getTextContent());
            }

            // ReActAgent 超过最大迭代次数限制（默认 10 轮），
            // 通常意味着 agent 陷入了循环或工具调用没有进展
        } else if (event instanceof ExceedMaxItersEvent e) {
            p.put("replyId", e.getReplyId());
        }
        return p;
    }
}
```

**（1）两种调法：等完再给，还是边跑边给**

```java
// 非流式：等 Agent 全部跑完，一次性返回
Msg msg = biddingFinderAgent.call(question, ctx).block();

// 流式：Agent 每产生一个事件就推一个
biddingFinderAgent.streamEvents(question, ctx).map(this::toSseEvent)
```

`call()` 简单，但大模型生成一段回复要几秒到几十秒，用户对着空白页面等很糟糕。`streamEvents()` 返回一个 `Flux<AgentEvent>`——可以理解成「一个会不断吐出事件的管道」——我们每收到一个事件就推给前端一帧。

这个推送用的是 **SSE（Server-Sent Events）**：一种服务器→浏览器的单向长连接，响应头是 `text/event-stream`，浏览器用 `EventSource` 接收，每来一行 `data:` 就触发一次回调。比 WebSocket 简单，够用。

**（2）`toSseEvent`：把框架的事件翻译成前端能用的 JSON**

```java
String type = event.getType().getValue().toLowerCase();   // 事件名统一小写
envelope.put("type", type);
envelope.put("payload", payload);                          // 事件携带的内容
envelope.put("eventId", event.getId());
envelope.put("createdAt", event.getCreatedAt());
```

框架的 `AgentEvent` 是个 Java 对象，浏览器不认识。`toSseEvent` 把它拍平成固定结构的 JSON，`extractPayload` 再按事件类型挑出有用字段。**前端只需要认 `type`，按类型取 `payload` 里的东西渲染。**

**（3）你会看到哪些事件，前端拿它们干什么**

| 事件 | 含义 | 前端拿它干什么 |
|---|---|---|
| `agent_start` | 这一轮开始 | 显示「助手启动」卡片 |
| `model_call_start` | 要去问模型了 | 显示「调用模型中…」 |
| `thinking_block_delta` | 推理模型的思考过程（如果模型支持） | 折叠面板里实时滚动 |
| `text_block_delta` | 模型吐出的一小段文字 | **打字机效果的核心**，追加到气泡末尾 |
| `tool_call_start` | 模型决定调工具，带工具名和参数 | 渲染「🔧 调用 fetch_BiddingNotice_list」卡片 |
| `tool_result_end` | 工具执行完，结果回灌 | 更新卡片为「完成」 |
| `require_user_confirm` | 撞到需要人工确认的操作，暂停 | **弹出确认卡**（`04` 讲） |
| `agent_end` | 这一轮结束 | 关闭加载动画 |

**（4）ReAct 循环，用一个问题完整走一遍**

现在把所有东西串起来。假设你问：**「陕西有哪些招标公告？我们够格吗？」**

```text
第 1 轮
  模型收到：系统提示词 + 工具菜单 + 你的问题
  模型输出：「调 fetch_BiddingNotice_list，region=陕西」       ← 事件：model_call_start → tool_call_start
  框架执行你的 Java 方法，查到 3 条公告                       ← 事件：tool_result_end
  3 条公告作为"工具结果"追加进 context

第 2 轮
  模型收到：上面全部 + 3 条公告
  模型输出：「对这 3 条分别调 evaluate_bid_worthiness」          ← 事件：tool_call_start ×3 → tool_result_end ×3
  3 张评分表追加进 context

第 3 轮
  模型收到：上面全部 + 3 张评分表
  模型输出：一段文字「陕西有 3 个项目，其中 XX 推荐投标，得分 92…」  ← 事件：text_block_delta ×N → agent_end
  这一轮没有再调工具，模型认为可以回答了，循环结束
```

**每一轮模型看到的东西都在变长**，因为它把前面所有工具结果都带着。这就是「上下文」，也是为什么聊久了要压缩。

什么时候停？两种情况：模型觉得信息够了直接回答；或者转了太多次撞上 `maxIters` 被强制停下，防止它无限绕圈。

**（5）大文件怎么读**

这个类 500 多行，重点读三段：

1. `chatStream(...)`：上面那三行，Agent 怎么接上 SSE。
2. `toSseEvent(...)` 和 `extractPayload(...)`：事件怎么变成前端能用的 JSON。
3. `findPendingConfirm(...)`：重启后怎么把待确认状态从磁盘找回来，`04` 讲为什么需要它。

剩下的 `chat(...)` 是非流式版本，`ConfirmRequest` / `ConfirmDecision` 只是参数对象，扫一眼即可。

#### 六、剩下三个小文件

```java
package me.maiz.prepare.agentscopedemo.dto;

import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;

import java.util.List;
import java.util.Map;

public record ChatResponse(
        String role,
        String answer,
        List<ContentBlock> blocks,
        String messageId,
        String sessionId,
        String timestamp,
        Map<String, Object> metadata
) {

   public static ChatResponse fromMsg(Msg msg, String sessionId) {
        String role = msg.getRole() != null ? msg.getRole().name().toLowerCase() : null;
        return new ChatResponse(
                role,
                msg.getTextContent(),
                msg.getContent(),
                msg.getId(),
                sessionId,
                msg.getTimestamp(),
                msg.getMetadata());
    }

}
```

`ChatResponse` 是非流式接口的返回结构。注意 `fromMsg` 里把消息的 `metadata` 也带上了——**后面 HITL 确认框要用的 `replyId` 就藏在 metadata 里**，丢了它，历史记录里的确认卡就显示不出来。

```java
package me.maiz.prepare.agentscopedemo.config;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

public class SseDataFilter extends Filter<ILoggingEvent> {

    @Override
    public FilterReply decide(ILoggingEvent event) {
        String msg = event.getFormattedMessage();
        if (msg != null && msg.startsWith("SSE data:")) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }
}
```

`SseDataFilter` 和 SSE 本身无关，它是一个 **logback 日志过滤器**。流式输出时框架会打很多 `SSE data: ...` 的调试日志，几十行一秒，把真正的业务日志淹掉。这个过滤器把这些行丢掉不打印，控制台才看得清。

```java
package me.maiz.prepare.agentscopedemo.controller;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.state.AgentState;
import io.agentscope.core.state.AgentStateStore;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.common.ReqUtil;
import me.maiz.prepare.agentscopedemo.dto.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@Slf4j
@RequestMapping("session")
public class ChatHistoryController {
    @Autowired
    private AgentStateStore agentStateStore;

    @Autowired
    private ReActAgent biddingFinderAgent;

    //todo 这个最好自己维护
    @GetMapping("/list")
    public Set<String> sessionList(){
        log.info("sessionList");
        Set<String> strings = agentStateStore.listSessionIds(ReqUtil.getUserId());

        return strings;
    }

    @GetMapping("/{sessionId}")
    public List<ChatResponse> chatHistory(@PathVariable String sessionId){
        log.info("chatHistory:{}", sessionId);
        AgentState agentState = biddingFinderAgent.getAgentState(ReqUtil.getUserId(), sessionId);
        if(agentState == null){
            return List.of();
        }

        return agentState.getContext().stream()
                .map(msg -> ChatResponse.fromMsg(msg, sessionId))
                .filter(r -> "user".equals(r.role()) || "assistant".equals(r.role()) || "bot".equals(r.role()))
                .collect(Collectors.toList());
    }

}
```

`ChatHistoryController` 提供两个接口，**正好让你看见 `stateStore` 是怎么被用的**：

- `/session/list`：直接注入 `AgentStateStore`，调 `listSessionIds(userId)` 列出这个用户有哪些会话。
- `/session/{id}`：调 `biddingFinderAgent.getAgentState(userId, sessionId)` 把状态读回来，取出 `context` 里的消息，只留用户和助手的，返回给前端。

注意它**没有自己维护一张「会话表」**——会话列表就是 `stateStore` 里存的那堆文件。这也是为什么重启后会话还在。

```java
package me.maiz.prepare.agentscopedemo.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 首次启动时把课程自带的 workspace 模板复制到运行目录。
 *
 * <p>只复制不存在的文件：学员改了 `AGENTS.md` 或 `MEMORY.md`，
 * 重启不会被覆盖——这是"工作区是 agent 自己的资产"的直接体现。
 */
@Component
public class WorkspaceInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceInitializer.class);

    private static final List<String> TEMPLATES =
            List.of(
                    "AGENTS.md",
                    "MEMORY.md",
                    "tools.json",
                    "skills/bid-review/SKILL.md",
                    "subagents/qualification-auditor.md");

    @Value("${app.agentscope.workspace}")
    private String workspace;

    @Override
    public void afterPropertiesSet() throws IOException {
        Path root = Paths.get(workspace).toAbsolutePath().normalize();
        for (String relative : TEMPLATES) {
            Path target = root.resolve(relative);
            if (Files.exists(target)) {
                continue;
            }
            ClassPathResource resource = new ClassPathResource("workspace/" + relative);
            if (!resource.exists()) {
                continue;
            }
            Files.createDirectories(target.getParent());
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, target);
            }
            log.info("[workspace] 初始化 {} -> {}", relative, target);
        }
    }
}
```

`WorkspaceInitializer` 是给 Harness 准备工作区的：启动时把 `src/main/resources/workspace/` 下的模板复制到 `.agentscope/workspace`，**已存在的文件不覆盖**（所以你改过的不会被冲掉）。`05` 讲工作区时它会再出场。

#### 七、跑起来

```bash
export AGNES_API_KEY=你的key      # 或 DEEPSEEK_API_KEY
mvn spring-boot:run
```

> PowerShell：`$env:AGNES_API_KEY="你的key"`

打开 `http://localhost:8087/chatStream.html`，登录后问：

```text
陕西有哪些招标公告？我们够格吗？
```

**你应该看到**：右侧过程栏先出现「调用模型」，接着「🔧 调用 fetch_BiddingNotice_list」卡片，然后几张 `evaluate_bid_worthiness` 卡片，最后气泡里开始打字。**对照上面第（4）节的三轮，一张卡片对应一轮。**

命令行看原始事件流更清楚：

```bash
SID=$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=陕西有哪些招标公告？我们够格吗？" \
  http://localhost:8087/chat/stream | head -60
```

盯着输出找 `tool_call_start` → `tool_result_end` → `model_call_start` 这个序列，那就是 ReAct 在转。

#### 八、验证隔离和持久化

```bash
# 状态文件真的存在吗
ls .agentscope/sessions/*/*/agent_state.json

# 打开看看里面是什么
cat .agentscope/sessions/1/$SID/agent_state.json | head -50

# 重启服务，再拉一次会话列表
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/list
```

打开那个 JSON，你会看到 `context` 里一条条消息——你的问题、模型的工具调用、工具返回——**这就是模型每次「记忆」的全部来源**，没有任何黑魔法。

重启后还能列出刚才那个会话、历史消息还在，就说明 `stateStore` 配对了。再注册第二个账号问一句，看 `.agentscope/sessions/` 下是不是多了一个新的用户目录。

#### 九、本篇检查

- [ ] 页面能流式输出，过程栏出现工具调用卡片
- [ ] 事件流里能看到 `tool_call_start` 和 `tool_result_end`，且能对上 ReAct 的轮次
- [ ] `.agentscope/sessions/<userId>/<sessionId>/agent_state.json` 存在，里面有 `context`
- [ ] 重启后会话不丢
- [ ] 第二个账号看不到第一个账号的会话

> 如果模型回「我没有查询公告的能力」，先查工具有没有注册进 `Toolkit`（`AppConfig` 里那个 `List.of(...)`），再查 Key 有没有设上。
