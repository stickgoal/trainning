### ReActAgent 基本使用（三）：Agent 装配与流式调用

> 一句话定位：把模型、提示词、工具、状态存储、权限装进一个 `ReActAgent`，再让 `ChatController` 把内部事件变成浏览器能逐字显示的 SSE 流。
>
> 主线任务：`mvn spring-boot:run` 后，用 curl 看到 `tool_call_start` → `tool_result_end` → `text_block_delta` 的完整事件序列。
>
> 本段课时：2 ｜ 前置：`03B-领域模型与工具落地.md`

#### 一、先看清整体装配图

```mermaid
flowchart TD
    A["HTTP 请求 + JWT"] --> B["JwtInterceptor 写入 userId"]
    B --> C["ChatController"]
    C --> D["ReqUtil.getRuntimeCxt(sessionId)"]
    D --> E["RuntimeContext(userId, sessionId)"]
    E --> F["ReActAgent.streamEvents(question, ctx)"]
    F --> G["AppConfig 装配的 Bean"]
    G --> H["model: OpenAIChatModel"]
    G --> I["sysPrompt: FINDER_PROMPT"]
    G --> J["toolkit: 6 个 @Tool + ShellCommandTool"]
    G --> K["stateStore: JsonFileAgentStateStore"]
    G --> L["skillRepository: ClasspathSkillRepository"]
    G --> M["middlewares: deadlineMiddleware"]
    G --> N["permissionContext: ALLOW / ASK 规则"]
    F --> O["Flux&lt;AgentEvent&gt;"]
    O --> P["toSseEvent → SSE"]
    P --> Q["前端 chatStream.html 打字机 + 工具卡片"]
```

#### 二、分步实操

##### 1、步骤 5：装配 Agent 与流式 Controller

（1）**目标**

让 `/chat`、`/chat/stream`、`/session/new`、`/session/list`、`/chat/confirm` 全部可用。

（2）**现在缺什么**

现在有工具、有数据、有登录，但**没有把它们串起来的运行时**。模型不知道有哪些工具、不知道自己是谁、不知道聊过什么、也不知道哪些动作要请示人。

（3）**操作**

下面 9 个文件请逐个新建。

**文件 1：`common/ReqUtil.java`**（负责：把 HTTP 请求里的身份变成 Agent 的隔离键）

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
        // 静态获取 request
        RequestAttributes requestAttributes = RequestContextHolder.getRequestAttributes();
        if (!(requestAttributes instanceof ServletRequestAttributes attributes)) {
            throw new AuthException("请先登录");
        }

        // 从 request 中获取 userId（由 JwtInterceptor 写入）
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

> 这是全课程**最重要的一行隔离键**：`userId + sessionId`。`JsonFileAgentStateStore` 的目录就是 `.agentscope/sessions/<userId>/<sessionId>/`。换用户 = 换目录，天然隔离。

**文件 2：`dto/ChatResponse.java`**（负责：同步接口与历史接口的出参）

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

> 七个字段一个都不能少。特别是 `blocks` 与 `metadata`：`blocks` 让前端能渲染 thinking / tool_use，`metadata` 里带着 HITL 的 `replyId`（`agentscope_confirm_request_reply_id`），刷新页面后确认卡才能恢复。这两处是真实踩过的坑，删了前端就会「历史消息空白 / 确认框消失」。

**文件 3：`config/SseDataFilter.java`**（负责：别让 SSE 数据刷爆控制台）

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

**文件 4：`src/main/resources/logback-spring.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>

    <property name="LOG_PATTERN"
              value="%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%thread] %logger{36} - %msg%n"/>

    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <filter class="me.maiz.prepare.agentscopedemo.config.SseDataFilter"/>
        <encoder>
            <pattern>${LOG_PATTERN}</pattern>
        </encoder>
    </appender>

    <logger name="io.agentscope" level="debug"/>
    <logger name="io.agentscope.core.model.transport" level="info"/>

    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
    </root>

</configuration>
```

> `SseDataFilter` 与这个 XML 必须**同时**落地：XML 里写了 `filter class=...`，类不存在时 logback 会报错（不一定阻断启动，但日志会脏）。

**文件 5：`config/WorkspaceInitializer.java`**（负责：首次启动把工作区模板复制到运行目录；原理在第 4 章讲）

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
 * 只复制不存在的文件：学员改了 AGENTS.md 或 MEMORY.md，重启不会被覆盖
 * ——这是"工作区是 agent 自己的资产"的直接体现。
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

**文件 6：`controller/ChatHistoryController.java`**（负责：会话列表与历史消息）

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

> 注意 `listSessionIds(userId)` 与 `getAgentState(userId, sessionId)` 都带 `userId`——**隔离是存储层做的，不是前端过滤的**。前端 Harness 页按 `harness_` 前缀筛自己的会话，那只是展示层 convenience。

**文件 7：`config/AppConfig.java`**（负责：把两个 Agent 声明成 Spring Bean）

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
                agentStateStore(), toolRegistar);
    }

    @Bean
    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools, ReportTools reportTools, CompanyProfileTools companyProfileTools) {
        return AgentFactory.harnessFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, submitBidTools, reportTools, companyProfileTools),
                agentStateStore(),
                toolRegistar, workspace);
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

> **两个 Bean 必须一起落地**：`ChatController` 同时 `@Autowired` 了它们，少一个 Spring 就起不来。`harnessFinderAgent` 的原理在第 4 章讲，现在原样写入。
>
> 另一个细节：两个 Agent **共用同一个 `AgentStateStore`**。所以前端给 Harness 会话加 `harness_` 前缀，避免 `userId + sessionId` 撞车污染上下文——这是「同一份存储、两种用法」的真实工程约束。

**文件 8：`agent/AgentFactory.java`**（负责：核心 API 全在这里）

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
     * 真正需要人把关的只有两类：改变业务数据的动作（提交投标）和从计划切到执行的那一刻（plan_exit）。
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

> 这个文件里每一行 builder 方法都对着 `agentscope 2.0.4` 的 jar 用 `javap` 核对过（见附录 C）。**特别提醒**：`agensModel()` 是方法名拼写（参考工程如此），不是 `agnesModel`；照抄即可，不要「顺手改对」。

**文件 9：`controller/ChatController.java`**（负责：三种调用模式 + 事件到 SSE 的翻译）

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

    /** 主对话 Agent，负责招投标场景的规划和工具调用编排 */
    @Autowired
    private  ReActAgent biddingFinderAgent;

    /** AgentEvent → JSON 序列化工具 */
    @Autowired
    private  ObjectMapper objectMapper;

    @Autowired
    private HarnessAgent harnessAgent;

    /** 待用户确认的工具调用缓存，key 为 replyId。仅在当前 JVM 存活期间有效 */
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

    /** POST /chat/confirm 的请求体结构 */
    public static class ConfirmRequest {
        /** 会话 ID */
        public String sessionId;
        /** 触发待确认的那一轮 agent 回复 ID，用于从 pendingConfirms 缓存查找 */
        public String replyId;
        /** 每个工具调用的决策列表 */
        public List<ConfirmDecision> decisions;
        /** 恢复哪个 Agent：harness = HarnessAgent；留空或其他值 = 原 ReActAgent（默认，兼容旧前端） */
        public String agentType;
    }

    /** 单个工具调用的确认决策 */
    public static class ConfirmDecision {
        /** 对应 ToolUseBlock.getId() */
        public String toolCallId;
        /** true = 允许执行，false = 拒绝 */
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

    /** 从 AgentState 恢复出的待确认信息 */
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
        if (event instanceof AgentStartEvent e) {
            p.put("name", e.getName());
            p.put("sessionId", e.getSessionId());
            p.put("replyId", e.getReplyId());

        } else if (event instanceof AgentEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 模型调用周期 —— //
        } else if (event instanceof ModelCallStartEvent e) {
            p.put("replyId", e.getReplyId());

        } else if (event instanceof ModelCallEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 文本输出周期 —— //
        } else if (event instanceof TextBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

        } else if (event instanceof TextBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

        } else if (event instanceof TextBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 思考过程（reasoning） —— //
        } else if (event instanceof ThinkingBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

        } else if (event instanceof ThinkingBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

        } else if (event instanceof ThinkingBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 工具调用周期 —— //
        } else if (event instanceof ToolCallStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

        } else if (event instanceof ToolCallEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // —— 工具结果输出 —— //
        } else if (event instanceof ToolResultStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

        } else if (event instanceof ToolResultTextDeltaEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("delta", e.getDelta());

        } else if (event instanceof ToolResultEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("state", e.getState() != null ? e.getState().name() : null);

            // —— 用户确认 —— //
        } else if (event instanceof RequireUserConfirmEvent e) {
            p.put("replyId", e.getReplyId());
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
        } else if (event instanceof HintBlockEvent e) {
            p.put("hint", e.getHint());
            p.put("hintSource", e.getHintSource());

        } else if (event instanceof AgentResultEvent e) {
            Msg result = e.getResult();
            if (result != null) {
                p.put("role", result.getRole());
                p.put("content", result.getTextContent());
            }

        } else if (event instanceof ExceedMaxItersEvent e) {
            p.put("replyId", e.getReplyId());
        }
        return p;
    }
}
```

**文件 10（可选但推荐）：`src/test/java/me/maiz/prepare/agentscopedemo/AgentscopeDemoApplicationTests.java`**

```java
package me.maiz.prepare.agentscopedemo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class AgentscopeDemoApplicationTests {

    @Test
    void contextLoads() {
    }

}
```

> 这个上下文测试需要真实 MySQL 与配置才能跑通；课堂若只验证编译，用 `mvn -DskipTests compile` 即可。**不要为了让它跑通去 mock 掉 Agent Bean**——那样测的就不是真实装配了。

（4）**运行**

```bash
# 1) 编译
mvn -DskipTests compile

# 2) 设模型 Key（二选一，见下一节「核心 API 拆解」）
export AGNES_API_KEY='你的 Key'

# 3) 启动
mvn spring-boot:run
```

启动日志里应该出现（顺序可能略有差异）：

```text
[workspace] 初始化 AGENTS.md -> ...\.agentscope\workspace\AGENTS.md
[workspace] 初始化 MEMORY.md -> ...\.agentscope\workspace\MEMORY.md
[workspace] 初始化 tools.json -> ...\.agentscope\workspace\tools.json
Started AgentscopeDemoApplication in x.xxx seconds
```

**你会看到 5 条 `[workspace] 初始化` 日志。这不是错误**，是 `WorkspaceInitializer` 第一次把模板复制到运行目录；第二次启动它们会消失，因为「只复制不存在的文件」。

另开终端跑一次完整链路：

```bash
TOKEN=$(curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}' | python -c "import sys,json;print(json.load(sys.stdin)['token'])")

SID=$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)
echo "sessionId=$SID"

curl -sN -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8087/chat/stream?sessionId=$SID&question=%E5%88%97%E5%87%BA%E9%99%95%E8%A5%BF%E7%9A%84%E6%8B%9B%E6%A0%87%E5%85%AC%E5%91%8A"
```

（5）**预期结果**

SSE 流会按这个顺序出现（**事件名是小写下划线**，这是 `toSseEvent` 统一转换的结果）：

```text
event: agent_start
data: {"type":"agent_start","payload":{"name":"BiddingFinderAgent",...}}

event: model_call_start
data: {"type":"model_call_start","payload":{"replyId":"...","eventId":"...","createdAt":"..."}}

event: tool_call_start
data: {"type":"tool_call_start","payload":{"toolCallName":"fetch_BiddingNotice_list",...}}

event: tool_result_end
data: {"type":"tool_result_end","payload":{"toolCallName":"fetch_BiddingNotice_list","state":"SUCCESS"}}

event: text_block_delta
data: {"type":"text_block_delta","payload":{"delta":"陕西省教育厅教育数字化基础设施升级项目",...}}

event: agent_result
data: {"type":"agent_result","payload":{"role":"ASSISTANT","content":"..."}}

event: agent_end
data: {"type":"agent_end","payload":{"replyId":"..."}}
```

> **模型措辞每次都不同，检查的是事件类型与顺序，不是字面文本。** 如果只出现 `text_block_delta` 而没有任何 `tool_call_start`，说明工具没注册或模型没拿到工具清单，回到 `03B` 检查 `@Tool` 与 `createToolkit()`。

同时磁盘上会出现：

```text
.agentscope/sessions/1/<SID>/agent_state.json
```

（6）**为什么是这样**

三个关键点：

| 现象 | 原因 |
|---|---|
| 事件名是小写 | `event.getType().getValue().toLowerCase()`，前端 switch-case 直接匹配 |
| 每个事件都有 `payload` / `eventId` / `createdAt` | `toSseEvent` 统一包了 envelope，前端不用为每种事件写特例 |
| 异常不会让流直接断 | `.onErrorResume(handleError(...))` 把异常转成 `event: error`，前端能显示原因 |
| `/chat` 与 `/chat/stream` 行为不同 | 前者 `call(...).block()` 一次性返回；后者 `streamEvents(...)` 逐事件推送 |

（7）**验收点**

- `mvn -DskipTests compile` 退出码 0；
- 启动日志出现 `Started AgentscopeDemoApplication`；
- `/session/new` 返回一串 nanoId；
- `/chat/stream` 事件序列里同时有 `tool_call_start` 与 `text_block_delta`；
- `.agentscope/sessions/1/<SID>/agent_state.json` 存在。

#### 三、核心 API 拆解：model / prompt / stateStore

##### 1、model：三行决定接谁

```java
private static OpenAIChatModel agensModel() {
    OpenAIChatModel agnesModel = OpenAIChatModel.builder()
            .modelName("agnes-2.5-flash")
            .baseUrl("https://apihub.agnes-ai.com/v1")
            .apiKey(System.getenv("AGNES_API_KEY"))
            .build();
    return agnesModel;
}
```

对着 jar 实证过的 `OpenAIChatModel$Builder` 方法：`apiKey(String)`、`modelName(String)`、`baseUrl(String)`、`stream(boolean)`、`endpointPath(String)`、`formatter(...)`、`contextWindowSize(int)`、`build()`。

**换成 DeepSeek 官方 API**（备课 Skill 推荐的默认方案，只改这三行）：

```java
private static OpenAIChatModel agensModel() {
    return OpenAIChatModel.builder()
            .modelName("deepseek-chat")                 // 或 deepseek-reasoner
            .baseUrl("https://api.deepseek.com")
            .apiKey(System.getenv("DEEPSEEK_API_KEY"))  // 环境变量，绝不硬编码
            .build();
}
```

> 依据：`agentscope-extensions-model-openai 2.0.4` 里实证存在 `DeepSeekModelProvider`，其 `DEFAULT_BASE_URL = "https://api.deepseek.com"`，且从 `DEEPSEEK_API_KEY` 读 Key。你用的是同一个 `OpenAIChatModel`，只是换了 base_url 与模型名——**其余代码一行都不用动**，这正是「OpenAI 兼容接口」的价值。

**没配 Key 时的失败状态**：启动一般不报错（Key 只在真正请求模型时才用），第一次对话会在 SSE 里收到 `event: error`，`payload.message` 里含 401 / authentication 字样。**这不是代码 bug**，按「检查 `echo $AGNES_API_KEY` → 检查模型名 → 检查网关可达性」三步排查。

##### 2、sysPrompt：写给模型看的岗位职责

`FINDER_PROMPT` 做了三件事：定义角色、规定调用顺序、强调「requirements 必须逐字引用」。

> **不要在提示词里抄业务数字**。资质、预算上限、剩余天数都在 Java 代码里算；提示词里抄一份，就等于制造第二个数据源，早晚和 DB 脱钩。

`HARNESS_PROMPT` 在 `FINDER_PROMPT` 基础上追加了「何时进计划、何时派子 Agent、简报必须落盘、四段结构」——第 4 章会拆开讲。

##### 3、stateStore 与多租户隔离

```java
@Bean
public AgentStateStore agentStateStore() {
    return new JsonFileAgentStateStore(Paths.get(".agentscope/sessions"));
}
```

实证过的 `JsonFileAgentStateStore` 方法：`save(...)`、`get(...)`、`getList(...)`、`exists(...)`、`delete(...)`、`listSessionIds(String userId)`、`getRootDirectory()`、`clearAllSessions()`。

完整链路：

```mermaid
flowchart LR
    A["JWT → userId"] --> B["ReqUtil.getRuntimeCxt(sessionId)"]
    B --> C["RuntimeContext(userId, sessionId)"]
    C --> D["Agent 按 userId/sessionId 取 AgentState"]
    D --> E[".agentscope/sessions/&lt;userId&gt;/&lt;sessionId&gt;/agent_state.json"]
    E --> F["context 回灌下一轮请求"]
    F --> G["换用户 / 换会话 → 换目录 → 互不可见"]
```

**验收实验（重启不丢）**：

```bash
# 问一句后记下 SID
curl -s -H "Authorization: Bearer $TOKEN" "http://localhost:8087/session/$SID"
# 重启应用，再调一次
curl -s -H "Authorization: Bearer $TOKEN" "http://localhost:8087/session/list"
```

预期：历史接口仍返回刚才的消息，`/session/list` 仍列出 `<SID>`。**界面空了但它答得出**——因为上下文在磁盘上，不在浏览器内存里。

##### 4、装配参数速查表

| Builder 方法 | 本项目取值 | 作用 |
|---|---|---|
| `.name(...)` | `BiddingFinderAgent` | 出现在 `agent_start` 事件的 payload |
| `.sysPrompt(...)` | `FINDER_PROMPT` | 系统提示 |
| `.model(...)` | `OpenAIChatModel` | 模型 |
| `.toolkit(...)` | 6 个 `@Tool` + `ShellCommandTool(python)` | 工具箱 |
| `.skillRepository(...)` | `ClasspathSkillRepository("skills")` | classpath 技能 |
| `.stateStore(...)` | `JsonFileAgentStateStore` | 上下文持久化 |
| `.middlewares(...)` | `deadlineMiddleware()` | 运行时注入当前时间 |
| `.permissionContext(...)` | ALLOW 三组 + ASK 两条 | 把关 |
| `.maxIters(40)` | 仅 Harness | 循环上限 |
| `.workspace(...)` / `.enablePlanMode()` / `.compaction(...)` | 仅 Harness | 第 4 章 |

#### 四、常见问题与面试题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动报 `Resource not found: skills` | classpath 缺 `skills/` | 重跑 03B 开头的素材复制 |
| 启动报 Bean 创建失败 | `AppConfig` 两个 Bean 少写一个 / `HarnessAgent` 依赖的 workspace 路径不可写 | 检查 `app.agentscope.workspace` 与目录权限 |
| SSE 只有文本没有工具事件 | 模型没拿到工具清单 / 问题不需要查库 | 换一个明确要查库的问题，如「列出陕西的招标公告」 |
| `event: error` 且含 401 | Key 没设 / 模型名错 | `echo $AGNES_API_KEY`；或按 §三.1 换 DeepSeek |
| 刷新页面确认卡消失 | `ChatResponse` 少了 `blocks` 或 `metadata` | 对照文件 2 的七个字段补齐 |
| 会话串台 | 两个 Agent 共用同一个 `sessionId` | 前端 Harness 会话加 `harness_` 前缀 |

（1）**「`call()` 和 `streamEvents()` 该怎么选？」**

回答要点：`call()` 返回 `Mono<Msg>`，适合一次性结果；`streamEvents()` 返回 `Flux<AgentEvent>`，适合要展示思考过程、工具调用、确认卡的场景。本项目两个都保留：`/chat` 做简单同步验证，`/chat/stream` 做产品界面。

（2）**「为什么要自己把 AgentEvent 转成 SSE，而不是直接把对象序列化？」**

回答要点：内部事件类型是大写枚举、字段各异；统一成「小写 type + payload + eventId + createdAt」后，前端一套 switch-case 就能处理所有事件，也能用 `onErrorResume` 把异常变成可见的 error 事件。

（3）**「多租户隔离做在哪一层最稳？」**

回答要点：存储层。用验过签的 `userId` + 服务端分配的 `sessionId` 作为键，前端无法伪造；不要靠前端传 userId 或靠提示词约束。

#### 五、总结与衔接

##### 1、本段知识地图

```mermaid
flowchart LR
    A["AgentFactory 装配 8 个部件"] --> B["AppConfig 声明 Bean"]
    B --> C["ChatController 三种调用模式"]
    C --> D["toSseEvent 统一事件契约"]
    D --> E["前端打字机 + 工具卡片"]
    E --> F["下一步：middleware / skill / permission 的验证实验"]
```

##### 2、重点与难点

**重点**：`RuntimeContext` 的隔离键；`streamEvents` 与 `call` 的区别；SSE envelope 契约；model 三行可替换。

**难点**：为什么两个 Agent 共用一个 StateStore 会串台；为什么 `ChatResponse` 的 `blocks`/`metadata` 不能删；为什么异常要转成 `event: error` 而不是让流断掉。

##### 3、课后作业

（1）**基础题**：默写出 `ReActAgent.builder()` 的 8 个装配项及本项目取值。

（2）**巩固题**：把模型换成 DeepSeek 并跑通一次 `/chat/stream`，记录改动了几行代码。

（3）**进阶题**：给 `/chat/stream` 增加一个 `?question=...` 的失败注入（比如把 Key 清空），写出你看到的 error 事件全文。

（4）**思考题**：如果要把 `JsonFileAgentStateStore` 换成 Redis（第 5 章会讲），`ChatController` 需要改几行？为什么？
