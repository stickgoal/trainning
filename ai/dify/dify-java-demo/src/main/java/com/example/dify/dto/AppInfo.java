package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * GET /v1/info 响应：应用基本信息。常用来验证 API Key 是否配错。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AppInfo(
        String name,
        String description,
        List<String> tags,
        /** chat / advanced-chat / workflow / agent-chat / completion */
        String mode,
        @JsonProperty("author_name") String authorName) {
}
