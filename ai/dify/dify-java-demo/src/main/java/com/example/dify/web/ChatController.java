package com.example.dify.web;

import com.example.dify.service.ChatService;
import com.example.dify.service.WorkflowService;
import com.example.dify.client.DifyChatClient;
import com.example.dify.config.DifyProperties;
import com.example.dify.dto.AppInfo;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.dto.WorkflowRunResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import jakarta.validation.Valid;

/**
 * 聊天接口（本示例服务对外暴露的 API）。
 *
 * <ul>
 *   <li>POST /api/chat —— 阻塞式，一次拿完整回答</li>
 *   <li>POST /api/chat/stream —— SSE 流式，前端打字机效果</li>
 *   <li>DELETE /api/chat/conversation?user=xxx —— 重置会话</li>
 *   <li>GET /api/dify/info —— 探测 Dify 连通性</li>
 * </ul>
 */
@RestController
@RequestMapping("/api")
public class ChatController {

    private final ChatService chatService;
    private final WorkflowService workflowService;
    private final DifyChatClient chatClient;
    private final DifyProperties props;
    private final ObjectMapper objectMapper;

    public ChatController(ChatService chatService,
                          WorkflowService workflowService,
                          DifyChatClient chatClient,
                          DifyProperties props,
                          ObjectMapper objectMapper) {
        this.chatService = chatService;
        this.workflowService = workflowService;
        this.chatClient = chatClient;
        this.props = props;
        this.objectMapper = objectMapper;
    }

    /** 阻塞式聊天 */
    @PostMapping("/chat")
    public ChatService.ChatReply chat(@Valid @RequestBody ChatRequest req) {
        return chatService.chat(defaultUser(req.user()), req.query(), req.inputs());
    }

    /**
     * 流式聊天（SSE）。
     *
     * <p>💡 MVC 方法直接返回 Flux 即可被写成 SSE 流——
     * 类路径里有 spring-webflux 时，Spring MVC 用 ReactiveTypeHandler 处理。
     * 浏览器端用 fetch + ReadableStream 手动解析（见 static/index.html），
     * 因为 EventSource 只支持 GET。
     *
     * <p>produces 显式带 charset=UTF-8：SSE 帧里有中文，不声明字符集时
     * 部分容器会按 ISO-8859-1 写出，中文变问号。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8")
    public Flux<ServerSentEvent<String>> stream(@Valid @RequestBody ChatRequest req) {
        return chatService.chatStream(defaultUser(req.user()), req.query(), req.inputs())
                .map(this::toSse);
    }

    /** 重置会话：清空该用户的 conversation_id 记忆 */
    @DeleteMapping("/chat/conversation")
    public ResponseEntity<Void> resetConversation(@RequestParam String user) {
        chatService.resetConversation(user);
        return ResponseEntity.noContent().build();
    }

    /** 运行工作流（阻塞） */
    @PostMapping("/workflow/run")
    public WorkflowRunResponse runWorkflow(@Valid @RequestBody WorkflowRequest req) {
        return workflowService.run(req.inputs(), defaultUser(req.user()));
    }

    /** 探测 Dify 连通性：返回 Dify 侧的应用信息 */
    @GetMapping("/dify/info")
    public AppInfo difyInfo() {
        return chatClient.getAppInfo();
    }

    private String defaultUser(String user) {
        return (user == null || user.isBlank()) ? props.getDefaultUser() : user;
    }

    private ServerSentEvent<String> toSse(ChatStreamEvent event) {
        try {
            return ServerSentEvent.<String>builder()
                    .event(event.event())
                    .data(objectMapper.writeValueAsString(event))
                    .build();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("SSE 事件序列化失败", e);
        }
    }
}
