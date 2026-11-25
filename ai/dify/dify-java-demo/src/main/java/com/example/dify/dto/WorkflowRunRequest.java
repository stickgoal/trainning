package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * POST /v1/workflows/run 请求体（工作流接口）。
 *
 * <p>{@code inputs} 的 key 必须与工作流「开始」节点定义的变量名一致，
 * 变量名/类型可在 Dify 控制台 → 应用 → 访问 API → 「获取应用参数」查看。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkflowRunRequest(
        Map<String, Object> inputs,
        String user,
        @JsonProperty("response_mode") ResponseMode responseMode) {

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private Map<String, Object> inputs = Map.of();
        private String user;
        private ResponseMode responseMode = ResponseMode.BLOCKING;

        public Builder inputs(Map<String, Object> inputs) {
            this.inputs = inputs;
            return this;
        }

        public Builder user(String user) {
            this.user = user;
            return this;
        }

        public Builder responseMode(ResponseMode responseMode) {
            this.responseMode = responseMode;
            return this;
        }

        public WorkflowRunRequest build() {
            return new WorkflowRunRequest(inputs, user, responseMode);
        }
    }
}
