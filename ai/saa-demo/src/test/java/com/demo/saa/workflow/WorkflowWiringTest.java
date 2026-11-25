package com.demo.saa.workflow;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流 Spring 装配测试：七种工作流全部注册为 Bean，目录接口可用。
 *
 * <p>Flow Agent 的 build() 只搭图不调模型，因此本测试<b>不需要 API Key</b>；
 * 真正 invoke 的端到端测试见 {@link WorkflowIntegrationTest}（需 Key）。
 */
@SpringBootTest
class WorkflowWiringTest {

    @Autowired
    private Map<String, WorkflowDemo> workflowCatalog;

    @Autowired
    private WorkflowController workflowController;

    @Test
    @DisplayName("七种工作流全部装配")
    void catalogContainsAllWorkflows() {
        assertEquals(7, workflowCatalog.size());
        for (String name : new String[]{
                "sequential-order", "conditional-routing", "logistics-poll-loop",
                "supervisor-dispatch", "plan-execute-refund", "parallel-fulfillment",
                "human-in-the-loop-refund"}) {
            WorkflowDemo demo = workflowCatalog.get(name);
            assertNotNull(demo, "缺少工作流: " + name);
            assertEquals(name, demo.name());
            assertFalse(demo.description().isBlank());
        }
    }

    @Test
    @DisplayName("控制器目录接口返回七条记录")
    void controllerListsCatalog() {
        Map<String, Object> list = workflowController.list();
        assertEquals(7, ((List<?>) list.get("workflows")).size());
    }

    @Test
    @DisplayName("每个工作流都有 name 与 description")
    void everyWorkflowHasMetadata() {
        workflowCatalog.values().forEach(w -> {
            assertFalse(w.name().isBlank());
            assertTrue(w.description().length() > 10, w.name() + " 描述过短");
        });
    }
}
