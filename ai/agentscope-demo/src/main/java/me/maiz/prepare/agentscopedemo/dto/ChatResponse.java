package me.maiz.prepare.agentscopedemo.dto;

import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;

import java.util.List;
import java.util.Map;

public record ChatResponse(
        String role,
        String answer,
        List<ContentBlock> blocks,
        String messageId,
        String sessionId,
        String timestamp,
        Map<String, Object> metadata
) {

   public static ChatResponse fromMsg(Msg msg, String sessionId) {
        String role = msg.getRole() != null ? msg.getRole().name().toLowerCase() : null;
        return new ChatResponse(
                role,
                msg.getTextContent(),
                msg.getContent(),
                msg.getId(),
                sessionId,
                msg.getTimestamp(),
                msg.getMetadata());
    }

}