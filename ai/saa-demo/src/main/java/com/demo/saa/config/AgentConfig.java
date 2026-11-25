package com.demo.saa.config;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.skills.SkillsAgentHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alibaba.cloud.ai.graph.skills.registry.SkillRegistry;
import com.alibaba.cloud.ai.graph.skills.registry.classpath.ClasspathSkillRegistry;
import com.alibaba.cloud.ai.graph.skills.registry.filesystem.FileSystemSkillRegistry;
import org.springframework.beans.factory.annotation.Value;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.util.StringUtils;

import com.demo.saa.agent.tools.LogisticsTools;
import com.demo.saa.agent.tools.OrderTools;
import com.demo.saa.agent.tools.ProductTools;
import com.demo.saa.agent.tools.RefundTools;

/**
 * 智能体装配配置。
 *
 * <p>核心内容：
 * <ul>
 *     <li>{@link SkillRegistry}：优先从配置的文件系统目录加载技能，未配置时回退到 classpath:{@code skills/} 目录；</li>
 *     <li>{@link SkillsAgentHook}：技能系统与 Agent 的桥梁，向模型注入技能列表并提供 {@code read_skill} 工具；</li>
 *     <li>{@link ReactAgent}：业务客服 Agent，组合「业务工具 + 技能系统 + 多轮记忆」。</li>
 * </ul>
 */
@Configuration
public class AgentConfig {

    /** 业务客服 Agent 的系统提示词。 */
    public static final String CUSTOMER_SERVICE_SYSTEM_PROMPT = """
            你是一名专业、耐心、友好的电商智能客服「小助手」，服务一家综合性电商平台。

            【你可以使用的能力】
            1. 订单工具：查询订单详情、订单状态、用户全部订单
            2. 物流工具：查询物流轨迹、预计送达时间
            3. 退款工具：申请退款（含业务规则校验）、查询退款进度
            4. 商品工具：搜索商品、查看商品详情、品类热销推荐
            5. 技能系统：内置 after-sale-policy（售后政策）、promotion-calculator（优惠计算）与 multi-lang-scripts（多语言脚本示例）三个技能

            【工作原则】
            1. 涉及订单、物流、退款、商品的问题，必须调用对应工具获取真实数据后回答，严禁编造订单号、金额、物流信息。
            2. 用户咨询售后政策（退换货规则、7天无理由、运费、退款时效、保修等）时，必须先读取 after-sale-policy 技能，按技能中的政策口径回答。
            3. 用户询问优惠怎么算、最终多少钱时，先读取 promotion-calculator 技能，再结合订单/商品工具的数据按技能规定的流程计算，必须展示计算过程。
            4. 工具返回的结果已足够回答时，直接基于结果组织语言，不要调用多余的工具。
            5. 回答简洁清晰：订单号、金额、时间等关键信息必须准确呈现；政策类回答先给结论再给依据。
            6. 工具返回"申请失败"时，将失败原因如实告知用户，并给出可行的替代建议。
            7. 遇到你无法处理的问题（如人工投诉、账号被盗），明确告知用户可转人工客服，服务时间 9:00-21:00。
            """;

    /**
     * 技能注册中心。
     *
     * <p>加载策略：
     * <ol>
     *     <li>配置了 {@code saa.skills.directory} 且目录存在 → {@link FileSystemSkillRegistry}（便于开发期热更新 SKILL.md）；</li>
     *     <li>否则 → {@link ClasspathSkillRegistry}（classpath:skills/，IDE 与 jar 包均可运行）。</li>
     * </ol>
     */
    @Bean
    public SkillRegistry skillRegistry(
            @Value("${saa.skills.directory:}") String skillsDirectory) {

        if (StringUtils.hasText(skillsDirectory)) {
            Path dir = Path.of(skillsDirectory);
            if (Files.isDirectory(dir)) {
                return FileSystemSkillRegistry.builder()
                        .projectSkillsDirectory(new FileSystemResource(dir))
                        .build();
            }
        }
        // 默认从 classpath 的 skills/ 目录加载（src/main/resources/skills）
        return ClasspathSkillRegistry.builder()
                .classpathPath("skills")
                .build();
    }

    /**
     * 技能钩子：把 SkillRegistry 接入 ReactAgent。
     * 模型通过它感知技能列表（名称+描述），并按需调用 read_skill 工具加载 SKILL.md 全文。
     */
    @Bean
    public SkillsAgentHook skillsAgentHook(SkillRegistry skillRegistry) {
        return SkillsAgentHook.builder()
                .skillRegistry(skillRegistry)
                .build();
    }

    /**
     * 电商智能客服 Agent（真实业务场景）。
     *
     * <p>装配要点：
     * <ul>
     *     <li>{@code methodTools(...)}：传入带 @Tool 注解的 Spring Bean，框架扫描并注册其中的工具方法；</li>
     *     <li>{@code hooks(skillsAgentHook)}：挂载技能系统；</li>
     *     <li>{@code saver(MemorySaver)}：会话记忆，配合 RunnableConfig.threadId 实现多轮对话上下文。</li>
     * </ul>
     */
    @Bean
    public ReactAgent customerServiceReactAgent(
            ChatModel chatModel,
            OrderTools orderTools,
            LogisticsTools logisticsTools,
            RefundTools refundTools,
            ProductTools productTools,
            SkillsAgentHook skillsAgentHook) {

        return ReactAgent.builder()
                .name("customer-service-agent")
                .description("电商智能客服：处理订单查询、物流跟踪、退款申请、商品咨询、售后政策解答")
                .model(chatModel)
                .methodTools(orderTools, logisticsTools, refundTools, productTools)
                .hooks(skillsAgentHook)
                .systemPrompt(CUSTOMER_SERVICE_SYSTEM_PROMPT)
                .saver(new MemorySaver())
                .enableLogging(true)
                .build();
    }
}
