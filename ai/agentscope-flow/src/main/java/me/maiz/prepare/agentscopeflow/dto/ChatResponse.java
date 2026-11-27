package me.maiz.prepare.agentscopeflow.dto;

public record ChatResponse(
        String answer,
        String messageId,
        String sessionId,
        String timestamp
) {
}
