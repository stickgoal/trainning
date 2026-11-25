package com.demo.saa.config;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.skills.SkillsAgentHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.demo.saa.agent.tools.DemoTools;

/**
 * 教学演示 Agent 配置。
 *
 * <ul>
 *     <li>{@link #reactDemoAgent}：最小化 ReactAgent，演示「推理 → 调用工具 → 观察结果 → 再推理」的 ReAct 循环；</li>
 *     <li>{@link #skillDemoAgent}：演示 Agent Skill 的「渐进式披露」——模型先看到技能清单（名称+描述），
 *         判断需要时调用 {@code read_skill} 加载 SKILL.md 全文，再按其中的流程执行。</li>
 * </ul>
 */
@Configuration
public class DemoAgentConfig {

    /** ReactAgent 基础演示的系统提示词。 */
    public static final String REACT_DEMO_SYSTEM_PROMPT = """
            你是 ReAct 模式演示助手。你可以使用两个工具：
            - get_current_time：获取当前系统时间
            - calculate：计算数学表达式

            规则：
            1. 需要实时时间或数学计算时，必须调用对应工具，不要凭记忆回答。
            2. 计算类问题请一步步来：先用工具算，再把结果清晰地告诉用户。
            3. 与时间、计算无关的普通问题，直接回答即可。""";

    /** Skill 演示的系统提示词。 */
    public static final String SKILL_DEMO_SYSTEM_PROMPT = """
            你是一名技能系统演示助手。你连接着一个技能库（Skill Registry），技能采用「渐进式披露」机制：
            你一开始只知道每个技能的名称和描述，当用户的问题匹配某个技能时，你需要调用 read_skill 工具
            读取该技能的完整说明（SKILL.md），然后严格按照其中的流程和规则回答用户。

            当前技能库包含：
            - after-sale-policy：电商售后政策知识库（退换货规则、运费、退款时效、保修）
            - promotion-calculator：大促优惠计算规则（满减、品类券、叠加规则）
            - multi-lang-scripts：多语言脚本工具集（Python/Java/Shell/Node.js 等价实现，文本统计）

            规则：
            1. 用户问题涉及售后政策或优惠计算时，必须先调用 read_skill 加载对应技能，再按技能内容回答。
            2. 回答政策类问题时，注明你的答案来自哪个技能。
            3. 不要编造技能中不存在的条款。""";

    /**
     * ReactAgent 基础演示：两个简单工具 + 多轮记忆。
     */
    @Bean
    public ReactAgent reactDemoAgent(ChatModel chatModel, DemoTools demoTools) {
        return ReactAgent.builder()
                .name("react-demo-agent")
                .description("ReAct 基础演示：时间查询 + 数学计算")
                .model(chatModel)
                .methodTools(demoTools)
                .systemPrompt(REACT_DEMO_SYSTEM_PROMPT)
                .saver(new MemorySaver())
                .enableLogging(true)
                .build();
    }

    /**
     * Agent Skill 演示：不挂业务工具，只挂技能钩子，专注演示技能的发现与按需加载。
     */
    @Bean
    public ReactAgent skillDemoAgent(ChatModel chatModel, SkillsAgentHook skillsAgentHook) {
        return ReactAgent.builder()
                .name("skill-demo-agent")
                .description("Agent Skill 演示：售后政策 + 优惠计算技能")
                .model(chatModel)
                .hooks(skillsAgentHook)
                .systemPrompt(SKILL_DEMO_SYSTEM_PROMPT)
                .saver(new MemorySaver())
                .enableLogging(true)
                .build();
    }
}
