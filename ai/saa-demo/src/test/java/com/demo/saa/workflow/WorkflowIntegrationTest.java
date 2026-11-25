package com.demo.saa.workflow;

import com.demo.saa.workflow.conditional.ConditionalRoutingFlowAgent;
import com.demo.saa.workflow.hitl.HumanInTheLoopRefundAgent;
import com.demo.saa.workflow.loop.LogisticsPollLoopAgent;
import com.demo.saa.workflow.planexecute.PlanExecuteRefundAgent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流端到端集成测试（需要真实 DashScope Key）。
 *
 * <p>高级封装版的每个子步骤都是 LLM 调用，无 Key 时全部跳过——
 * 与裸图版「无 Key 可跑」的定位差异，详见 docs/workflow-guide.md。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "AI_DASHSCOPE_API_KEY", matches = ".+")
class WorkflowIntegrationTest {

    @Autowired
    private Map<String, WorkflowDemo> workflowCatalog;

    @Autowired
    private HumanInTheLoopRefundAgent hitlAgent;

    @Test
    @DisplayName("顺序：订单履约四步（子 Agent 顺序执行 + outputKey 传递）")
    void sequentialOrder() {
        Map<String, Object> r = workflowCatalog.get("sequential-order").run(Map.of(
                "orderId", "SO20261019001", "amount", 1055, "coupon", 100));
        assertFalse(r.isEmpty());
        assertNotNull(r.get("notify_output"), "末步 outputKey 应存在: " + r.keySet());
    }

    @Test
    @DisplayName("条件：金额 5499 > 5000 走转人工分支")
    void conditionalRoutingHighAmount() {
        Map<String, Object> r = workflowCatalog.get("conditional-routing").run(Map.of(
                "orderId", "SO20261019002", "amount", 5499, "category", "笔记本电脑"));
        assertNotNull(r.get("manual_review_output"), "大额应命中转人工分支: " + r.keySet());
    }

    @Test
    @DisplayName("条件：金额 459 走自动审核分支")
    void conditionalRoutingLowAmount() {
        Map<String, Object> r = workflowCatalog.get("conditional-routing").run(Map.of(
                "orderId", "SO20261019003", "amount", 459, "category", "服饰"));
        assertNotNull(r.get("auto_approve_output"), "小额应命中自动审核分支: " + r.keySet());
    }

    @Test
    @DisplayName("循环：物流轮询直到签收（退出条件生效）")
    void logisticsLoop() {
        Map<String, Object> r = workflowCatalog.get("logistics-poll-loop").run(Map.of(
                "orderId", "SO20261019001", "maxRounds", 8));
        assertTrue(String.valueOf(r.get("poll_output")).contains("已签收"),
                "应在签收后退出循环: " + r.get("poll_output"));
    }

    @Test
    @DisplayName("Supervisor：总控分派工人并综合结果")
    void supervisorDispatch() {
        Map<String, Object> r = workflowCatalog.get("supervisor-dispatch").run(Map.of(
                "input", "帮我查订单 SO20261019001 的状态和金额"));
        assertFalse(r.isEmpty());
    }

    @Test
    @DisplayName("Plan-Execute：大额退款失败触发重规划")
    void planExecuteWithReplan() {
        Map<String, Object> r = workflowCatalog.get("plan-execute-refund").run(Map.of(
                "issue", "笔记本有问题我要退款", "orderId", "SO20261019002", "amount", 5499));
        assertNotNull(r.get("final_report"), "应产出最终汇报: " + r.keySet());
    }

    @Test
    @DisplayName("并行：三路并行后汇合")
    void parallelFulfillment() {
        Map<String, Object> r = workflowCatalog.get("parallel-fulfillment").run(Map.of(
                "orderId", "SO20261019001", "amount", 1055, "coupon", 100, "needWarehouse", true));
        assertNotNull(r.get("fulfillment_summary"), "应有汇合结果: " + r.keySet());
    }

    @Test
    @DisplayName("HITL：启动后停在人工审批，同意后完成")
    void hitlApproveFlow() {
        Map<String, Object> start = hitlAgent.start(Map.of(
                "orderId", "SO20261019002", "amount", 5499, "reason", "尺码不合适"));
        String threadId = String.valueOf(start.get("threadId"));
        assertNotNull(threadId);
        if ("waiting_human".equals(start.get("workflowStatus"))) {
            Map<String, Object> resumed = hitlAgent.resume(threadId, true, "情况属实，同意退款");
            assertEquals("completed", resumed.get("workflowStatus"), "" + resumed);
            assertEquals("approved", resumed.get("decision"));
        } else {
            // 模型未选择调用退款工具时（合规输出），流程直接完成，亦属合法路径
            assertEquals("completed", start.get("workflowStatus"), "" + start);
        }
    }
}
