package me.maiz.prepare.agentscopeflow.controller;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.AgentEventType;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.message.Msg;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopeflow.agent.EvaluatorSubAgent;
import me.maiz.prepare.agentscopeflow.agent.SearchSubAgent;
import me.maiz.prepare.agentscopeflow.common.ReqUtil;
import me.maiz.prepare.agentscopeflow.dto.ChatResponse;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 对外入口：一个同步接口 + 一个流式接口。
 *
 * <p>流式接口除了正文增量（默认事件），还会推送 {@code step} 事件，
 * 告诉前端"现在轮到哪个子代理干活了"——多代理流程如果只吐最终答案，
 * 用户会觉得卡住不动。
 */
@RestController
@Slf4j
public class ChatController {

    /** 子代理工具名 → 前端展示的阶段提示。 */
    private static final Map<String, Stage> STAGES = Map.of(
            SearchSubAgent.TOOL_NAME, new Stage("search", "① 检索子代理：正在检索并抓取公告原文"),
            EvaluatorSubAgent.TOOL_NAME, new Stage("evaluate", "② 评估子代理：正在评估公告是否符合资质"));

    private final ReActAgent biddingFlowAgent;

    public ChatController(ReActAgent biddingFlowAgent) {
        this.biddingFlowAgent = biddingFlowAgent;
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
        Msg msg = biddingFlowAgent.call(question, ctx).block();
        if (msg == null) {
            return new ChatResponse("", null, finalSessionId, null);
        }
        return new ChatResponse(msg.getTextContent(), msg.getId(), finalSessionId, msg.getTimestamp());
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

        ServerSentEvent<String> sessionEvent = ServerSentEvent.<String>builder()
                .event("session")
                .data(finalSessionId)
                .build();

        // 同一条事件流里分流：正文增量照常推，子代理调用开始时额外推一条 step
        Flux<ServerSentEvent<String>> chatEvent = biddingFlowAgent.streamEvents(question, ctx)
                .flatMap(this::toSse);

        return Flux.concat(Flux.just(sessionEvent), chatEvent);
    }

    private Flux<ServerSentEvent<String>> toSse(AgentEvent event) {
        if (event.getType() == AgentEventType.TEXT_BLOCK_DELTA
                && event instanceof TextBlockDeltaEvent delta) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .data(delta.getDelta())
                    .build());
        }
        if (event.getType() == AgentEventType.TOOL_CALL_START
                && event instanceof ToolCallStartEvent start) {
            Stage stage = STAGES.get(start.getToolCallName());
            if (stage != null) {
                log.info("子代理启动：{}", stage.text());
                return Flux.just(ServerSentEvent.<String>builder()
                        .event("step")
                        .data("{\"stage\":\"" + stage.stage() + "\",\"text\":\"" + stage.text() + "\"}")
                        .build());
            }
        }
        return Flux.empty();
    }

    private record Stage(String stage, String text) {
    }
}
