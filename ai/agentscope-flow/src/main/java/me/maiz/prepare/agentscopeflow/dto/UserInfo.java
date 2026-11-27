package me.maiz.prepare.agentscopeflow.dto;

import java.time.LocalDateTime;

public record UserInfo(
        Long id,
        String username,
        String nickname,
        LocalDateTime createdAt
) {
}
