package me.maiz.prepare.agentscopedemo.dto;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresIn,
        Long userId,
        String username,
        String nickname
) {
}
