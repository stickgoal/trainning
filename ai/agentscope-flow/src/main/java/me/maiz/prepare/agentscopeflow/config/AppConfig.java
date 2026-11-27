package me.maiz.prepare.agentscopeflow.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.subagent.SubAgentConfig;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import me.maiz.prepare.agentscopeflow.agent.EvaluatorSubAgent;
import me.maiz.prepare.agentscopeflow.agent.SearchSubAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 多子代理流程的装配。
 *
 * <p>整体结构：
 * <pre>
 *                    ┌──────────────────────────┐
 *   用户问题 ───────▶ │  BiddingFlowAgent（编排） │
 *                    └───────┬──────────┬───────┘
 *                工具调用     │          │  工具调用
 *                    ┌───────▼───────┐ ┌─▼──────────────────┐
 *                    │ 检索子代理     │ │ 评估子代理          │
 *                    │ SearchSubAgent│ │ EvaluatorSubAgent  │
 *                    └───────┬───────┘ └────────────────────┘
 *                    两个抓取工具          无工具，只做判断
 * </pre>
 *
 * <p>关键点：子代理不是被 new 出来直接调用的，而是通过
 * {@code toolkit.registration().subAgent(...)} 注册成<b>工具</b>，
 * 由编排代理在 ReAct 循环里自行决定何时调用——这就是 AgentScope 的 subagent 机制。
 */
@Configuration
public class AppConfig {

    private static final String FLOW_PROMPT = """
            你是招标机会分析的流程调度员。你手下有两个子代理，以工具形式提供：
            - search_bidding_notices：检索并抓取招标公告，只负责"找"。
            - evaluate_bid_fitness：评估单条公告是否适合本公司投标，只负责"评"。

            ## 必须严格执行的流程
            1. 检索：调用 search_bidding_notices，把用户的检索条件（地域、关键词、条数）完整传给它。
            2. 评估：对检索结果里的每一条公告，单独调用一次 evaluate_bid_fitness，
               把该条公告的 JSON 原样作为 message 传进去。
               - 一次调用只评估一条，不得合并、不得跳过。
               - 不得用你自己的判断替代子代理的结论。
            3. 汇总：全部公告评估完成后，输出最终报告。

            ## 最终报告格式（Markdown）
            ### 一、结论概览
            | 项目名称 | 预算(元) | 投标截止 | 剩余天数 | 评估结论 | 匹配度 |
            按匹配度从高到低排序，"不合适"的项目排在表格末尾。

            ### 二、重点项目分析
            对每个"合适"或"待确认"的项目，分点写：匹配点、缺口、风险、来源链接。

            ### 三、不建议投标
            列出"不合适"的项目，每条给一句话原因。

            ## 硬性约束
            - 没有调用 search_bidding_notices 之前，不得给出任何项目信息。
            - 没有调用 evaluate_bid_fitness 的项目，不得出现在报告里。
            - 报告里的结论、分数、剩余天数必须来自子代理返回的 JSON，不得自行计算或改写。
            - 检索结果为空时，直接回复"未检索到符合条件的招标公告"，不要编造项目。
            - 调用工具前不要输出"我先去检索"这类过程说明，直接调用。
            """;

    /**
     * 三个代理共用一个模型客户端。
     *
     * <p>想给评估子代理换更强的模型时，把这里的 Bean 拆成两个即可：
     * 子代理的构造参数类型是 {@code Model}，注入哪个 Bean 由你决定。
     */
    @Bean
    public OpenAIChatModel chatModel() {
        return OpenAIChatModel.builder()
                .modelName(envOrDefault("AGNES_MODEL", "agnes-2.5-flash"))
                .baseUrl(envOrDefault("AGNES_BASE_URL", "https://apihub.agnes-ai.com/v1"))
                .apiKey(System.getenv("AGNES_API_KEY"))
                .build();
    }

    /**
     * 编排代理：对外唯一入口，内部把两个子代理当工具用。
     */
    @Bean
    public ReActAgent biddingFlowAgent(OpenAIChatModel chatModel,
                                       SearchSubAgent searchSubAgent,
                                       EvaluatorSubAgent evaluatorSubAgent,
                                       CurrentTimeMiddleware currentTimeMiddleware) {

        Toolkit toolkit = new Toolkit();

        toolkit.registration()
                .subAgent(
                        searchSubAgent,
                        SubAgentConfig.builder()
                                .toolName(SearchSubAgent.TOOL_NAME)
                                .description("检索政府采购招标公告并抓取公告原文。"
                                        + "入参 message 写清楚检索条件（地域、关键词、条数），"
                                        + "返回候选公告的 JSON 数组（含资格要求原文与公告链接）。")
                                // 关掉事件转发：子代理的内部事件不再序列化进父代理的流，
                                // SSE 只保留编排代理的正文和两个阶段提示，输出更干净
                                .forwardEvents(false)
                                .build())
                .apply();

        toolkit.registration()
                .subAgent(
                        evaluatorSubAgent,
                        SubAgentConfig.builder()
                                .toolName(EvaluatorSubAgent.TOOL_NAME)
                                .description("评估单条招标公告是否适合本公司投标。"
                                        + "入参 message 必须是 search_bidding_notices 返回的"
                                        + "其中一条公告 JSON（一次只传一条），"
                                        + "返回含 verdict / score / gaps / risks 的 JSON 结论。")
                                .forwardEvents(false)
                                .build())
                .apply();

        return ReActAgent.builder()
                .name("BiddingFlowAgent")
                .description("招标机会分析流程编排代理：先检索、再逐条评估、最后汇总报告")
                .sysPrompt(FLOW_PROMPT)
                .model(chatModel)
                .toolkit(toolkit)
                .middleware(currentTimeMiddleware)
                // 1 次检索 + N 次评估 + 1 次汇总，轮次要给够
                .maxIters(40)
                .build();
    }

    private static String envOrDefault(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
