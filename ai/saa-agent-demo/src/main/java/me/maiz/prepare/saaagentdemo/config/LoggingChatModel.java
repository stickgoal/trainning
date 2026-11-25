package me.maiz.prepare.saaagentdemo.config;

import org.apache.commons.lang3.builder.ReflectionToStringBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

public class LoggingChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(LoggingChatModel.class);
    private final ChatModel delegate;

    public LoggingChatModel(ChatModel delegate) {
        this.delegate = delegate;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        // 打印发给大模型完整消息
        log.info("===== LLM Prompt =====");
        prompt.getInstructions().forEach(msg -> log.info("{} : {}, meta: {}", msg.getMessageType(), msg.getText(),msg.getMetadata()));
//        log.info("chat options:{}", ReflectionToStringBuilder.toString(prompt.getOptions()));
        log.info("===== End Prompt =====");
        ChatResponse response = delegate.call(prompt);

        // 打印大模型返回结果
        log.info("===== START LLM Response =====");
        log.info("Result: {}", response.getResult().getOutput().getText());
        log.info("Usage: {}", response.getMetadata().getUsage());
        log.info("====== END LLM Response =====");
        return response;
    }
}