package com.demo.saa.workflow.sequential;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.flow.agent.SequentialAgent;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工作流一：顺序流水线（SequentialAgent）。
 *
 * <p>场景：订单履约四步——校验 → 计价 → 开票 → 通知。
 * 预置的 {@link SequentialAgent} 按 {@code subAgents} 顺序执行子 Agent，
 * 前者通过 {@code outputKey} 把结果写入 State，后者用 {@code {outputKey}}
 * 占位符引用——完全不用手写节点与边。
 *
 * <pre>
 * SequentialAgent.builder()
 *         .name("...").description("...")
 *         .subAgents(List.of(validate, price, invoice, notify))
 *         .build();
 * </pre>
 *
 * <p>API 依据：官方 Multi-agent 文档 SequentialAgent 示例（1.1.2.x）。
 */
public class SequentialOrderFlowAgent implements WorkflowDemo {

    public static final String NAME = "sequential-order";
    public static final String DESCRIPTION = "顺序：订单履约流水线（校验→计价→开票→通知，LLM 子 Agent 顺序执行）";

    private static final String TASK = """
            你是电商订单履约流水线中的一个环节。输入是一个 JSON：
            {"orderId": "...", "amount": 数字, "coupon": 数字}
            %s
            只基于给定数据回答，不要编造；输出简洁的业务结论（200 字以内）。""";

    private final SequentialAgent agent;

    public SequentialOrderFlowAgent(ChatModel chatModel) throws Exception {
        ReactAgent validate = ReactAgent.builder()
                .name("order_validator")
                .model(chatModel)
                .description("校验订单参数是否合法（订单号格式、金额必须为正数）")
                .instruction(TASK.formatted("请校验 orderId 是否为 SO 开头的 14 位单号、amount 是否为正数；不合法要明确指出。"))
                .outputKey("validate_output")
                .build();

        ReactAgent price = ReactAgent.builder()
                .name("order_pricer")
                .model(chatModel)
                .description("按满减券与包邮规则计算订单最终应付金额")
                .instruction(TASK.formatted("""
                        请计算最终应付：实付 = amount - coupon；实付 < 99 元加收 12 元运费，否则包邮。
                        已知上一步校验结论：{validate_output}
                        请列出计算过程，并给出「最终应付」数值。"""))
                .outputKey("price_output")
                .build();

        ReactAgent invoice = ReactAgent.builder()
                .name("invoice_issuer")
                .model(chatModel)
                .description("为订单开具发票并生成发票号")
                .instruction(TASK.formatted("""
                        请为订单开具电子发票：生成一个 INV + 10 位随机数字的发票号，
                        并说明抬头默认为「个人」、金额为最终应付金额。
                        已知计价结论：{price_output}"""))
                .outputKey("invoice_output")
                .build();

        ReactAgent notify = ReactAgent.builder()
                .name("order_notifier")
                .model(chatModel)
                .description("汇总履约结果并生成给用户的通知文案")
                .instruction(TASK.formatted("""
                        请把整个履约结果汇总成一条发给用户的通知，包含订单号、最终应付金额、发票号。
                        已知发票信息：{invoice_output}"""))
                .outputKey("notify_output")
                .build();

        this.agent = SequentialAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .subAgents(List.of(validate, price, invoice, notify))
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
        Optional<OverAllState> result = agent.invoke(WorkflowSupport.toJsonInput(input));
        Map<String, Object> out = new LinkedHashMap<>();
        result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
        return out;
    }
}
