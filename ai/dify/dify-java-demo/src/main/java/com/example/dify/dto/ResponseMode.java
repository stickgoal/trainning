package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Dify 响应模式。
 *
 * <ul>
 *   <li>{@link #BLOCKING}：等模型生成完，一次性返回 JSON。适合非交互场景（工作流、后台任务）。</li>
 *   <li>{@link #STREAMING}：SSE 流式返回。适合聊天界面（打字机效果）。</li>
 * </ul>
 */
public enum ResponseMode {

    BLOCKING("blocking"),
    STREAMING("streaming");

    private final String value;

    ResponseMode(String value) {
        this.value = value;
    }

    /** 序列化成 Dify API 要求的小写字符串 */
    @JsonValue
    public String getValue() {
        return value;
    }
}
