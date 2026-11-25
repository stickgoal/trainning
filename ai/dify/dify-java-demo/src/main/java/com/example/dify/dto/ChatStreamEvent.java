package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 流式聊天 SSE 事件（已解析）。
 *
 * <p>Dify 把事件类型放在 JSON 的 {@code event} 字段中：
 * <ul>
 *   <li>{@code message}：增量回答（{@code answer} 是这一小段文本，拼起来才是完整回答）</li>
 *   <li>{@code message_end}：本轮结束，{@code metadata} 带 token 用量和知识库引用</li>
 *   <li>{@code agent_message} / {@code agent_thought}：Agent 应用专用</li>
 *   <li>{@code error}：出错，{@code status}/{@code code}/{@code message} 描述原因</li>
 *   <li>{@code ping}：心跳，客户端应忽略</li>
 * </ul>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatStreamEvent(
        String event,
        @JsonProperty("task_id") String taskId,
        @JsonProperty("message_id") String messageId,
        @JsonProperty("conversation_id") String conversationId,
        String answer,
        @JsonProperty("created_at") Long createdAt,
        ChatMessageResponse.ChatMetadata metadata) {

    public boolean isMessage() {
        return "message".equals(event);
    }

    public boolean isEnd() {
        return "message_end".equals(event);
    }

    public boolean isError() {
        return "error".equals(event);
    }
}
