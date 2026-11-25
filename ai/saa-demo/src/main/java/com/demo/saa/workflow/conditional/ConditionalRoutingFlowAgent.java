package com.demo.saa.workflow.conditional;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.agent.Agent;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.flow.agent.FlowAgent;
import com.alibaba.cloud.ai.graph.agent.flow.builder.FlowAgentBuilder;
import com.alibaba.cloud.ai.graph.agent.flow.builder.FlowGraphBuilder;
import com.alibaba.cloud.ai.graph.exception.GraphStateException;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Predicate;

/**
 * 工作流二：条件路由（自定义 FlowAgent + FlowGraphBuilder.buildConditionalGraph）。
 *
 * <p>场景：订单审核按金额分流——≤ 5000 元走「自动审核通过」子 Agent，
 * &gt; 5000 元走「转人工」子 Agent。与 {@code LlmRoutingAgent}（模型决定路由）
 * 不同，这里的路由是<b>代码谓词</b>决定，结果确定、可单测、零额外模型调用。
 *
 * <p>自定义 Flow Agent 三步（官方文档模式）：
 * <ol>
 *     <li>继承 {@link FlowAgent}，实现 {@code buildSpecificGraph(config)}；</li>
 *     <li>在 {@code buildSpecificGraph} 里用 {@link FlowGraphBuilder} 的静态方法
 *         生成图（条件图 / 循环图 / 或完全手搭 StateGraph）；</li>
 *     <li>Builder 继承 {@link FlowAgentBuilder}，提供 {@code build()} 与 {@code self()}。</li>
 * </ol>
 */
public class ConditionalRoutingFlowAgent extends FlowAgent implements WorkflowDemo {

    public static final String NAME = "conditional-routing";
    public static final String DESCRIPTION = "条件：订单审核按金额分流（金额>5000 转人工，代码谓词路由）";

    /** 金额阈值：超过则转人工。 */
    public static final double MANUAL_REVIEW_THRESHOLD = 5000.0;

    private final Predicate<Map<String, Object>> condition;
    private final Agent trueAgent;
    private final Agent falseAgent;

    protected ConditionalRoutingFlowAgent(ConditionalRoutingFlowAgentBuilder builder) throws GraphStateException {
        super(builder.name, builder.description, builder.compileConfig,
                List.of(builder.trueAgent, builder.falseAgent));
        this.condition = builder.condition;
        this.trueAgent = builder.trueAgent;
        this.falseAgent = builder.falseAgent;
    }

    @Override
    protected StateGraph buildSpecificGraph(FlowGraphBuilder.FlowGraphConfig config)
            throws GraphStateException {
        return FlowGraphBuilder.buildConditionalGraph(config, this.condition, this.trueAgent, this.falseAgent);
    }

    // ---------------------------------------------------------------- 工厂

    public static ConditionalRoutingFlowAgentBuilder builder() {
        return new ConditionalRoutingFlowAgentBuilder();
    }

    public static class ConditionalRoutingFlowAgentBuilder
            extends FlowAgentBuilder<ConditionalRoutingFlowAgent, ConditionalRoutingFlowAgentBuilder> {

        private Predicate<Map<String, Object>> condition;
        private Agent trueAgent;
        private Agent falseAgent;

        public ConditionalRoutingFlowAgentBuilder condition(Predicate<Map<String, Object>> condition) {
            this.condition = condition;
            return this;
        }

        public ConditionalRoutingFlowAgentBuilder trueAgent(Agent trueAgent) {
            this.trueAgent = trueAgent;
            return this;
        }

        public ConditionalRoutingFlowAgentBuilder falseAgent(Agent falseAgent) {
            this.falseAgent = falseAgent;
            return this;
        }

        @Override
        public ConditionalRoutingFlowAgent build() throws GraphStateException {
            if (condition == null || trueAgent == null || falseAgent == null) {
                throw new IllegalStateException("condition / trueAgent / falseAgent 必须全部设置");
            }
            return new ConditionalRoutingFlowAgent(this);
        }

        @Override
        protected ConditionalRoutingFlowAgentBuilder self() {
            return this;
        }
    }

    // ---------------------------------------------------------------- 演示装配

    /** 演示用：金额 > 5000 返回 true（走 trueAgent = 转人工）。 */
    public static boolean isHighRisk(String jsonInput) {
        try {
            var node = new ObjectMapper().readTree(jsonInput);
            return node.has("amount") && node.get("amount").asDouble() > MANUAL_REVIEW_THRESHOLD;
        } catch (Exception e) {
            return false;
        }
    }

    public static ConditionalRoutingFlowAgent demo(ChatModel chatModel) throws Exception {
        String hint = """
                输入是一个 JSON：{"orderId": "...", "amount": 数字, "category": "..."}
                %s
                只基于给定数据回答，200 字以内。""";

        ReactAgent autoApprove = ReactAgent.builder()
                .name("auto_approve")
                .model(chatModel)
                .description("金额不超过 5000 元的订单：自动审核通过")
                .instruction(hint.formatted("该订单金额未超限，请输出自动审核结论：审核通过、风险等级 normal、可进入退款/履约流程。"))
                .outputKey("auto_approve_output")
                .build();

        ReactAgent manualReview = ReactAgent.builder()
                .name("manual_review")
                .model(chatModel)
                .description("金额超过 5000 元的订单：转人工审核")
                .instruction(hint.formatted("该订单金额超过 5000 元，按规则必须转人工审核。请输出转人工结论、原因与后续安排。"))
                .outputKey("manual_review_output")
                .build();

        // 路由谓词：FlowAgent 的输入字符串会放进 state 的 "input" 键（官方文档约定）
        return ConditionalRoutingFlowAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .condition(state -> {
                    Object input = state.get("input");
                    return input instanceof String s && isHighRisk(s);
                })
                .trueAgent(manualReview)
                .falseAgent(autoApprove)
                .build();
    }

    // ---------------------------------------------------------------- WorkflowDemo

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
        // FlowAgent.invoke(String) → Optional<OverAllState>（官方文档签名）
        Optional<OverAllState> result = invoke(WorkflowSupport.toJsonInput(input));
        Map<String, Object> out = new LinkedHashMap<>();
        result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
        return out;
    }
}
