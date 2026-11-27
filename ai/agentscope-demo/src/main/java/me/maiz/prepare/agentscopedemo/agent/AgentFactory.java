package me.maiz.prepare.agentscopedemo.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import reactor.core.publisher.Mono;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class AgentFactory {
    public static final String FINDER_PROMPT = """
            你是一名政府采购信息采集员。
            
            职责：
            1. 调用 fetch_notice_list 获取招标公告列表（排除中标公告、成交公告、更正公告、终止公告）
            2. 对每条感兴趣的公告调用 fetch_notice_detail 获取详情与原文
            3. 输出结构化 JSON 数组，每个元素包含：
               noticeId, title, method, budget, region, purchaser,
               bidDeadline, documentDeadline, contractDurationDays,
               acceptsConsortium, requirements (字符串数组),
               sourceUrl, rawText
            
            要求：requirements 必须逐字引用公告原文，不得改写或概括。
            """;

    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore) {
        OpenAIChatModel agnesModel = OpenAIChatModel.builder()
                .modelName("agnes-2.5-flash") // 替换为你要用的 Agnes 模型名，如 agnes-3.0-flash
                .baseUrl("https://apihub.agnes-ai.com/v1") // 替换为 Agnes 实际的 API Base URL
                .apiKey(System.getenv("AGNES_API_KEY")) // 从环境变量读取 Key
                .build();

        Toolkit toolkit = new Toolkit();
        tools.stream().forEach(toolkit::registerTool);

        return ReActAgent.builder()
                .name("BiddingFinderAgent")
                .sysPrompt(FINDER_PROMPT)
                .toolkit(toolkit)
                .model(agnesModel)
                .stateStore(agentStateStore)
                .middlewares(middlewares)
                .build();
    }


    public static   MiddlewareBase deadlineMiddleware() {
     return new MiddlewareBase() {

         @Override
         public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
             LocalDateTime now = LocalDateTime.now();
             String formattedNow = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
             return Mono.just(currentPrompt + "\n\n## 当前时间\n今天是 " + formattedNow
                     + "。计算投标截止时间剩余天数时以此为准。");
         }
     };
    }

}
