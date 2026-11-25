package com.example.dify.service;

import com.example.dify.client.DifyChatClient;
import com.example.dify.client.DifyStreamingClient;
import com.example.dify.config.DifyProperties;
import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatMessageResponse;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.dto.ResponseMode;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 聊天业务层：负责「会话记忆」。
 *
 * <p>💡 Java 视角：Dify 的 conversation_id 等价于 HttpSession 的 sessionId——
 * 带上它，模型就能看到同一用户之前的对话。这里用内存 Map 记住
 * 「user → conversationId」；<b>生产环境务必换 Redis</b>（多实例部署时内存 Map 不共享，
 * 且重启即丢）。
 */
@Service
public class ChatService {

    private final DifyChatClient chatClient;
    private final DifyStreamingClient streamingClient;
    private final DifyProperties props;

    /** user -> 当前会话 id */
    private final Map<String, String> conversationMemory = new ConcurrentHashMap<>();

    public ChatService(DifyChatClient chatClient,
                       DifyStreamingClient streamingClient,
                       DifyProperties props) {
        this.chatClient = chatClient;
        this.streamingClient = streamingClient;
        this.props = props;
    }

    /** 阻塞式聊天：返回完整回答 */
    public ChatReply chat(String user, String query, Map<String, Object> inputs) {
        ChatMessageResponse resp = chatClient.sendMessage(
                buildRequest(user, query, inputs, ResponseMode.BLOCKING));
        rememberConversation(user, resp.conversationId());
        return new ChatReply(
                resp.answer(),
                resp.conversationId(),
                resp.messageId(),
                resp.metadata());
    }

    /**
     * 流式聊天：返回增量事件流。
     * 每收到一个事件就顺手记住 conversationId（message 事件里就带）。
     */
    public Flux<ChatStreamEvent> chatStream(String user, String query, Map<String, Object> inputs) {
        ChatMessageRequest request = buildRequest(user, query, inputs, ResponseMode.STREAMING);
        return streamingClient.streamChat(request)
                .doOnNext(event -> rememberConversation(user, event.conversationId()));
    }

    /** 清空某用户的会话记忆，下一句话从新会话开始 */
    public void resetConversation(String user) {
        conversationMemory.remove(user);
    }

    /** 当前记忆的会话 id（没有则返回 null，即下次开新会话） */
    public String currentConversation(String user) {
        return conversationMemory.get(user);
    }

    private ChatMessageRequest buildRequest(String user, String query,
                                            Map<String, Object> inputs, ResponseMode mode) {
        return ChatMessageRequest.builder()
                .inputs(inputs == null ? Map.of() : inputs)
                .query(query)
                .user(user)
                .responseMode(mode)
                .conversationId(conversationMemory.get(user))
                .build();
    }

    private void rememberConversation(String user, String conversationId) {
        if (conversationId != null && !conversationId.isBlank()) {
            conversationMemory.put(user, conversationId);
        }
    }

    /** 聊天结果（本服务对前端的返回结构） */
    public record ChatReply(
            String answer,
            String conversationId,
            String messageId,
            ChatMessageResponse.ChatMetadata metadata) {
    }
}
