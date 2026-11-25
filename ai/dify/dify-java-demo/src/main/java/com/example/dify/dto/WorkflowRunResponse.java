package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * POST /v1/workflows/run 阻塞模式响应。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkflowRunResponse(
        @JsonProperty("workflow_run_id") String workflowRunId,
        @JsonProperty("task_id") String taskId,
        WorkflowRunData data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkflowRunData(
            String id,
            @JsonProperty("workflow_id") String workflowId,
            /** succeeded / failed / stopped */
            String status,
            /** 工作流「结束」节点输出的变量 */
            Map<String, Object> outputs,
            String error,
            @JsonProperty("elapsed_time") Double elapsedTime,
            @JsonProperty("total_steps") Integer totalSteps,
            @JsonProperty("total_tokens") Integer totalTokens,
            @JsonProperty("created_at") Long createdAt,
            @JsonProperty("finished_at") Long finishedAt) {
    }
}
