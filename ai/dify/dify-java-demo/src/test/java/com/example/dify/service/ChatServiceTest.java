package com.example.dify.service;

import com.example.dify.client.DifyChatClient;
import com.example.dify.client.DifyStreamingClient;
import com.example.dify.config.DifyProperties;
import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatMessageResponse;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.dto.ResponseMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ChatService 测试：重点是「会话记忆」逻辑——
 * 第一轮不带 conversation_id，之后每轮都带上。
 */
class ChatServiceTest {

    private DifyChatClient chatClient;
    private DifyStreamingClient streamingClient;
    private ChatService service;

    @BeforeEach
    void setUp() {
        chatClient = mock(DifyChatClient.class);
        streamingClient = mock(DifyStreamingClient.class);
        service = new ChatService(chatClient, streamingClient, new DifyProperties());
    }

    @Test
    void chat_firstCallHasNoConversationId_thenReusesIt() {
        // 模拟 Dify：没有 conversation_id 时新建一个，有则原样返回
        when(chatClient.sendMessage(any())).thenAnswer(invocation -> {
            ChatMessageRequest req = invocation.getArgument(0);
            String conv = req.conversationId() == null ? "conv-new-1" : req.conversationId();
            return new ChatMessageResponse("message", "id", "m", conv, "chat", "回答", 1L, "task", null);
        });

        service.chat("u-1", "问题 1", null);
        service.chat("u-1", "问题 2", null);

        ArgumentCaptor<ChatMessageRequest> captor = ArgumentCaptor.forClass(ChatMessageRequest.class);
        verify(chatClient, times(2)).sendMessage(captor.capture());

        List<ChatMessageRequest> sent = captor.getAllValues();
        assertNull(sent.get(0).conversationId(), "首轮不应带会话 id");
        assertEquals("conv-new-1", sent.get(1).conversationId(), "第二轮必须带上轮返回的会话 id");
        assertEquals(ResponseMode.BLOCKING, sent.get(1).responseMode());
    }

    @Test
    void resetConversation_startsNewSession() {
        when(chatClient.sendMessage(any())).thenAnswer(invocation -> {
            ChatMessageRequest req = invocation.getArgument(0);
            String conv = req.conversationId() == null ? "conv-x" : req.conversationId();
            return new ChatMessageResponse("message", "id", "m", conv, "chat", "回答", 1L, "task", null);
        });

        service.chat("u-1", "q1", null);
        assertEquals("conv-x", service.currentConversation("u-1"));

        service.resetConversation("u-1");
        assertNull(service.currentConversation("u-1"), "重置后应忘记会话 id");

        service.chat("u-1", "q2", null);

        ArgumentCaptor<ChatMessageRequest> captor = ArgumentCaptor.forClass(ChatMessageRequest.class);
        verify(chatClient, times(2)).sendMessage(captor.capture());
        assertNull(captor.getAllValues().get(1).conversationId(), "重置后下一轮应开新会话");
    }

    @Test
    void differentUsersHaveIsolatedSessions() {
        when(chatClient.sendMessage(any())).thenAnswer(invocation -> {
            ChatMessageRequest req = invocation.getArgument(0);
            String conv = req.conversationId() == null ? "conv-" + req.user() : req.conversationId();
            return new ChatMessageResponse("message", "id", "m", conv, "chat", "回答", 1L, "task", null);
        });

        service.chat("alice", "q", null);
        service.chat("bob", "q", null);
        service.chat("alice", "q2", null);

        ArgumentCaptor<ChatMessageRequest> captor = ArgumentCaptor.forClass(ChatMessageRequest.class);
        verify(chatClient, times(3)).sendMessage(captor.capture());
        assertEquals("conv-alice", captor.getAllValues().get(2).conversationId(),
                "每个 user 的会话应相互隔离");
    }

    @Test
    void chatStream_remembersConversationFromEvents() {
        when(streamingClient.streamChat(any())).thenReturn(Flux.just(
                new ChatStreamEvent("message", "t", "m", "conv-stream-1", "增量", 1L, null),
                new ChatStreamEvent("message_end", "t", "m", "conv-stream-1", null, 2L, null)));

        List<ChatStreamEvent> events = service.chatStream("u-1", "q", null)
                .collectList()
                .block(Duration.ofSeconds(5));

        assertNotNull(events);
        assertEquals(2, events.size());
        assertEquals("conv-stream-1", service.currentConversation("u-1"),
                "流式响应里也要记住会话 id，下一轮才能续上");
    }
}
