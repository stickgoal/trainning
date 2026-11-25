package com.demo.saa.workflow;

import com.demo.saa.workflow.dto.HitlDecisionRequest;
import com.demo.saa.workflow.dto.WorkflowRunRequest;
import com.demo.saa.workflow.hitl.HumanInTheLoopRefundAgent;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多工作流演示 API（高级封装版）。
 *
 * <ul>
 *     <li>GET  /api/workflow —— 工作流目录（名称 + 说明）</li>
 *     <li>POST /api/workflow/{name} —— 执行指定工作流</li>
 *     <li>POST /api/workflow/hitl/start —— 启动 HITL 退款审批（模型发起退款，停在人工审批）</li>
 *     <li>POST /api/workflow/hitl/resume —— 提交人工决策，继续执行</li>
 *     <li>GET  /api/workflow/hitl/{threadId} —— 查询待审批快照</li>
 * </ul>
 *
 * <p>所有工作流的节点均为 LLM 驱动（Flow Agent 家族语义），执行需要
 * {@code AI_DASHSCOPE_API_KEY}。
 */
@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {

    private final Map<String, WorkflowDemo> catalog;
    private final HumanInTheLoopRefundAgent hitl;

    public WorkflowController(Map<String, WorkflowDemo> workflowCatalog,
                              HumanInTheLoopRefundAgent humanInTheLoopRefundAgent) {
        this.catalog = workflowCatalog;
        this.hitl = humanInTheLoopRefundAgent;
    }

    /** 工作流目录。 */
    @GetMapping
    public Map<String, Object> list() {
        List<Map<String, String>> items = catalog.values().stream()
                .map(w -> Map.of(
                        "name", w.name(),
                        "description", w.description(),
                        "runEndpoint", "/api/workflow/" + w.name()))
                .toList();
        return Map.of("count", items.size(), "workflows", items);
    }

    /** 执行指定工作流。 */
    @PostMapping("/{name}")
    public ResponseEntity<Map<String, Object>> run(
            @PathVariable String name, @RequestBody WorkflowRunRequest request) {
        WorkflowDemo workflow = catalog.get(name);
        if (workflow == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> result = new LinkedHashMap<>(workflow.run(request.input()));
        result.put("workflow", name);
        return ResponseEntity.ok(result);
    }

    /** 启动 HITL 流程：模型发起退款，停在人工审批点。 */
    @PostMapping("/hitl/start")
    public Map<String, Object> hitlStart(@RequestBody WorkflowRunRequest request) {
        Map<String, Object> result = new LinkedHashMap<>(hitl.start(request.input()));
        result.put("workflow", hitl.name());
        return result;
    }

    /** 提交人工决策并从审批点继续。 */
    @PostMapping("/hitl/resume")
    public Map<String, Object> hitlResume(@RequestBody HitlDecisionRequest request) {
        Map<String, Object> result = new LinkedHashMap<>(
                hitl.resume(request.threadId(), request.approved(), request.comment()));
        result.put("workflow", hitl.name());
        result.put("threadId", request.threadId());
        return result;
    }

    /** 查询 HITL 当前待审批快照。 */
    @GetMapping("/hitl/{threadId}")
    public Map<String, Object> hitlState(@PathVariable String threadId) {
        return hitl.state(threadId);
    }
}
