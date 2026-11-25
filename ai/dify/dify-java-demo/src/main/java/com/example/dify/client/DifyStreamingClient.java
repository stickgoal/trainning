package com.example.dify.client;

import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatStreamEvent;
import com.example.dify.dto.ResponseMode;
import com.example.dify.dto.WorkflowRunRequest;
import com.example.dify.dto.WorkflowStreamEvent;
import com.example.dify.exception.DifyApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Dify 流式（SSE）客户端：聊天与工作流的 streaming 模式。
 *
 * <p>💡 Java 视角：SSE = 服务端推的 HTTP 长连接，一行一个 {@code data: {...}} 事件。
 * Spring WebFlux 的 {@link ServerSentEvent} 消息转换器负责按 SSE 协议拆帧，
 * 我们只拿到每条事件的 JSON 字符串，再交给 Jackson 解析。
 */
@Service
public class DifyStreamingClient {

    private static final Logger log = LoggerFactory.getLogger(DifyStreamingClient.class);

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    public DifyStreamingClient(@Qualifier("difyWebClient") WebClient webClient, ObjectMapper objectMapper) {
        this.webClient = webClient;
        this.objectMapper = objectMapper;
    }

    /**
     * 流式聊天。
     *
     * @return 事件流：{@code message}=增量回答、{@code message_end}=结束+用量、
     *         {@code error}=出错。心跳 {@code ping} 已过滤。
     */
    public Flux<ChatStreamEvent> streamChat(ChatMessageRequest request) {
        ChatMessageRequest streaming = ChatMessageRequest.builder()
                .inputs(request.inputs())
                .query(request.query())
                .user(request.user())
                .responseMode(ResponseMode.STREAMING)
                .conversationId(request.conversationId())
                .autoGenerateName(request.autoGenerateName())
                .files(request.files())
                .build();

        return webClient.post()
                .uri("/chat-messages")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(streaming)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::handleError)
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
                .mapNotNull(sse -> parse(sse.data(), ChatStreamEvent.class))
                .filter(event -> !"ping".equals(event.event()));
    }

    /**
     * 流式工作流：实时看到每个节点的执行情况。
     *
     * @return 事件流：{@code workflow_started} / {@code node_started} /
     *         {@code node_finished} / {@code workflow_finished} / {@code error}。
     */
    public Flux<WorkflowStreamEvent> streamWorkflow(WorkflowRunRequest request) {
        WorkflowRunRequest streaming = WorkflowRunRequest.builder()
                .inputs(request.inputs())
                .user(request.user())
                .responseMode(ResponseMode.STREAMING)
                .build();

        return webClient.post()
                .uri("/workflows/run")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(streaming)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::handleError)
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
                .mapNotNull(sse -> parse(sse.data(), WorkflowStreamEvent.class))
                .filter(event -> !"ping".equals(event.event()));
    }

    private <T> T parse(String data, Class<T> type) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(data, type);
        } catch (JsonProcessingException e) {
            // 单条事件解析失败不应中断整条流
            log.warn("SSE 事件解析失败，已跳过: {}", data, e);
            return null;
        }
    }

    /** WebClient 的错误处理：把错误响应体读出来包成 DifyApiException */
    private Mono<? extends Throwable> handleError(ClientResponse response) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(body -> {
                    log.warn("Dify 返回错误: status={}, body={}", response.statusCode(), body);
                    return new DifyApiException(response.statusCode().value(), body);
                });
    }
}
