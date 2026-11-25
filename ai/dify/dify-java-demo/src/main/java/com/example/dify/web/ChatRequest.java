package com.example.dify.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** POST /api/chat、/api/chat/stream 请求体 */
public record ChatRequest(
        /**
         * 终端用户标识。Dify 用它隔离不同用户的会话/文件，同一 user 才能续上会话。
         * 允许缺省——缺省时由服务端回落到 dify.default-user。
         */
        String user,
        @NotBlank(message = "query 不能为空")
        @Size(max = 4000, message = "query 超长")
        String query,
        /** 应用自定义变量，key 需与 Dify 应用里定义的变量名一致 */
        Map<String, Object> inputs) {
}
