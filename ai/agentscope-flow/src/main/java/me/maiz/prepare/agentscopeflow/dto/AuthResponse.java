package me.maiz.prepare.agentscopeflow.dto;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresIn,
        Long userId,
        String username,
        String nickname
) {
}
