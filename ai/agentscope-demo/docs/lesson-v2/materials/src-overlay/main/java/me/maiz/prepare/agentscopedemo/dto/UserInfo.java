package me.maiz.prepare.agentscopedemo.dto;

import java.time.LocalDateTime;

public record UserInfo(
        Long id,
        String username,
        String nickname,

        LocalDateTime createdAt
) {
}
