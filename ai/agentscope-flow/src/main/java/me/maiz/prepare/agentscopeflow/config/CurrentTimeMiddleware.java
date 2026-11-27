package me.maiz.prepare.agentscopeflow.config;

import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 在系统提示词末尾注入"当前时间"。
 *
 * <p>评估子代理要算"距投标截止还剩几天"，模型自己不知道今天几号，
 * 所以每次调用前把真实时间补进提示词，而不是让模型猜。
 */
@Component
public class CurrentTimeMiddleware implements MiddlewareBase {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
        String now = LocalDateTime.now().format(FORMATTER);
        return Mono.just(currentPrompt
                + "\n\n## 当前时间\n今天是 " + now
                + "。计算剩余天数一律以此为准。");
    }
}
