package com.example.dify.client;

import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.dto.ResponseMode;
import com.example.dify.dto.WorkflowRunRequest;
import com.example.dify.dto.WorkflowStreamEvent;
import com.example.dify.support.MockDifyServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SSE 流式客户端测试：MockDifyServer 按 Dify 真实的 SSE 格式推送事件，
 * 验证 Spring 的 ServerSentEvent 解码 + 我们的事件解析/过滤逻辑。
 */
class DifyStreamingClientTest {

    /** Dify 真实的 SSE 格式：只有 data: 行，事件类型在 JSON 的 event 字段里 */
    private static final String CHAT_SSE = """
            data: {"event":"message","task_id":"t1","message_id":"m1","conversation_id":"c1","answer":"你好","created_at":1}

            data: {"event":"message","task_id":"t1","message_id":"m1","conversation_id":"c1","answer":"，世界","created_at":2}

            data: {"event":"message_end","task_id":"t1","message_id":"m1","conversation_id":"c1","metadata":{"usage":{"prompt_tokens":10,"completion_tokens":32,"total_tokens":42,"latency":0.5}}}

            data: {"event":"ping"}

            """;

    private static final String WORKFLOW_SSE = """
            data: {"event":"workflow_started","task_id":"t1","workflow_run_id":"w1","created_at":1,"data":{"id":"w1","inputs":{"query":"hi"}}}

            data: {"event":"node_started","task_id":"t1","workflow_run_id":"w1","created_at":2,"data":{"node_id":"llm","title":"代码审查 LLM","node_type":"llm"}}

            data: {"event":"workflow_finished","task_id":"t1","workflow_run_id":"w1","created_at":3,"data":{"id":"w1","status":"succeeded","outputs":{"result":"审查通过"},"total_tokens":88}}

            """;

    private MockDifyServer server;
    private DifyStreamingClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockDifyServer(request -> {
            if (request.path().equals("/v1/chat-messages")) {
                return MockDifyServer.StubResponse.sse(CHAT_SSE);
            }
            if (request.path().equals("/v1/workflows/run")) {
                return MockDifyServer.StubResponse.sse(WORKFLOW_SSE);
            }
            return MockDifyServer.StubResponse.json(404, "{\"code\":\"not_found\"}");
        });
        client = new DifyStreamingClient(
                WebClient.builder().baseUrl(server.baseUrl()).build(),
                new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void streamChat_parsesEventsAndFiltersPing() {
        List<ChatStreamEvent> events = client.streamChat(ChatMessageRequest.builder()
                        .query("你好")
                        .user("u-1")
                        .responseMode(ResponseMode.STREAMING)
                        .build())
                .collectList()
                .block(Duration.ofSeconds(10));

        assertNotNull(events);
        assertEquals(3, events.size(), "ping 心跳应被过滤掉");

        assertEquals("message", events.get(0).event());
        assertEquals("你好", events.get(0).answer());
        assertEquals("c1", events.get(0).conversationId());

        assertEquals("你好，世界", events.get(0).answer() + events.get(1).answer(), "增量文本可拼接");

        ChatStreamEvent end = events.get(2);
        assertEquals("message_end", end.event());
        assertEquals(42, end.metadata().usage().totalTokens());

        // 发出的请求必须是 streaming 模式
        assertTrue(server.firstRequest().body().contains("\"response_mode\":\"streaming\""));
    }

    @Test
    void streamWorkflow_parsesNodeEvents() {
        List<WorkflowStreamEvent> events = client.streamWorkflow(WorkflowRunRequest.builder()
                        .inputs(java.util.Map.of("query", "hi"))
                        .user("u-1")
                        .build())
                .collectList()
                .block(Duration.ofSeconds(10));

        assertNotNull(events);
        assertEquals(3, events.size());
        assertEquals("workflow_started", events.get(0).event());
        assertEquals("node_started", events.get(1).event());
        assertTrue(events.get(2).isFinished());
        assertEquals("succeeded", events.get(2).data().path("status").asText());
        assertEquals("审查通过", events.get(2).data().path("outputs").path("result").asText());
    }

    @Test
    void streamChat_surfacesApiErrorAsException() throws IOException {
        try (MockDifyServer errorServer = new MockDifyServer(req ->
                MockDifyServer.StubResponse.json(400, "{\"code\":\"invalid_param\",\"message\":\"query is required\"}"))) {
            DifyStreamingClient errorClient = new DifyStreamingClient(
                    WebClient.builder().baseUrl(errorServer.baseUrl()).build(),
                    new ObjectMapper());
            assertThrows(com.example.dify.exception.DifyApiException.class, () ->
                    errorClient.streamChat(ChatMessageRequest.builder()
                                    .query("hi")
                                    .user("u-1")
                                    .build())
                            .collectList()
                            .block(Duration.ofSeconds(10)));
        }
    }
}
