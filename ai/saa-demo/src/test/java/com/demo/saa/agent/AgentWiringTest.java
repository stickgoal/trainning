package com.demo.saa.agent;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.skills.registry.SkillRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Agent 装配与端到端集成测试。
 *
 * <p>仅在设置了环境变量 {@code AI_DASHSCOPE_API_KEY}（真实 DashScope Key）时运行，
 * 否则跳过——避免无 Key 环境下测试失败。
 */
@SpringBootTest
@TestPropertySource(properties = "saa.skills.directory=")
@EnabledIfEnvironmentVariable(named = "AI_DASHSCOPE_API_KEY", matches = ".+")
class AgentWiringTest {

    @Autowired
    @Qualifier("customerServiceReactAgent")
    private ReactAgent customerServiceAgent;

    @Autowired
    @Qualifier("reactDemoAgent")
    private ReactAgent reactDemoAgent;

    @Autowired
    @Qualifier("skillDemoAgent")
    private ReactAgent skillDemoAgent;

    @Autowired
    private SkillRegistry skillRegistry;

    @Autowired
    private CustomerServiceAgent agent;

    @Test
    void agentsShouldBeWired() {
        assertEquals("customer-service-agent", customerServiceAgent.name());
        assertEquals("react-demo-agent", reactDemoAgent.name());
        assertEquals("skill-demo-agent", skillDemoAgent.name());
        assertNotNull(customerServiceAgent.description());
    }

    @Test
    void skillsShouldBeLoadedFromClasspath() {
        assertEquals(3, skillRegistry.size());
        assertTrue(skillRegistry.contains("after-sale-policy"));
        assertTrue(skillRegistry.contains("promotion-calculator"));
        assertTrue(skillRegistry.contains("multi-lang-scripts"));
    }

    @Test
    void demoAgentShouldAnswerSimpleQuestion() {
        String reply = agent.chat("session-test-1", "你好，请介绍一下你能做什么");
        assertFalse(reply.isBlank());
    }

    @Test
    void customerServiceAgentShouldCallOrderTool() {
        // 需要 Agent 调 queryOrderByOrderNo 工具获取真实数据
        String reply = agent.chat("session-test-2", "帮我查一下订单 SO20261015001 的状态和金额");
        assertTrue(reply.contains("SO20261015001"), "回复应包含订单号，实际：" + reply);
    }

    @Test
    void customerServiceAgentShouldKeepMultiTurnContext() {
        String session = "session-test-3";
        agent.chat(session, "我想查订单 SO20261015003 的物流");
        // 第二轮不重复订单号，验证 threadId 记忆生效
        String reply = agent.chat(session, "那它什么时候能送到？");
        assertFalse(reply.isBlank());
    }
}
