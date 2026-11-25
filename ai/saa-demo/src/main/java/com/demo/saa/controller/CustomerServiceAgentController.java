package com.demo.saa.controller;

import com.demo.saa.agent.CustomerServiceAgent;
import com.demo.saa.dto.ChatRequest;
import com.demo.saa.dto.ChatResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * 真实业务场景：电商智能客服 Agent API。
 *
 * <ul>
 *     <li>POST /api/agent/chat —— 同步对话（完整 ReAct 循环后一次性返回）</li>
 *     <li>POST /api/agent/chat/stream —— 流式对话（SSE，逐段返回）</li>
 *     <li>GET  /api/agent/info —— Agent 能力概览</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/agent")
public class CustomerServiceAgentController {

    private final CustomerServiceAgent agent;

    public CustomerServiceAgentController(CustomerServiceAgent agent) {
        this.agent = agent;
    }

    @PostMapping("/chat")
    public Mono<ChatResponse> chat(@RequestBody @Valid ChatRequest request) {
        String sessionId = resolveSessionId(request.sessionId());
        return Mono.fromSupplier(() -> ChatResponse.of(sessionId, agent.chat(sessionId, request.message())));
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody @Valid ChatRequest request) {
        String sessionId = resolveSessionId(request.sessionId());
        Flux<ServerSentEvent<String>> first = Flux.just(ServerSentEvent.<String>builder()
                .event("session")
                .data(sessionId)
                .build());
        Flux<ServerSentEvent<String>> chunks = agent.stream(sessionId, request.message())
                .map(chunk -> ServerSentEvent.<String>builder()
                        .event("message")
                        .data(chunk)
                        .build());
        Flux<ServerSentEvent<String>> last = Mono.just(ServerSentEvent.<String>builder()
                        .event("done")
                        .data("")
                        .build())
                .flux();
        return first.concatWith(chunks).concatWith(last);
    }

    @GetMapping("/info")
    public Mono<String> info() {
        return Mono.fromSupplier(agent::describe);
    }

    private String resolveSessionId(String sessionId) {
        return (sessionId == null || sessionId.isBlank()) ? UUID.randomUUID().toString() : sessionId;
    }
}
