package com.demo.saa.workflow;

import com.demo.saa.workflow.conditional.ConditionalRoutingFlowAgent;
import com.demo.saa.workflow.loop.LogisticsPollLoopAgent;
import com.demo.saa.workflow.planexecute.PlanExecuteRefundAgent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流纯逻辑单测（不调模型、不需要 Key）：
 * 条件谓词、循环退出解析、计划修订等确定性逻辑。
 */
class WorkflowLogicTest {

    // ---------------------------------------------------------------- 条件

    @Test
    @DisplayName("条件谓词：金额 5000 边界（>5000 才转人工）")
    void conditionalThreshold() {
        assertFalse(ConditionalRoutingFlowAgent.isHighRisk("{\"amount\": 5000}"));
        assertTrue(ConditionalRoutingFlowAgent.isHighRisk("{\"amount\": 5000.01}"));
        assertTrue(ConditionalRoutingFlowAgent.isHighRisk("{\"amount\": 5499}"));
        assertFalse(ConditionalRoutingFlowAgent.isHighRisk("{\"amount\": 459}"));
        // 非法输入走默认分支（自动审核），不抛异常
        assertFalse(ConditionalRoutingFlowAgent.isHighRisk("not-json"));
        assertFalse(ConditionalRoutingFlowAgent.isHighRisk("{}"));
    }

    // ---------------------------------------------------------------- 循环

    @Test
    @DisplayName("循环退出解析：从「轮次:N;状态:xxx」提取轮次")
    void loopRoundParsing() {
        assertEquals(6, LogisticsPollLoopAgent.parseRound("轮次:6;状态:已签收"));
        assertEquals(1, LogisticsPollLoopAgent.parseRound("轮次:1;状态:待揽收"));
        assertEquals(0, LogisticsPollLoopAgent.parseRound("没有轮次信息"));
        assertEquals(0, LogisticsPollLoopAgent.parseRound(null));
        assertEquals(0, LogisticsPollLoopAgent.parseRound("轮次:;状态:x"));
    }

    @Test
    @DisplayName("循环熔断轮次：从输入 JSON 取 maxRounds，缺省/异常回落默认值")
    void loopMaxRoundsFromInput() {
        assertEquals(8, LogisticsPollLoopAgent.maxRoundsFromInput("{\"maxRounds\":8}"));
        assertEquals(3, LogisticsPollLoopAgent.maxRoundsFromInput("{\"orderId\":\"SO1\",\"maxRounds\":3}"));
        assertEquals(8, LogisticsPollLoopAgent.maxRoundsFromInput("{\"orderId\":\"SO1\"}"));
        assertEquals(8, LogisticsPollLoopAgent.maxRoundsFromInput("not-json"));
        assertEquals(8, LogisticsPollLoopAgent.maxRoundsFromInput(null));
    }

    // ---------------------------------------------------------------- Plan-Execute

    @Test
    @DisplayName("计划操作：取步骤 / 修订计划 / 计划长度")
    void planOperations() {
        String plan = "[{\"action\":\"query_order\"},{\"action\":\"check_policy\"},"
                + "{\"action\":\"submit_refund\"},{\"action\":\"notify\"}]";
        assertEquals(4, PlanExecuteRefundAgent.planSize(plan));
        assertTrue(PlanExecuteRefundAgent.pickStep(plan, 0).contains("query_order"));
        assertTrue(PlanExecuteRefundAgent.pickStep(plan, 2).contains("submit_refund"));
        // 越界时返回兜底步骤而不是抛异常
        assertTrue(PlanExecuteRefundAgent.pickStep(plan, 99).contains("notify"));
        assertTrue(PlanExecuteRefundAgent.pickStep("bad-json", 0).contains("notify"));

        // 修订：第 3 步（索引 2）submit_refund → escalate_manual，其余不变
        String revised = PlanExecuteRefundAgent.revisePlan(plan, 2);
        assertEquals(4, PlanExecuteRefundAgent.planSize(revised));
        assertTrue(revised.contains("escalate_manual"));
        assertFalse(revised.contains("submit_refund"));
        assertTrue(revised.contains("query_order"));

        // 非法计划原样返回
        assertEquals("bad-json", PlanExecuteRefundAgent.revisePlan("bad-json", 0));
    }
}
