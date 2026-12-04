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
import me.maiz.prepare.agentscopedemo.agent.tools.BidMcpToolsRegistrar;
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
                    BidMcpToolsRegistrar.QUERY_TOOL,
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



    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar) {

        try {

            PermissionContextState.Builder permissionContextStateBuilder = initPermission();

            return ReActAgent.builder()
                    .name("BiddingFinderAgent")
                    .sysPrompt(FINDER_PROMPT)
                    .toolkit(createToolkit(tools, toolRegistrar)) // 注册工具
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
    private static Toolkit createToolkit(List tools, BidMcpToolsRegistrar toolRegistrar) {
        Toolkit toolkit = new Toolkit();
        tools.stream().forEach(toolkit::registerTool);
        toolkit.registerTool(new ShellCommandTool(
                Set.of("python"), null
        ));
        toolRegistrar.registerInto(toolkit);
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
//        permissionContextStateBuilder.addAskRule("submit_bid", new PermissionRule("submit_bid", null,PermissionBehavior.ASK,"project"));
        permissionContextStateBuilder.addAskRule(BidMcpToolsRegistrar.ADD_TOOL, new PermissionRule(BidMcpToolsRegistrar.ADD_TOOL, null,PermissionBehavior.ASK,"project"));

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

    public static HarnessAgent harnessFinderAgent(List<MiddlewareBase> middlewares, List<Object> tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar, String workspace) {
        Toolkit toolkit = createToolkit(tools, toolRegistrar);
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