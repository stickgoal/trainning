package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** GET /v1/conversations 响应：当前用户的会话列表（按最近活跃排序） */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConversationPage(
        List<Conversation> data,
        @JsonProperty("has_more") Boolean hasMore,
        Integer limit) {
}
