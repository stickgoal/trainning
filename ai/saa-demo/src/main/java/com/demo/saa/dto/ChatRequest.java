package com.demo.saa.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 对话请求。
 *
 * @param sessionId 会话ID；同一 sessionId 保持多轮上下文，为空则服务端生成并随响应返回
 * @param message   用户消息
 */
public record ChatRequest(

        String sessionId,

        @NotBlank(message = "message 不能为空")
        String message) {
}
