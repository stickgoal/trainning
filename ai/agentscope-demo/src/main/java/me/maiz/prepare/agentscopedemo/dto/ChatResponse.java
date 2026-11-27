package me.maiz.prepare.agentscopedemo.dto;

import io.agentscope.core.message.Msg;

public record ChatResponse(
        String role,
        String answer,
        String messageId,
        String sessionId,
        String timestamp
) {

   public static ChatResponse fromMsg(Msg msg, String sessionId) {
        String role = msg.getRole() != null ? msg.getRole().name().toLowerCase() : null;
        return new ChatResponse(role, msg.getTextContent(), msg.getId(), sessionId, msg.getTimestamp());
    }

}