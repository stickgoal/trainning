package me.maiz.prepare.agentscopedemo.controller;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.EventType;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.agent.StreamOptions;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.message.Msg;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.common.ReqUtil;
import me.maiz.prepare.agentscopedemo.dto.ChatResponse;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
@Slf4j
public class ChatController {

    private final ReActAgent biddingFinderAgent;

    public ChatController(ReActAgent biddingFinderAgent) {
        this.biddingFinderAgent = biddingFinderAgent;
    }

    @GetMapping("chat")
    public ChatResponse chat(@RequestParam("question") String question,
                             @RequestParam("sessionId") String sessionId) {
        log.info("用户问题：{}", question);
        String finalSessionId = ReqUtil.getSessionId(sessionId);
        RuntimeContext ctx = RuntimeContext.builder()
                .userId(ReqUtil.getUserId())
                .sessionId(finalSessionId)
                .build();
        Msg msg = biddingFinderAgent.call(question, ctx).block();
        if (msg == null) {
            return new ChatResponse("assistant", "", null, finalSessionId, null);
        }
        return ChatResponse.fromMsg(msg, finalSessionId);
    }

    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@RequestParam("question") String question,
                                                    @RequestParam("sessionId") String sessionId) {
        log.info("用户问题：{}", question);
        String finalSessionId = ReqUtil.getSessionId(sessionId);
        RuntimeContext ctx = RuntimeContext.builder()
                .userId(ReqUtil.getUserId())
                .sessionId(finalSessionId)
                .build();
        // 3. 构建 sessionId 通知事件（作为流的第一个元素）
        ServerSentEvent<String> sessionEvent = ServerSentEvent.<String>builder()
                .event("session")          // 自定义事件名，前端据此识别
                .data(finalSessionId)      // 直接把 sessionId 作为 data
                .build();

        Flux<ServerSentEvent<String>> chatEvent = biddingFinderAgent.streamEvents(question, ctx)
                .filter(event -> event.getType() == AgentEventType.TEXT_BLOCK_DELTA)
                .map(event -> ServerSentEvent.<String>builder()
                        .data(((TextBlockDeltaEvent)event).getDelta())
                        .build());
        return Flux.concat(Flux.just(sessionEvent), chatEvent);
    }



}