package com.example.dify.web;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

/** POST /api/workflow/run 请求体 */
public record WorkflowRequest(
        /** 工作流输入变量，key 需与「开始」节点定义的变量名一致 */
        Map<String, Object> inputs,
        @NotBlank(message = "user 不能为空")
        String user) {
}
