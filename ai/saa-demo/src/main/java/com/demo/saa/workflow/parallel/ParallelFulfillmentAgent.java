package com.demo.saa.workflow.parallel;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.flow.agent.ParallelAgent;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工作流六：多路并行（ParallelAgent）。
 *
 * <p>场景：订单履约的三个独立环节——支付确认 / 仓库拣货 / 优惠核算——
 * 同时对相同输入处理，完成后由 {@code mergeOutputKey} 汇合。
 * 预置的 {@link ParallelAgent} 负责扇出与 join，默认合并策略
 * {@link ParallelAgent.DefaultMergeStrategy} 把各子 Agent 的 outputKey
 * 收拢到一个 Map。
 *
 * <p>与裸图版的差异：裸图版按金额/优惠券/拣货标记「条件扇出」，
 * 高级封装版是「无条件全并行」——需要条件扇出时改用自定义
 * {@code FlowAgent}（见条件/循环工作流的写法）。
 */
public class ParallelFulfillmentAgent implements WorkflowDemo {

    public static final String NAME = "parallel-fulfillment";
    public static final String DESCRIPTION = "并行：支付/拣货/优惠三路并行后汇合（ParallelAgent + MergeStrategy）";

    private static final String INPUT_HINT = """
            输入是一个 JSON：{"orderId": "...", "amount": 数字, "coupon": 数字, "needWarehouse": true/false}
            """;

    private final ParallelAgent agent;

    public ParallelFulfillmentAgent(ChatModel chatModel) throws Exception {
        ReactAgent payment = ReactAgent.builder()
                .name("payment_checker")
                .model(chatModel)
                .description("确认订单支付状态：校验实付金额并说明扣款结果")
                .instruction(INPUT_HINT + "请确认该订单支付状态：实付金额 = amount - coupon，说明是否扣款成功。")
                .outputKey("payment_result")
                .build();

        ReactAgent warehouse = ReactAgent.builder()
                .name("warehouse_picker")
                .model(chatModel)
                .description("仓库拣货：根据订单生成拣货单与打包状态")
                .instruction(INPUT_HINT + "请生成拣货单：列出拣货内容与打包状态；若 needWarehouse 为 false，说明「无需拣货」。")
                .outputKey("warehouse_result")
                .build();

        ReactAgent coupon = ReactAgent.builder()
                .name("coupon_calculator")
                .model(chatModel)
                .description("优惠核算：计算优惠券抵扣后的最终应付金额")
                .instruction(INPUT_HINT + "请核算优惠：coupon 为优惠券面额，计算抵扣后最终应付；coupon 为 0 时说明无可用优惠。")
                .outputKey("coupon_result")
                .build();

        this.agent = ParallelAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .subAgents(List.of(payment, warehouse, coupon))
                .mergeOutputKey("fulfillment_summary")
                .mergeStrategy(new ParallelAgent.DefaultMergeStrategy())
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
