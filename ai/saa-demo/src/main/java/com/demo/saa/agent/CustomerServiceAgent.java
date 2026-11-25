package com.demo.saa.agent;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * 电商智能客服 Agent 门面：封装 ReactAgent 的调用细节（会话管理、同步/流式）。
 *
 * <p>多轮对话通过 {@link RunnableConfig} 的 threadId 实现：
 * 同一 threadId 的对话历史由 {@code MemorySaver} 持久保留，不同 threadId 相互隔离。
 */
@Component
public class CustomerServiceAgent {

    private static final Logger log = LoggerFactory.getLogger(CustomerServiceAgent.class);

    private final ReactAgent reactAgent;

    public CustomerServiceAgent(@Qualifier("customerServiceReactAgent") ReactAgent customerServiceReactAgent) {
        this.reactAgent = customerServiceReactAgent;
    }

    /**
     * 同步对话：阻塞直到 Agent 完成完整的「推理-工具-观察」循环，返回最终回复。
     *
     * @param sessionId 会话ID（同一会话保持上下文）；为空时自动生成
     * @param message   用户消息
     * @return 最终回复文本
     */
    public String chat(String sessionId, String message) {
        String threadId = resolveSessionId(sessionId);
        RunnableConfig config = RunnableConfig.builder().threadId(threadId).build();
        long start = System.currentTimeMillis();
        try {
            AssistantMessage reply = reactAgent.call(message, config);
            log.info("[agent] session={} cost={}ms replyLength={}",
                    threadId, System.currentTimeMillis() - start, reply.getText().length());
            return reply.getText();
        } catch (GraphRunnerException e) {
            log.error("[agent] session={} 执行失败", threadId, e);
            throw new AgentExecutionException("智能客服执行失败：" + e.getMessage(), e);
        }
    }

    /**
     * 流式对话：逐段返回模型输出（SSE）。
     *
     * @param sessionId 会话ID
     * @param message   用户消息
     * @return 文本片段流
     */
    public Flux<String> stream(String sessionId, String message) {
        String threadId = resolveSessionId(sessionId);
        RunnableConfig config = RunnableConfig.builder().threadId(threadId).build();
        Flux<Message> messages;
        try {
            messages = reactAgent.streamMessages(message, config);
        } catch (GraphRunnerException e) {
            return Flux.error(new AgentExecutionException("智能客服执行失败：" + e.getMessage(), e));
        }
        // 只推送助手的文本增量，过滤掉工具调用阶段的中间消息与空片段
        return messages
                .filter(m -> m instanceof AssistantMessage)
                .map(Message::getText)
                .filter(StringUtils::hasText);
    }

    /**
     * Agent 元信息（展示装配了哪些能力）。
     */
    public String describe() {
        return String.format("""
                        Agent 名称：%s
                        Agent 描述：%s
                        运行模式：ReAct（推理 + 行动）
                        工具：订单查询、物流跟踪、退款申请与进度、商品搜索与推荐
                        技能：after-sale-policy（售后政策）、promotion-calculator（优惠计算）
                        记忆：MemorySaver（内存会话记忆，按 threadId 隔离）""",
                reactAgent.name(), reactAgent.description());
    }

    private String resolveSessionId(String sessionId) {
        return StringUtils.hasText(sessionId) ? sessionId : UUID.randomUUID().toString();
    }

    /**
     * Agent 执行异常。
     */
    public static class AgentExecutionException extends RuntimeException {
        public AgentExecutionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
