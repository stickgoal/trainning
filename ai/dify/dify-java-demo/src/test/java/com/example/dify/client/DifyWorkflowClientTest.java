package com.example.dify.client;

import com.example.dify.dto.WorkflowRunRequest;
import com.example.dify.dto.WorkflowRunResponse;
import com.example.dify.support.MockDifyServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DifyWorkflowClientTest {

    private MockDifyServer server;
    private DifyWorkflowClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockDifyServer(request -> {
            if ("POST".equals(request.method()) && request.path().equals("/v1/workflows/run")) {
                return MockDifyServer.StubResponse.json("""
                        {
                          "workflow_run_id": "fb47b2e6-5e43-4f90-be01-d5c5a088d156",
                          "task_id": "c3800678-a077-43df-a102-53f23ed20b88",
                          "data": {
                            "id": "fb47b2e6-5e43-4f90-be01-d5c5a088d156",
                            "workflow_id": "7c3e33d4-2a8b-4e5f-9b1a-d3c6e8f12345",
                            "status": "succeeded",
                            "outputs": {"result": "Bonjour le monde"},
                            "error": null,
                            "elapsed_time": 1.23,
                            "total_steps": 3,
                            "total_tokens": 150,
                            "created_at": 1705407629,
                            "finished_at": 1705407630
                          }
                        }
                        """);
            }
            if ("POST".equals(request.method()) && request.path().startsWith("/v1/workflows/tasks/")) {
                return MockDifyServer.StubResponse.json(204, "");
            }
            return MockDifyServer.StubResponse.json(404, "{\"code\":\"not_found\",\"message\":\"Not Found\"}");
        });
        client = new DifyWorkflowClient(RestClient.builder()
                .baseUrl(server.baseUrl())
                .build());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void run_parsesOutputs() {
        WorkflowRunResponse resp = client.run(WorkflowRunRequest.builder()
                .inputs(Map.of("query", "Translate this to French: Hello world"))
                .user("user_workflow_456")
                .build());

        assertEquals("succeeded", resp.data().status());
        assertEquals("Bonjour le monde", resp.data().outputs().get("result"));
        assertEquals(150, resp.data().totalTokens());
        assertEquals("c3800678-a077-43df-a102-53f23ed20b88", resp.taskId());

        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("/v1/workflows/run", req.path());
        assertTrue(req.body().contains("\"inputs\""));
        assertTrue(req.body().contains("\"response_mode\":\"blocking\""));
    }

    @Test
    void stop_postsToTaskStopEndpoint() {
        client.stop("task-abc", "u-1");
        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("/v1/workflows/tasks/task-abc/stop", req.path());
        assertTrue(req.body().contains("\"user\":\"u-1\""));
    }
}
