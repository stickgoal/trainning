package com.example.dify.service;

import com.example.dify.client.DifyWorkflowClient;
import com.example.dify.dto.WorkflowRunRequest;
import com.example.dify.dto.WorkflowRunResponse;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 工作流业务层。工作流无会话状态，每次调用独立执行。
 */
@Service
public class WorkflowService {

    private final DifyWorkflowClient client;

    public WorkflowService(DifyWorkflowClient client) {
        this.client = client;
    }

    /** 运行工作流并等待结果 */
    public WorkflowRunResponse run(Map<String, Object> inputs, String user) {
        return client.run(WorkflowRunRequest.builder()
                .inputs(inputs)
                .user(user)
                .build());
    }

    /** 停止正在运行的工作流任务 */
    public void stop(String taskId, String user) {
        client.stop(taskId, user);
    }
}
