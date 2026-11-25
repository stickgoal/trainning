package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/** GET /v1/conversations 响应中的单个会话 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Conversation(
        String id,
        String name,
        Map<String, Object> inputs,
        String status,
        @JsonProperty("created_at") Long createdAt) {
}
