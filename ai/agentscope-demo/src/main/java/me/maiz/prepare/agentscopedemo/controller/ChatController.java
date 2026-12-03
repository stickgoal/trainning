package me.maiz.prepare.agentscopedemo.controller;

import cn.hutool.core.util.IdUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.*;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.ToolCallState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.state.AgentState;
import io.agentscope.harness.agent.HarnessAgent;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.common.ReqUtil;
import me.maiz.prepare.agentscopedemo.dto.ChatResponse;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * <p>聊天服务控制器，对接 AgentScope 的 ReActAgent。</p>
 *
 * <h3>三种调用模式</h3>
 * <ol>
 *   <li><b>同步单次</b> — {@link #chat(String, String)}：一次性返回完整回复，阻塞等待 agent 执行完毕。</li>
 *   <li><b>流式 SSE</b> — {@link #chatStream(String, String)}：返回 Flux SSE，前端通过 text_block_delta 做逐字打字机效果。</li>
 *   <li><b>用户确认恢复</b> — {@link #chatConfirm(ConfirmRequest)}：当 agent 遇到 ASK 级别的工具调用权限规则时，AgentScope 内部会抛出 PermissionGate。
 *       本端点接收前端的确认/拒绝决策，把 ConfirmResult 塞回 Msg metadata，让 agent 从 ASKING 状态继续或放弃。</li>
 * </ol>
 *
 * <h3>事件到前端的契约</h3>
 * <p>AgentScope 内部事件类型全是大写枚举（如 TEXT_BLOCK_DELTA），{@link #toSseEvent} 会把它们统一转成小写下划线，
 * 前端 switch-case 直接匹配即可。payload 字段名由 {@link #extractPayload} 定义。</p>
 */
@RestController
@Slf4j
public class ChatController {

    /**
     * 主对话 Agent，负责招投标场景的规划和工具调用编排
     */
    @Autowired
    private  ReActAgent biddingFinderAgent;

    /**
     * AgentEvent → JSON 序列化工具
     */
    @Autowired
    private  ObjectMapper objectMapper;

    @Autowired
    private HarnessAgent harnessAgent;

    /**
     * 待用户确认的工具调用缓存，key 为 replyId。仅在当前 JVM 存活期间有效
     */
    private final Map<String, List<ToolUseBlock>> pendingConfirms = new ConcurrentHashMap<>();



    /**
     * 同步聊天接口：阻塞等待 agent 执行完毕后一次性返回完整回复。
     * 适合简单问答或不需要流式体验的场景。
     */
    @GetMapping("chat")
    public ChatResponse chat(@RequestParam("question") String question,
                             @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("用户问题：{}", question);

        // call() 返回 Mono<Msg>，block() 同步等待最终结果
        Msg msg = biddingFinderAgent.call(question, ReqUtil.getRuntimeCxt(sessionId)).block();
        if (msg == null) {
            return new ChatResponse("assistant", "", List.<ContentBlock>of(), null, sessionId, null, Map.of());
        }
        return ChatResponse.fromMsg(msg, sessionId);
    }

    /**
     * 生成一个新的会话 ID。前端新建会话时先调此接口拿到 sessionId，
     * 再用它发起 chat/stream 请求。
     */
    @GetMapping("/session/new")
    public String newSession() {
        log.info("创建 session，新建 sessionId");
        return IdUtil.nanoId();
    }

    /**
     * <p>流式聊天接口，返回 Server-Sent Events。</p>
     *
     * <h3>SSE 事件格式</h3>
     * <pre>
     * event: event-type              // 小写下划线，如 text_block_delta
     * data: {"type":"...", "payload":{...}, "eventId":"...", "createdAt":"..."}
     * </pre>
     *
     * <h3>典型事件序列</h3>
     * <pre>
     * agent_start → model_call_start → thinking_block_start
     * → thinking_block_delta ×N       → thinking_block_end
     * → model_call_end → text_block_start
     * → text_block_delta ×N           → text_block_end        ← 前端用它做打字机
     * → agent_result (带完整 content) → agent_end
     * </pre>
     *
     * <p>如果 agent 触发了 ASKING 级别的权限规则，中间会插入 require_user_confirm，此时 SSE 流结束，
     * 前端需要调 {@link #chatConfirm(ConfirmRequest)} 恢复执行。</p>
     */
    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@RequestParam("question") String question,
                                                    @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("用户问题：{}，sessionId：{}", question, sessionId);

        return biddingFinderAgent.streamEvents(question, ReqUtil.getRuntimeCxt(sessionId))
                .map(this::toSseEvent)
                // 任何异常（网络、模型、agent 内部错误）都转成 error 事件推给前端，不让流直接断开
                .onErrorResume(handleError("stream error"));
    }

    @GetMapping(value = "/chat/stream/harness", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStreamHarness(@RequestParam("question") String question,
                                                        @RequestParam(value = "sessionId", required = true) String sessionId) {
        log.info("harness,用户问题：{}，sessionId：{}", question, sessionId);

        return harnessAgent.streamEvents(question, ReqUtil.getRuntimeCxt(sessionId))
                .map(this::toSseEvent)
                .onErrorResume(handleError("harness stream error"))
                ;
    }



    @NotNull
    private Function<Throwable, Publisher<? extends ServerSentEvent<String>>> handleError(String errorMessage) {
        return err -> {
            log.error(errorMessage, err);
            Map<String, Object> errMap = new LinkedHashMap<>();
            errMap.put("type", "error");
            errMap.put("payload", Map.of("message", err.getMessage()));
            try {
                String json = objectMapper.writeValueAsString(errMap);
                return Flux.just(ServerSentEvent.<String>builder().event("error").data(json).build());
            } catch (Exception ex) {
                return Flux.just(ServerSentEvent.<String>builder().event("error").data(err.getMessage()).build());
            }
        };
    }

    /**
     * <p>用户确认/拒绝工具调用，恢复 agent 执行。</p>
     *
     * <p>通过 {@code agentType=harness} 可以让 Harness 任务页的确认恢复 HarnessAgent；
     * 不传时仍恢复原来的 ReActAgent，现有流式聊天行为不变。</p>
     *
     * <h3>两种恢复路径</h3>
     * <ol>
     *   <li><b>内存缓存</b>：优先从 {@link #pendingConfirms} 取 RequireUserConfirmEvent 推过来时存的 ToolUseBlock 列表。
     *       正常 SSE 流没断的话走这条路，最快。</li>
     *   <li><b>持久化状态</b>：如果 pendingConfirms 里没数据（比如 JVM 重启、前端刷新页面、SSE 已断开很久），
     *       就从 AgentScope 的 AgentState 里扫描最后一条 ASKING 状态的 ToolUseBlock 恢复。</li>
     * </ol>
     *
     * <h3>恢复原理</h3>
     * AgentScope 的 ReActAgent 内部在遇到 ASK 规则时会暂停（Flux 结束），并把 pending 的 ToolUseBlock 状态存进 AgentState。
     * 要让它继续，必须构造一个带 {@link Msg#METADATA_CONFIRM_RESULTS} metadata 的 Msg 作为"用户输入"，
     * 里面放每个 ToolUseBlock 对应的 ConfirmResult（confirmed=true/false + 拒绝原因）。
     */
    @PostMapping(value = "/chat/confirm", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatConfirm(@RequestBody ConfirmRequest req) {
        String sessionId = req.sessionId;
        log.info("用户确认 session={}, replyId={}, decisions={}", sessionId, req.replyId, req.decisions);

        String userId = ReqUtil.getUserId();

        //获取到待确认数据
        List<ToolUseBlock> pending = getPending(req, userId, sessionId);
        //根据前端返回， 构建 ConfirmResult 列表
        List<ConfirmResult> confirmResults = constructConfirmResults(req, pending);

        //准备AgentScope需要的确认消息
        Msg confirmMsg = Msg.builderForRole(MsgRole.USER)
                .textContent("confirm")
                .metadata(Map.of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))
                .build();

        // 发送确认消息给 AgentScope：Harness 任务和普通聊天走各自的 Agent，避免恢复错上下文
        Flux<AgentEvent> eventFlux;
        if ("harness".equalsIgnoreCase(req.agentType)) {
            eventFlux = harnessAgent.streamEvents(confirmMsg, ReqUtil.getRuntimeCxt(sessionId));
        } else {
            eventFlux = biddingFinderAgent.streamEvents(confirmMsg, ReqUtil.getRuntimeCxt(sessionId));
        }
        return eventFlux
                .map(this::toSseEvent)
                .onErrorResume(handleError("confirm stream error"));
    }

    @NotNull
    private static List<ConfirmResult> constructConfirmResults(ConfirmRequest req, List<ToolUseBlock> pending) {
        // 把前端的 decisions（toolCallId → confirmed 布尔）映射成 AgentScope 要的 ConfirmResult 列表
        List<ConfirmResult> confirmResults = new ArrayList<>();
        if (pending != null) {
            Map<String, Boolean> decisionMap = new HashMap<>();
            if (req.decisions != null) {
                for (ConfirmDecision d : req.decisions) {
                    if (d != null && d.toolCallId != null) {
                        decisionMap.put(d.toolCallId, d.confirmed);
                    }
                }
            }
            // 以后端缓存的 pending 列表为准（顺序、完整性由后端保证），用 decisionMap 查表填充决策
            for (ToolUseBlock tb : pending) {
                Boolean confirmed = decisionMap.get(tb.getId());
                boolean decision = confirmed != null && confirmed;
                String reason = decision ? null : "Permission denied by user";
                confirmResults.add(new ConfirmResult(decision, tb, null, reason));
            }
        }
        return confirmResults;
    }

    @Nullable
    private List<ToolUseBlock> getPending(ConfirmRequest req, String userId, String sessionId) {
        List<ToolUseBlock> pending = null;
        // 路径 1：从内存缓存取toolCalls（SSE 正常连接时这条最快）
        if (req.replyId != null) {
            pending = pendingConfirms.remove(req.replyId);
        }

        // 路径 2：从持久化 AgentState 恢复（刷新页面 / 重启 JVM 后兜底）
        if (pending == null || pending.isEmpty()) {
            AgentState state = biddingFinderAgent.getAgentState(userId, sessionId);
            PendingConfirm restored = state == null ? null : findPendingConfirm(state);
            if (restored != null) {
                log.info("从持久化状态恢复待确认工具调用 replyId={}, tools={}",
                        restored.replyId(), restored.toolCalls().size());
                pending = restored.toolCalls();
            }
        }
        return pending;
    }

    /**
     * POST /chat/confirm 的请求体结构
     */
    public static class ConfirmRequest {
        /**
         * 会话 ID
         */
        public String sessionId;
        /**
         * 触发待确认的那一轮 agent 回复 ID，用于从 pendingConfirms 缓存查找
         */
        public String replyId;
        /**
         * 每个工具调用的决策列表
         */
        public List<ConfirmDecision> decisions;
        /**
         * 恢复哪个 Agent：harness = HarnessAgent；留空或其他值 = 原 ReActAgent（默认，兼容旧前端）
         */
        public String agentType;
    }

    /**
     * 单个工具调用的确认决策
     */
    public static class ConfirmDecision {
        /**
         * 对应 ToolUseBlock.getId()
         */
        public String toolCallId;
        /**
         * true = 允许执行，false = 拒绝
         */
        public boolean confirmed;
    }

    /**
     * 从 AgentScope 持久化的 AgentState 中找回最后一条仍处于 ASKING 状态的助手消息。
     *
     * <p>AgentScope 在触发 RequireUserConfirm 时，会把一个 replyId 写进助手消息的 metadata 的
     * {@link Msg#METADATA_CONFIRM_REQUEST_REPLY_ID} 键里。同时，该消息的 content 里会包含
     * ToolCallState.ASKING 的 ToolUseBlock。遍历对话上下文，找最近一条同时满足这两个条件的消息即可。</p>
     *
     * <h3>为什么要倒序遍历？</h3>
     * 对话上下文是按时间升序存的，最新一轮的 ASKING 消息一定在列表末尾，倒序扫第一命中就是目标。
     */
    private PendingConfirm findPendingConfirm(AgentState state) {
        List<Msg> context = state.getContext();
        if (context == null) {
            return null;
        }
        for (int i = context.size() - 1; i >= 0; i--) {
            Msg msg = context.get(i);
            if (msg == null || msg.getRole() != MsgRole.ASSISTANT || msg.getMetadata() == null) {
                continue;
            }
            // 助手消息的 metadata 里有 replyId，是 AgentScope 在触发确认时写进去的
            Object rawReplyId = msg.getMetadata().get(Msg.METADATA_CONFIRM_REQUEST_REPLY_ID);
            if (!(rawReplyId instanceof String replyId) || replyId.isBlank()) {
                continue;
            }
            // 从 content blocks 中筛选出 ASKING 状态的 ToolUseBlock
            List<ToolUseBlock> asking = new ArrayList<>();
            if (msg.getContent() != null) {
                for (ContentBlock block : msg.getContent()) {
                    if (block instanceof ToolUseBlock tb && tb.getState() == ToolCallState.ASKING) {
                        asking.add(tb);
                    }
                }
            }
            if (!asking.isEmpty()) {
                return new PendingConfirm(replyId, asking);
            }
        }
        return null;
    }

    /**
     * 从 AgentState 恢复出的待确认信息
     */
    private record PendingConfirm(String replyId, List<ToolUseBlock> toolCalls) {
    }

    /**
     * 把 AgentScope 内部事件序列化成 SSE 事件。
     *
     * <h3>类型规范</h3>
     * AgentScope 的 {@link AgentEventType#getValue()} 返回的是全大写（如 {@code TEXT_BLOCK_DELTA}），
     * 这里统一 toLowerCase 成小写下划线（如 {@code text_block_delta}），前端直接按这个值做 switch-case。
     *
     * <h3>SSE envelope 结构</h3>
     * <pre>{
     *   "type":       "text_block_delta",   // 小写下划线
     *   "payload":    { ... },              // 由 extractPayload 填充
     *   "eventId":    "uuid-xxx",
     *   "createdAt":  "2025-01-01T00:00:00Z"
     * }</pre>
     */
    private ServerSentEvent<String> toSseEvent(AgentEvent event) {
        String type = event.getType().getValue().toLowerCase();
        Map<String, Object> payload = extractPayload(event);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("type", type);
        envelope.put("payload", payload);
        envelope.put("eventId", event.getId());
        envelope.put("createdAt", event.getCreatedAt());
        try {
            String json = objectMapper.writeValueAsString(envelope);
            return ServerSentEvent.<String>builder().event(type).data(json).build();
        } catch (Exception e) {
            log.error("serialize event error", e);
            // 序列化失败时的兜底：只保留 type，不返回 null 避免 Flux 中断
            return ServerSentEvent.<String>builder().event(type).data("{\"type\":\"" + type + "\"}").build();
        }
    }

    /**
     * <p>按事件类型提取关键字段，作为 SSE envelope 的 payload。</p>
     *
     * <h3>为什么返回 LinkedHashMap？</h3>
     * 保证字段在 JSON 里按插入顺序输出，前端调试面板显示时更直观。
     *
     * <h3>特殊处理</h3>
     * <ul>
     *   <li>{@link RequireUserConfirmEvent} — 除了填充 payload，还会把 ToolUseBlock 列表存进
     *       {@link #pendingConfirms}，给 chatConfirm 接口直接用，避免每次都扫 AgentState。</li>
     *   <li>{@link AgentResultEvent} — 用 {@link Msg#getTextContent()} 而非 {@code getContent()}，
     *       后者返回的是 ContentBlock 列表，直接序列化会变成数组。</li>
     *   <li>{@link ToolCallState} — 是枚举，序列化成 {@code .name()} 字符串。</li>
     * </ul>
     *
     * @param event AgentScope 内部事件
     * @return 可直接 JSON 序列化的 payload 映射
     */
    private Map<String, Object> extractPayload(AgentEvent event) {
        Map<String, Object> p = new LinkedHashMap<>();

        // —— Agent 生命周期 —— //
        // AgentScope 开始执行，前端可用于显示"Agent 启动"卡片、初始化回复气泡
        if (event instanceof AgentStartEvent e) {
            p.put("name", e.getName());
            p.put("sessionId", e.getSessionId());
            p.put("replyId", e.getReplyId());

            // AgentScope 执行完毕（正常结束），SSE 流即将关闭
        } else if (event instanceof AgentEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 模型调用周期 —— //
            // AgentScope 内部向 LLM 发起一次请求，前端通常渲染为"📡 调用模型中..."卡片
        } else if (event instanceof ModelCallStartEvent e) {
            p.put("replyId", e.getReplyId());

            // LLM 请求返回，可能紧接着是 thinking_block 或 text_block 事件
        } else if (event instanceof ModelCallEndEvent e) {
            p.put("replyId", e.getReplyId());

            // —— 文本输出周期 —— //
            // LLM 开始输出最终回答文本。text_block_start → text_block_delta ×N → text_block_end
            // blockId 用于前端在多 block 场景下识别同一段文本（大部分对话场景只有一个 block）
        } else if (event instanceof TextBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // 前端打字机效果的核心：每次携带一小段增量文本追加到气泡末尾
        } else if (event instanceof TextBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

            // 最后一段文本输出完毕，前端可以结束打字机动画
        } else if (event instanceof TextBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 思考过程（reasoning） —— //
            // 开启了 thinking 能力的模型（如 deepseek-r1、o1）会输出思考过程
            // 思考过程与正式回答是独立的两个 block，前端渲染为可折叠的"💭 思考中"卡片
        } else if (event instanceof ThinkingBlockStartEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // 思考过程的增量文本，前端实时追加到折叠区域内
        } else if (event instanceof ThinkingBlockDeltaEvent e) {
            p.put("delta", e.getDelta());

            // 思考结束，正式回答（text_block）事件即将开始
        } else if (event instanceof ThinkingBlockEndEvent e) {
            p.put("replyId", e.getReplyId());
            p.put("blockId", e.getBlockId());

            // —— 工具调用周期 —— //
            // AgentScope 内部决定调用某个工具（tool），前端渲染为"🔧 准备调用 xxx"卡片
            // 此时工具还没真正执行，只是规划好了
        } else if (event instanceof ToolCallStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // 工具调用结束（可能是正常执行完毕，也可能是被用户拒绝执行）
        } else if (event instanceof ToolCallEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // —— 工具结果输出 —— //
            // 工具返回结果，如果结果很长会走 ToolResultTextDeltaEvent 增量推送
        } else if (event instanceof ToolResultStartEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());

            // 工具结果的文本增量。AgentScope 会把工具返回的长文本切片推送，
            // 前端可以边收边渲染，避免等到完整结果返回才显示
        } else if (event instanceof ToolResultTextDeltaEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("delta", e.getDelta());

            // 工具结果输出完毕。state 表示工具调用的最终状态：
            // SUCCESS — 正常执行；ASKING — 等待用户确认（中间态，随后会触发 RequireUserConfirmEvent）；DENIED — 被用户拒绝
        } else if (event instanceof ToolResultEndEvent e) {
            p.put("toolCallId", e.getToolCallId());
            p.put("toolCallName", e.getToolCallName());
            p.put("state", e.getState() != null ? e.getState().name() : null);

            // —— 用户确认 —— //
            // AgentScope 触发了 ASK 级别的权限规则，暂停执行等待前端返回确认决策。
            // SSE 流到这里会结束，前端需要渲染确认卡片（列出每个工具的名称和入参），
            // 用户点击"允许"或"拒绝"后，前端调 POST /chat/confirm 恢复 agent 执行。
            //
            // 这里除了填充 payload 给前端展示，还把完整 ToolUseBlock 列表存进 pendingConfirms，
            // chatConfirm 接口会优先从内存取；JVM 重启/刷新页面时走 findPendingConfirm 的 AgentState 扫描兜底。
        } else if (event instanceof RequireUserConfirmEvent e) {
            p.put("replyId", e.getReplyId());
            // 把 ToolUseBlock 展开成扁平的 id / name / input，前端直接渲染
            List<Map<String, Object>> calls = new ArrayList<>();
            if (e.getToolCalls() != null) {
                for (ToolUseBlock tb : e.getToolCalls()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", tb.getId());
                    m.put("name", tb.getName());
                    m.put("input", tb.getInput());
                    calls.add(m);
                }
            }
            p.put("toolCalls", calls);
            if (e.getReplyId() != null && e.getToolCalls() != null) {
                pendingConfirms.put(e.getReplyId(), new ArrayList<>(e.getToolCalls()));
            }

            // AgentScope 处理完用户的确认决策后发出此事件，前端可用于更新卡片状态：
            // 标记哪些工具被允许、哪些被拒绝、拒绝原因是什么
        } else if (event instanceof UserConfirmResultEvent e) {
            p.put("replyId", e.getReplyId());
            List<Map<String, Object>> results = new ArrayList<>();
            if (e.getConfirmResults() != null) {
                for (ConfirmResult cr : e.getConfirmResults()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("confirmed", cr.isConfirmed());
                    if (cr.getToolCall() != null) {
                        m.put("toolCallId", cr.getToolCall().getId());
                        m.put("toolCallName", cr.getToolCall().getName());
                    }
                    m.put("reason", cr.getReason());
                    results.add(m);
                }
            }
            p.put("confirmResults", results);

            // —— 其他辅助事件 —— //
            // HintBlock：AgentScope 内部发出的提示消息，比如"正在规划步骤..."、"已检索到 N 条结果..."
            // hintSource 标记是谁发出的提示（AgentScope 内部模块或自定义扩展）
        } else if (event instanceof HintBlockEvent e) {
            p.put("hint", e.getHint());
            p.put("hintSource", e.getHintSource());

            // Agent 执行完毕，携带最终完整的助手回复 Msg。
            // 注意 getTextContent() 返回拼接后的纯文本，getContent() 返回 ContentBlock 列表不能直接给前端。
            // 前端如果流式 delta 丢了，可通过此事件兜底写入消息气泡。
        } else if (event instanceof AgentResultEvent e) {
            Msg result = e.getResult();
            if (result != null) {
                p.put("role", result.getRole());
                p.put("content", result.getTextContent());
            }

            // ReActAgent 超过最大迭代次数限制（默认 10 轮），
            // 通常意味着 agent 陷入了循环或工具调用没有进展
        } else if (event instanceof ExceedMaxItersEvent e) {
            p.put("replyId", e.getReplyId());
        }
        return p;
    }
}