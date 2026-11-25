package com.demo.saa.workflow.planexecute;

import com.alibaba.cloud.ai.graph.KeyStrategyFactory;
import com.alibaba.cloud.ai.graph.KeyStrategyFactoryBuilder;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.action.AsyncCommandAction;
import com.alibaba.cloud.ai.graph.action.Command;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.flow.agent.FlowAgent;
import com.alibaba.cloud.ai.graph.agent.flow.builder.FlowAgentBuilder;
import com.alibaba.cloud.ai.graph.agent.flow.builder.FlowGraphBuilder;
import com.alibaba.cloud.ai.graph.exception.GraphStateException;
import com.alibaba.cloud.ai.graph.state.strategy.AppendStrategy;
import com.alibaba.cloud.ai.graph.state.strategy.ReplaceStrategy;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 工作流五：Plan-Execute（自定义 FlowAgent：计划 → 执行 ⇄ 重规划 → 汇报）。
 *
 * <p>场景：退款申请。planner 按问题类型生成计划（查询订单 → 核对政策 →
 * 提交退款 → 通知），executor 逐步执行；某步失败时 replanner 评估并
 * <b>修订计划</b>（如大额退款失败 → 替换为转人工），再回到 executor 继续。
 *
 * <p>结构（在 {@code buildSpecificGraph} 内完全手搭，体现「高级封装里
 * 也能精细控制流程」）：
 *
 * <pre>
 * START → planner → executor ⇄ replanner → report → END
 * </pre>
 *
 * <ul>
 *     <li>planner / report：{@code ReactAgent.asNode()}——智能体直接作为图节点；</li>
 *     <li>executor / replanner：{@code AsyncCommandAction}——节点内读状态、
 *         调用模型、写状态并直接决定下一跳（Command 自路由，规避条件边
 *         异步读状态的竞态，参考 LoopWorkflow 的踩坑记录）。</li>
 * </ul>
 */
public class PlanExecuteRefundAgent extends FlowAgent implements WorkflowDemo {

    public static final String NAME = "plan-execute-refund";
    public static final String DESCRIPTION = "Plan-Execute：退款计划生成→逐步执行→失败重规划→汇报（自定义 FlowAgent）";

    public static final String KEY_PLAN = "plan";
    public static final String KEY_PLAN_VERSION = "plan_version";
    public static final String KEY_STEP_INDEX = "step_index";
    public static final String KEY_REPLAN_COUNT = "replan_count";
    public static final String KEY_LAST_RESULT = "last_step_result";
    public static final String KEY_STEP_RESULTS = "step_results";
    public static final String KEY_STATUS = "plan_status";

    private static final int MAX_REPLAN = 2;
    private static final double AUTO_REFUND_LIMIT = 5000.0;

    /**
     * 实例序号：引擎内部存在按图名的静态状态，同一 JVM 内多个同名图实例会互相污染，
     * 图名加实例唯一后缀（对外标识仍用 NAME）。
     */
    private static final java.util.concurrent.atomic.AtomicInteger INSTANCE_SEQ =
            new java.util.concurrent.atomic.AtomicInteger();

    private final ReactAgent planner;
    private final ReactAgent reporter;
    private final ChatClient chatClient;

    protected PlanExecuteRefundAgent(PlanExecuteRefundAgentBuilder builder) throws GraphStateException {
        super(builder.name, builder.description, builder.compileConfig,
                List.of(builder.planner, builder.reporter));
        this.planner = builder.planner;
        this.reporter = builder.reporter;
        this.chatClient = builder.chatClient;
    }

    @Override
    protected StateGraph buildSpecificGraph(FlowGraphBuilder.FlowGraphConfig config)
            throws GraphStateException {
        KeyStrategyFactory kf = new KeyStrategyFactoryBuilder()
                .defaultStrategy(new ReplaceStrategy())
                .addStrategy(KEY_STEP_RESULTS, new AppendStrategy())
                .build();
        StateGraph graph = new StateGraph(NAME + "#" + INSTANCE_SEQ.incrementAndGet(), kf);

        graph.addNode("planner", planner.asNode())
                .addNode("executor", executorNode())
                .addNode("replanner", replannerNode())
                .addNode("report", reporter.asNode())
                .addEdge(StateGraph.START, "planner")
                .addEdge("planner", "executor")
                .addEdge("executor", "replanner")
                .addEdge("report", StateGraph.END);
        // executor / replanner 通过 Command 自路由（goto executor 或 report）
        return graph;
    }

    // ---------------------------------------------------------------- 节点

    /** executor：执行计划中的当前步骤（节点内直接调用模型，结果写入 State 并自路由到 replanner）。 */
    private AsyncCommandAction executorNode() {
        return (state, config) -> CompletableFuture.supplyAsync(() -> {
            int index = WorkflowSupport.integer(state, KEY_STEP_INDEX, 0);
            String plan = WorkflowSupport.str(state, KEY_PLAN, "[]");
            String step = pickStep(plan, index);
            Map<String, Object> input = new HashMap<>(state.data());

            String reply = chatClient.prompt()
                    .system("""
                            你是 Plan-Execute 流程中的执行器。输入 JSON 含计划与当前步骤。
                            只执行当前步骤并给出结论；如果该步骤是提交退款且金额超过 %s 元，
                            必须明确回复「失败：金额超过 %s 元自动退款上限，需转人工」。
                            200 字以内。""".formatted(fmt(AUTO_REFUND_LIMIT), fmt(AUTO_REFUND_LIMIT)))
                    .user("计划=%s；当前步骤=%s；上下文=%s".formatted(plan, step, input))
                    .call()
                    .content();

            boolean failed = reply != null && reply.contains("失败");
            Map<String, Object> update = new LinkedHashMap<>();
            update.put(KEY_STEP_INDEX, index + 1);
            update.put(KEY_LAST_RESULT, "step=%s status=%s detail=%s"
                    .formatted(step, failed ? "failed" : "ok", reply));
            update.put(KEY_STEP_RESULTS, update.get(KEY_LAST_RESULT));
            return new Command("replanner", update);
        });
    }

    /** replanner：评估上一步结果——失败且未超重规划上限则修订计划回到 executor，否则进入汇报。 */
    private AsyncCommandAction replannerNode() {
        return (state, config) -> CompletableFuture.supplyAsync(() -> {
            String last = WorkflowSupport.str(state, KEY_LAST_RESULT, "");
            int replanCount = WorkflowSupport.integer(state, KEY_REPLAN_COUNT, 0);
            String plan = WorkflowSupport.str(state, KEY_PLAN, "[]");
            int index = WorkflowSupport.integer(state, KEY_STEP_INDEX, 0);

            Map<String, Object> update = new LinkedHashMap<>();
            String gotoNode;
            if (last.contains("status=failed") && replanCount < MAX_REPLAN) {
                // 修订计划：把当前失败步骤替换为「转人工」，并记录版本号
                String revised = revisePlan(plan, index - 1);
                update.put(KEY_PLAN, revised);
                update.put(KEY_PLAN_VERSION, WorkflowSupport.integer(state, KEY_PLAN_VERSION, 1) + 1);
                update.put(KEY_REPLAN_COUNT, replanCount + 1);
                update.put(WorkflowSupport.KEY_TRACE,
                        "replanner: 检测到失败，修订为 v%s 计划".formatted(update.get(KEY_PLAN_VERSION)));
                gotoNode = "executor";
            } else if (index >= planSize(plan) || (last.contains("status=failed") && replanCount >= MAX_REPLAN)) {
                update.put(KEY_STATUS, "completed");
                gotoNode = "report";
            } else {
                gotoNode = "executor";
            }
            return new Command(gotoNode, update);
        });
    }

    // ---------------------------------------------------------------- 计划工具方法

    /** 从计划的第 index 项取出步骤描述（计划是 JSON 数组字符串）。 */
    public static String pickStep(String planJson, int index) {
        try {
            var arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(planJson);
            if (arr.isArray() && index < arr.size()) {
                return arr.get(index).toString();
            }
        } catch (Exception ignore) {
            // fall through
        }
        return "{\"action\":\"notify\",\"desc\":\"发送站内信通知用户\"}";
    }

    /** 把计划第 index 项替换为转人工步骤。 */
    public static String revisePlan(String planJson, int index) {
        try {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var arr = mapper.readTree(planJson);
            if (arr.isArray() && index >= 0 && index < arr.size()) {
                ((com.fasterxml.jackson.databind.node.ArrayNode) arr).set(index,
                        mapper.readTree("{\"action\":\"escalate_manual\",\"desc\":\"创建人工工单，转客服处理\"}"));
                return mapper.writeValueAsString(arr);
            }
        } catch (Exception ignore) {
            // fall through
        }
        return planJson;
    }

    public static int planSize(String planJson) {
        try {
            var arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(planJson);
            return arr.isArray() ? arr.size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- 工厂与装配

    public static PlanExecuteRefundAgentBuilder builder() {
        return new PlanExecuteRefundAgentBuilder();
    }

    public static class PlanExecuteRefundAgentBuilder
            extends FlowAgentBuilder<PlanExecuteRefundAgent, PlanExecuteRefundAgentBuilder> {

        private ReactAgent planner;
        private ReactAgent reporter;
        private ChatClient chatClient;

        public PlanExecuteRefundAgentBuilder planner(ReactAgent planner) {
            this.planner = planner;
            return this;
        }

        public PlanExecuteRefundAgentBuilder reporter(ReactAgent reporter) {
            this.reporter = reporter;
            return this;
        }

        public PlanExecuteRefundAgentBuilder chatClient(ChatClient chatClient) {
            this.chatClient = chatClient;
            return this;
        }

        @Override
        public PlanExecuteRefundAgent build() throws GraphStateException {
            if (planner == null || reporter == null || chatClient == null) {
                throw new IllegalStateException("planner / reporter / chatClient 必须设置");
            }
            return new PlanExecuteRefundAgent(this);
        }

        @Override
        protected PlanExecuteRefundAgentBuilder self() {
            return this;
        }
    }

    public static PlanExecuteRefundAgent demo(ChatModel chatModel) throws Exception {
        ReactAgent planner = ReactAgent.builder()
                .name("refund_planner")
                .model(chatModel)
                .description("按退款问题生成执行计划")
                .instruction("""
                        输入 JSON：{"issue": "...", "orderId": "...", "amount": 数字}
                        请生成退款处理计划，**只输出 JSON 数组**，每项 {"action": "...", "desc": "..."}：
                        退款类问题固定四步：query_order → check_policy → submit_refund → notify；
                        其他问题两步：query_order → general_answer。""")
                .outputKey(KEY_PLAN)
                .build();

        ReactAgent reporter = ReactAgent.builder()
                .name("refund_reporter")
                .model(chatModel)
                .description("汇总计划执行结果，生成最终汇报")
                .instruction("""
                        输入 JSON 含计划与逐步执行结果（step_results）。
                        请汇总成最终汇报：是否完成、经历了哪几步、失败步骤如何重规划、结论是什么。
                        300 字以内。""")
                .outputKey("final_report")
                .build();

        return PlanExecuteRefundAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .planner(planner)
                .reporter(reporter)
                .chatClient(ChatClient.builder(chatModel).build())
                .build();
    }

    // ---------------------------------------------------------------- WorkflowDemo

    /** 5000.0 → "5000"（用于把常量嵌进 prompt 文本）。 */
    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return DESCRIPTION;
    }

    @Override
    public Map<String, Object> run(Map<String, Object> input) {
        Optional<OverAllState> result = invoke(WorkflowSupport.toJsonInput(input));
        Map<String, Object> out = new LinkedHashMap<>();
        result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
        return out;
    }
}
