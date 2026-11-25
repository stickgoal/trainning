package com.demo.saa.dto;

/**
 * 对话响应。
 *
 * @param sessionId 会话ID（后续轮次请复用）
 * @param reply     Agent 回复文本
 */
public record ChatResponse(String sessionId, String reply) {

    public static ChatResponse of(String sessionId, String reply) {
        return new ChatResponse(sessionId, reply);
    }
}
