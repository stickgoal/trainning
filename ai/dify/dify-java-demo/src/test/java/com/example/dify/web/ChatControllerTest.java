package com.example.dify.web;

import com.example.dify.client.DifyChatClient;
import com.example.dify.config.DifyProperties;
import com.example.dify.dto.AppInfo;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.service.ChatService;
import com.example.dify.service.WorkflowService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller 层测试：只验证 HTTP 契约（路径、参数校验、状态码、JSON 结构），
 * Dify 调用已在客户端测试里覆盖。
 */
@WebMvcTest(ChatController.class)
class ChatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChatService chatService;

    @MockitoBean
    private WorkflowService workflowService;

    @MockitoBean
    private DifyChatClient chatClient;

    @MockitoBean
    private DifyProperties props;

    @Test
    void chat_returnsReplyJson() throws Exception {
        when(chatService.chat(eq("u-1"), eq("Java 是什么"), eq(null)))
                .thenReturn(new ChatService.ChatReply("面向对象", "c-1", "m-1", null));

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"u-1\",\"query\":\"Java 是什么\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("面向对象"))
                .andExpect(jsonPath("$.conversationId").value("c-1"))
                .andExpect(jsonPath("$.messageId").value("m-1"));
    }

    @Test
    void chat_rejectsBlankQuery_withProblemDetail() throws Exception {
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"u-1\",\"query\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void chat_fallsBackToDefaultUser_whenUserMissing() throws Exception {
        when(props.getDefaultUser()).thenReturn("demo-user");
        when(chatService.chat(eq("demo-user"), eq("hi"), any()))
                .thenReturn(new ChatService.ChatReply("回答", "c-1", "m-1", null));

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"hi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("回答"));
    }

    @Test
    void stream_returnsEventStreamFrames() throws Exception {
        when(chatService.chatStream(any(), any(), any())).thenReturn(Flux.just(
                new ChatStreamEvent("message", "t", "m", "c-1", "增量回答", 1L, null)));

        MvcResult result = mockMvc.perform(post("/api/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user\":\"u-1\",\"query\":\"hi\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        // 等待 Flux 写完再分发
        result.getAsyncResult(10_000);

        MvcResult dispatched = mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andReturn();

        // SSE 规范规定浏览器一律按 UTF-8 解析；MockMvc 的 getContentAsString 默认按
        // 容器编码（ISO-8859-1）读会乱码，因此这里按字节取、显式 UTF-8 解码。
        byte[] bytes = dispatched.getResponse().getContentAsByteArray();
        String content = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(content.contains("event:message"), "SSE 帧应带 event: 行");
        assertTrue(content.contains("增量回答"), "SSE data 应为 UTF-8 编码的中文");
    }

    @Test
    void resetConversation_returnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/chat/conversation").param("user", "u-1"))
                .andExpect(status().isNoContent());
    }

    @Test
    void difyInfo_proxiesAppInfo() throws Exception {
        when(chatClient.getAppInfo()).thenReturn(new AppInfo("Java 学习导师", "", null, "chat", "Dify Team"));

        mockMvc.perform(get("/api/dify/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Java 学习导师"))
                .andExpect(jsonPath("$.mode").value("chat"));
    }
}
