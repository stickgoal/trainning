package com.demo.saa.workflow.supervisor;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.tool.AgentTool;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工作流四：Supervisor（ReactAgent + AgentTool，「智能体即工具」模式）。
 *
 * <p>场景：客服总控把任务分派给专业工人——订单查询 / 物流跟踪 / 优惠计算，
 * 工人结果返回总控，由总控综合成最终答复；队列清空后结束。
 *
 * <p><b>版本说明</b>：1.1.2.3 的 agent-framework jar 中<b>没有</b>
 * {@code SupervisorAgent} 类（官方文档中的 SupervisorAgent 属于更新版本），
 * 本版本的 Supervisor 模式标准实现就是「主控 ReactAgent + 若干
 * {@link AgentTool} 包装的子 ReactAgent」——由模型自主决定调用哪个工人、
 * 是否继续派活，多步循环直至给出最终答复。
 */
public class SupervisorDispatchAgent implements WorkflowDemo {

    public static final String NAME = "supervisor-dispatch";
    public static final String DESCRIPTION = "Supervisor：总控 ReactAgent 通过 AgentTool 分派订单/物流/优惠工人，多步循环";

    private static final String SYSTEM_PROMPT = """
            你是电商客服总控（Supervisor）。你可以调用三个专业工人工具：
            - order_worker：查询订单状态与金额
            - logistics_worker：查询物流轨迹与预计送达
            - promo_worker：计算优惠与最终应付

            规则：
            1. 分析用户请求，选择合适的工人工具调用；需要多个工人时依次调用。
            2. 工人返回结果后，判断是否还需要其他工人；不需要时直接用工人结果组织最终答复。
            3. 不要编造工人未返回的数据；最终答复要整合所有工人结果，简洁清晰。
            """;

    private final ReactAgent supervisor;

    public SupervisorDispatchAgent(ChatModel chatModel) throws Exception {
        ReactAgent orderWorker = ReactAgent.builder()
                .name("order_worker")
                .model(chatModel)
                .description("订单查询工人：根据订单号查询订单状态、金额与商品明细")
                .instruction("输入 JSON 含 orderId。基于输入给出订单状态与金额的查询结论，200 字以内。")
                .outputKey("order_worker_output")
                .build();

        ReactAgent logisticsWorker = ReactAgent.builder()
                .name("logistics_worker")
                .model(chatModel)
                .description("物流跟踪工人：查询订单的物流轨迹与预计送达时间")
                .instruction("输入 JSON 含 orderId。基于输入给出物流轨迹与预计送达时间，200 字以内。")
                .outputKey("logistics_worker_output")
                .build();

        ReactAgent promoWorker = ReactAgent.builder()
                .name("promo_worker")
                .model(chatModel)
                .description("优惠计算工人：计算优惠券抵扣与订单最终应付金额")
                .instruction("输入 JSON 含 orderId/amount/coupon。计算最终应付并列出过程，200 字以内。")
                .outputKey("promo_worker_output")
                .build();

        // 把子 Agent 包装成工具，供总控调用（1.1.2.x Supervisor 模式的标准实现）
        List<AgentTool> workerTools = List.of(
                AgentTool.builder()
                        .agent(orderWorker)
                        .description("查询订单状态与金额。输入：订单号")
                        .build(),
                AgentTool.builder()
                        .agent(logisticsWorker)
                        .description("查询物流轨迹与预计送达时间。输入：订单号")
                        .build(),
                AgentTool.builder()
                        .agent(promoWorker)
                        .description("计算优惠与最终应付。输入：订单号/金额/优惠券")
                        .build());

        this.supervisor = ReactAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .model(chatModel)
                .systemPrompt(SYSTEM_PROMPT)
                .tools(workerTools.toArray(new AgentTool[0]))
                .build();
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
        Optional<OverAllState> result = supervisor.invoke(WorkflowSupport.toJsonInput(input));
        Map<String, Object> out = new LinkedHashMap<>();
        result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
        return out;
    }
}
