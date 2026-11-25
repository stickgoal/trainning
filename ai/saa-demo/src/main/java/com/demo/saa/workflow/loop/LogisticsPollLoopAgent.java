package com.demo.saa.workflow.loop;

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
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Predicate;

/**
 * 工作流三：循环（自定义 FlowAgent + FlowGraphBuilder.buildLoopGraph）。
 *
 * <p>场景：物流轨迹轮询——同一个「物流查询」子 Agent 反复执行，
 * 直到退出条件满足（已签收）或达到最大轮次（超时熔断）。
 *
 * <pre>
 * FlowGraphBuilder.buildLoopGraph(config, exitCondition, maxIterations)
 * </pre>
 *
 * <p><b>实现要点（重要）</b>：退出条件判定依赖子 Agent 写入 State 的文本，
 * 因此 instruction 必须<b>强制固定输出格式</b>（{@code 轮次:N;状态:xxx}）。
 * 生产环境应把「轮次/状态」放进工具或代码节点，不要解析 LLM 自由文本——
 * 这是 LLM 驱动循环最常见的坑，详见 docs/workflow-guide.md。
 */
public class LogisticsPollLoopAgent extends FlowAgent implements WorkflowDemo {

    public static final String NAME = "logistics-poll-loop";
    public static final String DESCRIPTION = "循环：物流轮询直到签收或超时（FlowAgent + buildLoopGraph）";

    private static final String SIGNED = "已签收";
    private static final int DEFAULT_MAX_ROUNDS = 8;

    private final Predicate<Map<String, Object>> exitCondition;
    private final int maxIterations;
    private final Agent poller;

    protected LogisticsPollLoopAgent(LogisticsPollLoopAgentBuilder builder) throws GraphStateException {
        super(builder.name, builder.description, builder.compileConfig, List.of(builder.poller));
        this.exitCondition = builder.exitCondition;
        this.maxIterations = builder.maxIterations;
        this.poller = builder.poller;
    }

    @Override
    protected StateGraph buildSpecificGraph(FlowGraphBuilder.FlowGraphConfig config)
            throws GraphStateException {
        return FlowGraphBuilder.buildLoopGraph(config, this.exitCondition, this.maxIterations);
    }

    // ---------------------------------------------------------------- 工厂

    public static LogisticsPollLoopAgentBuilder builder() {
        return new LogisticsPollLoopAgentBuilder();
    }

    public static class LogisticsPollLoopAgentBuilder
            extends FlowAgentBuilder<LogisticsPollLoopAgent, LogisticsPollLoopAgentBuilder> {

        private Predicate<Map<String, Object>> exitCondition;
        private int maxIterations = DEFAULT_MAX_ROUNDS;
        private Agent poller;

        public LogisticsPollLoopAgentBuilder exitCondition(Predicate<Map<String, Object>> exitCondition) {
            this.exitCondition = exitCondition;
            return this;
        }

        public LogisticsPollLoopAgentBuilder maxIterations(int maxIterations) {
            this.maxIterations = maxIterations;
            return this;
        }

        public LogisticsPollLoopAgentBuilder poller(Agent poller) {
            this.poller = poller;
            return this;
        }

        @Override
        public LogisticsPollLoopAgent build() throws GraphStateException {
            if (exitCondition == null || poller == null) {
                throw new IllegalStateException("exitCondition 与 poller 必须设置");
            }
            return new LogisticsPollLoopAgent(this);
        }

        @Override
        protected LogisticsPollLoopAgentBuilder self() {
            return this;
        }
    }

    // ---------------------------------------------------------------- 演示装配

    public static LogisticsPollLoopAgent demo(ChatModel chatModel) throws Exception {
        ReactAgent poller = ReactAgent.builder()
                .name("logistics_poller")
                .model(chatModel)
                .description("物流轨迹轮询：每轮推进一帧物流状态")
                .instruction("""
                        你是物流轨迹轮询器。输入 JSON：{"orderId": "...", "maxRounds": 数字}
                        模拟规则（严格按轮次推进，不得跳帧）：
                        第 1 轮=待揽收，第 2 轮=已揽收，第 3-4 轮=运输中，第 5 轮=派送中，第 6 轮及以后=已签收。
                        每轮从 state 的 {poll_output} 里读取上一轮的「轮次:N」，没有则从 1 开始。
                        **必须且只能**输出一行，格式：轮次:N;状态:xxx
                        """)
                .outputKey("poll_output")
                .build();

        return LogisticsPollLoopAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .poller(poller)
                .maxIterations(DEFAULT_MAX_ROUNDS)
                .exitCondition(state -> {
                    Object out = state.get("poll_output");
                    if (!(out instanceof String s)) {
                        return false;
                    }
                    // 退出条件：已签收，或轮次达到上限（超时熔断，与 maxIterations 一致）
                    if (s.contains(SIGNED)) {
                        return true;
                    }
                    int round = parseRound(s);
                    int maxRounds = maxRoundsFromInput(state.get("input"));
                    return round >= maxRounds;
                })
                .build();
    }

    /** 从「轮次:N;状态:xxx」中解析轮次，解析失败返回 0。 */
    public static int parseRound(String pollOutput) {
        if (pollOutput == null) {
            return 0;
        }
        int i = pollOutput.indexOf("轮次:");
        if (i < 0) {
            return 0;
        }
        StringBuilder digits = new StringBuilder();
        for (int j = i + 3; j < pollOutput.length(); j++) {
            char c = pollOutput.charAt(j);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else {
                break;
            }
        }
        return digits.isEmpty() ? 0 : Integer.parseInt(digits.toString());
    }

    /** 从输入 JSON 里取 maxRounds，缺省/异常时用默认轮次。 */
    public static int maxRoundsFromInput(Object inputJson) {
        if (!(inputJson instanceof String s)) {
            return DEFAULT_MAX_ROUNDS;
        }
        try {
            var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(s);
            return node.has("maxRounds") ? node.get("maxRounds").asInt(DEFAULT_MAX_ROUNDS) : DEFAULT_MAX_ROUNDS;
        } catch (Exception e) {
            return DEFAULT_MAX_ROUNDS;
        }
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
        Optional<OverAllState> result = invoke(WorkflowSupport.toJsonInput(input));
        Map<String, Object> out = new LinkedHashMap<>();
        result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
        return out;
    }
}
