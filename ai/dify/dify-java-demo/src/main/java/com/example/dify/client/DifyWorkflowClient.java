package com.example.dify.client;

import com.example.dify.dto.WorkflowRunRequest;
import com.example.dify.dto.WorkflowRunResponse;
import com.example.dify.exception.DifyApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpRequest;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Dify 工作流接口客户端（阻塞模式）。
 *
 * <p>对应 Dify 文档「Workflow App API」：
 * POST /v1/workflows/run、POST /v1/workflows/tasks/{task_id}/stop。
 *
 * <p>工作流是无状态的：每次调用独立执行，{@code inputs} 的 key 必须与
 * 「开始」节点的变量名一致。
 */
@Service
public class DifyWorkflowClient {

    private static final Logger log = LoggerFactory.getLogger(DifyWorkflowClient.class);

    private final RestClient restClient;

    public DifyWorkflowClient(@Qualifier("difyRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /** 运行工作流并等待结果 */
    public WorkflowRunResponse run(WorkflowRunRequest request) {
        log.debug("调用 Dify workflows/run: inputs={}", request.inputs().keySet());
        return restClient.post()
                .uri("/workflows/run")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(WorkflowRunResponse.class);
    }

    /**
     * 停止正在运行的工作流任务。只有流式模式能中途停止——
     * 阻塞模式调用返回时任务早已结束。
     */
    public void stop(String taskId, String user) {
        restClient.post()
                .uri("/workflows/tasks/{taskId}/stop", taskId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("user", user))
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .toBodilessEntity();
    }

    /** 把 Dify 的 4xx/5xx 响应转换成 DifyApiException（ErrorHandler 必须 void + throw） */
    private void handleError(HttpRequest request, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String body;
        try {
            body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            body = "<错误体读取失败: " + e.getMessage() + ">";
        }
        log.warn("Dify 返回错误: status={}, body={}", status, body);
        throw new DifyApiException(status, body);
    }
}
