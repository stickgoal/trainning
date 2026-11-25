package com.demo.saa.workflow.hitl;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.hip.HumanInTheLoopHook;
import com.alibaba.cloud.ai.graph.agent.hook.hip.HumanInteractionHandler;
import com.alibaba.cloud.ai.graph.agent.hook.hip.ToolConfig;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.demo.saa.workflow.WorkflowDemo;
import com.demo.saa.workflow.WorkflowSupport;
import org.springframework.ai.chat.model.ChatModel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 工作流七：Human-in-the-Loop（ReactAgent + HumanInTheLoopHook）。
 *
 * <p>场景：大额退款审批。Agent 受理退款请求，在真正执行「提交退款」工具前，
 * 由 {@link HumanInTheLoopHook} 拦截并请求人工审批（approve / edit / reject），
 * 人工提交决策后流程才继续——把「不可逆动作」的最终决定权留给人。
 *
 * <p>REST 化交互模型（异步 HITL，避免 HTTP 请求挂起）：
 * <pre>
 * POST /hitl/start   → 后台线程执行 Agent；命中审批点时把待审批信息登记，立即返回 pending
 * POST /hitl/resume  → 提交 approved/comment，唤醒阻塞的人工交互处理器
 * GET  /hitl/{id}    → 查询当前快照（pending / completed）
 * </pre>
 *
 * <p><b>编译校准提示</b>：{@code HumanInTheLoopHook} / {@code HumanInteractionHandler} /
 * {@code ToolConfig} 的 builder 方法名以 1.1.2.3 jar 实际签名为准
 * （jar 中类路径为 {@code com.alibaba.cloud.ai.graph.agent.hook.hip.*}），
 * 若编译报错按 IDE 提示微调本文件即可，交互模型不变。
 */
public class HumanInTheLoopRefundAgent implements WorkflowDemo {

    public static final String NAME = "human-in-the-loop-refund";
    public static final String DESCRIPTION = "Human-in-the-Loop：大额退款执行前人工审批（ReactAgent + HumanInTheLoopHook）";

    private static final String SYSTEM_PROMPT = """
            你是电商退款客服。用户输入 JSON：{"orderId": "...", "amount": 数字, "reason": "..."}
            规则：
            1. 先用 submit_refund 工具提交退款申请；工具内部会转人工审批，审批通过才会真正执行。
            2. 审批被拒绝时，把拒绝原因如实告知用户，并说明替代方案（如联系人工客服）。
            3. 不要编造审批结果，严格依据工具返回组织回答。""";

    /** 人工交互处理器：REST 场景下「登记 pending + 阻塞等待 + 决策唤醒」。 */
    static class RestHumanInteractionHandler implements HumanInteractionHandler {

        /** 待审批快照。 */
        record Pending(String toolName, Map<String, Object> args, CompletableFuture<Boolean> decision) {
        }

        private final Map<String, Pending> pendingMap = new ConcurrentHashMap<>();

        Pending pending(String threadId) {
            return pendingMap.get(threadId);
        }

        void submit(String threadId, boolean approved) {
            Pending p = pendingMap.get(threadId);
            if (p != null) {
                p.decision().complete(approved);
            }
        }

        void finish(String threadId) {
            pendingMap.remove(threadId);
        }

        /**
         * 工具执行前请求人工审批：登记 pending 并阻塞，直到 resume 提交决策。
         * （HumanInteractionHandler 的方法名/返回类型以实际 jar 为准。）
         */
        @Override
        public Boolean onHumanInteraction(String toolName, Map<String, Object> args) {
            String threadId = String.valueOf(args.getOrDefault("threadId", "default"));
            CompletableFuture<Boolean> future = new CompletableFuture<>();
            pendingMap.put(threadId, new Pending(toolName, Map.copyOf(args), future));
            try {
                return future.get(10, TimeUnit.MINUTES);
            } catch (Exception e) {
                pendingMap.remove(threadId);
                return false;
            }
        }
    }

    /** 退款工具：被 HumanInTheLoopHook 拦截审批的对象（@Tool + methodTools 模式，与业务工具一致）。 */
    public static class RefundTool {

        @org.springframework.ai.tool.annotation.Tool(
                name = "submit_refund",
                description = "提交退款申请（大额退款需人工审批后才会执行）")
        public String submitRefund(
                @org.springframework.ai.tool.annotation.ToolParam(description = "订单号") String orderId,
                @org.springframework.ai.tool.annotation.ToolParam(description = "退款金额（元）") double amount,
                @org.springframework.ai.tool.annotation.ToolParam(description = "退款原因") String reason) {
            return "退款已执行：订单 " + orderId + "，金额 " + amount + " 元，原因 " + reason;
        }
    }

    private final ReactAgent agent;
    private final RestHumanInteractionHandler interactionHandler;
    private final Map<String, Object> results = new ConcurrentHashMap<>();

    public HumanInTheLoopRefundAgent(ChatModel chatModel) throws Exception {
        this.interactionHandler = new RestHumanInteractionHandler();

        HumanInTheLoopHook hitlHook = HumanInTheLoopHook.builder()
                .interactionHandler(interactionHandler)
                .toolConfigs(List.of(ToolConfig.builder()
                        .toolName("submit_refund")
                        .build()))
                .build();

        this.agent = ReactAgent.builder()
                .name(NAME)
                .description(DESCRIPTION)
                .model(chatModel)
                .systemPrompt(SYSTEM_PROMPT)
                .methodTools(new RefundTool())   // 扫描 @Tool 注解注册工具（与业务工具同一模式）
                .hooks(List.of(hitlHook))
                .saver(new MemorySaver())
                .build();
    }

    // ---------------------------------------------------------------- 三段式 API

    /** 启动：后台执行 Agent，命中审批点立即返回 pending。 */
    public Map<String, Object> start(Map<String, Object> input) {
        String threadId = UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> payload = new LinkedHashMap<>(input);
        payload.put("threadId", threadId);
        CompletableFuture.runAsync(() -> {
            try {
                Optional<OverAllState> result = agent.invoke(WorkflowSupport.toJsonInput(payload));
                Map<String, Object> out = new LinkedHashMap<>();
                result.ifPresent(s -> out.putAll(WorkflowSupport.present(s)));
                out.put("workflowStatus", "completed");
                results.put(threadId, out);
            } catch (Exception e) {
                results.put(threadId, Map.of(
                        "workflowStatus", "failed",
                        "message", e.getClass().getSimpleName() + ": " + e.getMessage()));
            } finally {
                interactionHandler.finish(threadId);
            }
        });
        // 等待 pending 登记（最多 3 秒），随后返回快照
        for (int i = 0; i < 30; i++) {
            var pending = interactionHandler.pending(threadId);
            if (pending != null) {
                return Map.of(
                        "workflowStatus", "waiting_human",
                        "threadId", threadId,
                        "toolName", pending.toolName(),
                        "args", pending.args());
            }
            if (results.containsKey(threadId)) {
                break;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(100);
            } catch (InterruptedException ignore) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        Object done = results.get(threadId);
        if (done instanceof Map<?, ?> m) {
            out.putAll(castMap(m));
        }
        out.put("workflowStatus", out.getOrDefault("workflowStatus", "unknown"));
        out.put("threadId", threadId);
        return out;
    }

    /** 提交人工决策，唤醒阻塞的执行线程。 */
    public Map<String, Object> resume(String threadId, boolean approved, String comment) {
        var pending = interactionHandler.pending(threadId);
        if (pending == null) {
            Object done = results.get(threadId);
            if (done != null) {
                Map<String, Object> out = new LinkedHashMap<>(castMap(done));
                out.put("threadId", threadId);
                return out;
            }
            return Map.of("workflowStatus", "not_found",
                    "message", "线程 " + threadId + " 没有待审批或已完成的任务");
        }
        interactionHandler.submit(threadId, approved);
        // 等待后台执行完成（最长 2 分钟）
        for (int i = 0; i < 1200; i++) {
            Object done = results.get(threadId);
            if (done != null) {
                Map<String, Object> out = new LinkedHashMap<>(castMap(done));
                out.put("threadId", threadId);
                out.put("decision", approved ? "approved" : "rejected");
                out.put("comment", comment == null ? "" : comment);
                return out;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(100);
            } catch (InterruptedException ignore) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return Map.of("workflowStatus", "timeout", "threadId", threadId);
    }

    /** 查询当前快照。 */
    public Map<String, Object> state(String threadId) {
        var pending = interactionHandler.pending(threadId);
        if (pending != null) {
            return Map.of(
                    "workflowStatus", "waiting_human",
                    "threadId", threadId,
                    "toolName", pending.toolName(),
                    "args", pending.args());
        }
        Object done = results.get(threadId);
        if (done != null) {
            Map<String, Object> out = new LinkedHashMap<>(castMap(done));
            out.put("threadId", threadId);
            return out;
        }
        return Map.of("workflowStatus", "not_found", "threadId", threadId);
    }

    // ---------------------------------------------------------------- WorkflowDemo

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return DESCRIPTION;
    }

    /** 统一入口等价于 start。 */
    @Override
    public Map<String, Object> run(Map<String, Object> input) {
        return start(input);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }
}
