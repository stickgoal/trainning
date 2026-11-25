package com.example.dify.client;

import com.example.dify.dto.AppInfo;
import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatMessageResponse;
import com.example.dify.dto.ConversationPage;
import com.example.dify.dto.ResponseMode;
import com.example.dify.exception.DifyApiException;
import com.example.dify.support.MockDifyServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DifyChatClient 测试：用 MockDifyServer 模拟 Dify，
 * 验证「请求发对了地方、带对了头、塞对了参数」以及「响应解析正确」。
 */
class DifyChatClientTest {

    private static final String CHAT_RESPONSE = """
            {
              "event": "message",
              "id": "b01a39de-3480-4f3e-9f1e-4841a80f8e5e",
              "message_id": "9da23599-e713-473b-982c-4328d4f5c78a",
              "conversation_id": "45701982-8118-4bc5-8e9b-64562b4555f2",
              "mode": "chat",
              "answer": "Java 是一门面向对象的语言。",
              "created_at": 1705407629,
              "task_id": "c3800678-a077-43df-a102-53f23ed20b88",
              "metadata": {
                "usage": {"prompt_tokens": 1033, "completion_tokens": 128, "total_tokens": 1161, "latency": 0.768},
                "retriever_resources": []
              }
            }
            """;

    private MockDifyServer server;
    private DifyChatClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockDifyServer(request -> {
            if ("POST".equals(request.method()) && request.path().equals("/v1/chat-messages")) {
                return MockDifyServer.StubResponse.json(CHAT_RESPONSE);
            }
            if ("GET".equals(request.method()) && request.path().equals("/v1/info")) {
                return MockDifyServer.StubResponse.json("""
                        {"name":"Java 学习导师","description":"","tags":["assistant"],"mode":"chat","author_name":"Dify Team"}
                        """);
            }
            if ("GET".equals(request.method()) && request.path().equals("/v1/conversations")) {
                return MockDifyServer.StubResponse.json("""
                        {"data":[{"id":"c-1","name":"会话1","inputs":{},"status":"normal"}],"has_more":false,"limit":20}
                        """);
            }
            if ("POST".equals(request.method()) && request.path().equals("/v1/conversations/c-1/name")) {
                return MockDifyServer.StubResponse.json(204, "");
            }
            return MockDifyServer.StubResponse.json(404, "{\"code\":\"not_found\",\"message\":\"Not Found\"}");
        });
        client = new DifyChatClient(RestClient.builder()
                .baseUrl(server.baseUrl())
                .defaultHeader("Authorization", "Bearer test-app-key")
                .build());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void sendMessage_postsCorrectPayload_andParsesResponse() {
        ChatMessageResponse resp = client.sendMessage(ChatMessageRequest.builder()
                .query("Java 是什么？")
                .user("u-1")
                .responseMode(ResponseMode.BLOCKING)
                .build());

        assertEquals("Java 是一门面向对象的语言。", resp.answer());
        assertEquals("45701982-8118-4bc5-8e9b-64562b4555f2", resp.conversationId());
        assertEquals(1161, resp.metadata().usage().totalTokens());
        assertEquals(0.768, resp.metadata().usage().latency());

        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("POST", req.method());
        assertEquals("/v1/chat-messages", req.path());
        assertEquals("Bearer test-app-key", req.authorization());
        assertTrue(req.body().contains("\"query\":\"Java 是什么？\""), "请求体应包含 query");
        assertTrue(req.body().contains("\"user\":\"u-1\""), "请求体应包含 user");
        assertTrue(req.body().contains("\"response_mode\":\"blocking\""), "请求体应包含 response_mode");
        assertTrue(req.body().contains("\"inputs\":{}"), "inputs 即使是空 Map 也要发送");
    }

    @Test
    void getAppInfo_parsesAppMeta() {
        AppInfo info = client.getAppInfo();
        assertEquals("Java 学习导师", info.name());
        assertEquals("chat", info.mode());
        assertEquals("/v1/info", server.firstRequest().path());
    }

    @Test
    void listConversations_passesUserParam() {
        ConversationPage page = client.listConversations("u-1", 10);
        assertEquals(1, page.data().size());
        assertEquals("c-1", page.data().get(0).id());

        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("user=u-1&limit=10", req.query());
    }

    @Test
    void renameConversation_postsName() {
        client.renameConversation("c-1", "新标题", "u-1");
        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("/v1/conversations/c-1/name", req.path());
        assertTrue(req.body().contains("\"name\":\"新标题\""));
    }

    @Test
    void sendMessage_wrapsErrorResponseInDifyApiException() throws IOException {
        try (MockDifyServer errorServer = new MockDifyServer(req ->
                MockDifyServer.StubResponse.json(401, "{\"code\":\"unauthorized\",\"message\":\"Invalid API key\"}"))) {
            DifyChatClient errorClient = new DifyChatClient(RestClient.builder()
                    .baseUrl(errorServer.baseUrl())
                    .build());
            DifyApiException ex = assertThrows(DifyApiException.class, () ->
                    errorClient.sendMessage(ChatMessageRequest.builder()
                            .query("hi")
                            .user("u-1")
                            .build()));
            assertEquals(401, ex.getStatus());
            assertTrue(ex.getBody().contains("unauthorized"), "应保留 Dify 原始错误体");
        }
    }
}
