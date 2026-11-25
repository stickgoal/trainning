package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 流式工作流 SSE 事件（已解析）。
 *
 * <p>事件类型（{@code event}）：
 * <ul>
 *   <li>{@code workflow_started}：工作流开始，{@code data} 含 inputs</li>
 *   <li>{@code node_started} / {@code node_finished}：节点开始/结束，{@code data} 含节点 id、title、outputs</li>
 *   <li>{@code workflow_finished}：工作流结束，{@code data} 含 status、outputs、usage</li>
 *   <li>{@code error}：出错</li>
 * </ul>
 *
 * <p>{@code data} 用 {@link JsonNode} 承载：不同事件的 data 结构差异很大，
 * 需要哪个字段再按名取（{@code data.path("outputs").path("result").asText()}），
 * 比为每种事件建一个 DTO 省事且不会因漏字段解析失败。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkflowStreamEvent(
        String event,
        @JsonProperty("task_id") String taskId,
        @JsonProperty("workflow_run_id") String workflowRunId,
        @JsonProperty("created_at") Long createdAt,
        JsonNode data) {

    public boolean isFinished() {
        return "workflow_finished".equals(event);
    }

    public boolean isError() {
        return "error".equals(event);
    }
}
