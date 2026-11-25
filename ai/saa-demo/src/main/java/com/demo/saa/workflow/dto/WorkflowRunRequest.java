package com.demo.saa.workflow.dto;

import java.util.Map;

/**
 * 工作流执行请求。
 *
 * @param input 工作流输入（Map，序列化为 JSON 后作为 Agent 输入；
 *              支持 {"input": "..."} 直接给一句话）
 */
public record WorkflowRunRequest(

        Map<String, Object> input) {

    public WorkflowRunRequest {
        if (input == null) {
            input = Map.of();
        }
    }
}
