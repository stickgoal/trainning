package com.demo.saa.controller;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import com.alibaba.cloud.ai.graph.skills.SkillMetadata;
import com.alibaba.cloud.ai.graph.skills.registry.SkillRegistry;
import com.demo.saa.dto.ChatRequest;
import com.demo.saa.dto.ChatResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 能力演示 API。
 *
 * <ul>
 *     <li>POST /api/demo/react —— ReactAgent 基础演示（工具调用 + 多轮记忆）</li>
 *     <li>POST /api/demo/skills —— Agent Skill 演示（技能发现与按需加载）</li>
 *     <li>GET  /api/demo/skills —— 查看技能注册中心已加载的技能清单</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final ReactAgent reactDemoAgent;
    private final ReactAgent skillDemoAgent;
    private final SkillRegistry skillRegistry;

    public DemoController(ReactAgent reactDemoAgent,
                          ReactAgent skillDemoAgent,
                          SkillRegistry skillRegistry) {
        this.reactDemoAgent = reactDemoAgent;
        this.skillDemoAgent = skillDemoAgent;
        this.skillRegistry = skillRegistry;
    }

    /**
     * ReactAgent 基础演示：试试「现在几点了」「帮我算 (128+799)*2 等于多少」。
     * 同一 sessionId 连续提问可以体验多轮记忆。
     */
    @PostMapping("/react")
    public Mono<ChatResponse> reactDemo(@RequestBody @Valid ChatRequest request) {
        String sessionId = resolveSessionId(request.sessionId());
        return Mono.fromCallable(() -> {
            try {
                var config = com.alibaba.cloud.ai.graph.RunnableConfig.builder()
                        .threadId(sessionId)
                        .build();
                String reply = reactDemoAgent.call(request.message(), config).getText();
                return ChatResponse.of(sessionId, reply);
            } catch (GraphRunnerException e) {
                throw new RuntimeException("ReactAgent 执行失败：" + e.getMessage(), e);
            }
        });
    }

    /**
     * Agent Skill 演示：试试「7天无理由退货的运费谁承担」「满1000减100和品类券能叠加吗」。
     */
    @PostMapping("/skills")
    public Mono<ChatResponse> skillDemo(@RequestBody @Valid ChatRequest request) {
        String sessionId = resolveSessionId(request.sessionId());
        return Mono.fromCallable(() -> {
            try {
                var config = com.alibaba.cloud.ai.graph.RunnableConfig.builder()
                        .threadId(sessionId)
                        .build();
                String reply = skillDemoAgent.call(request.message(), config).getText();
                return ChatResponse.of(sessionId, reply);
            } catch (GraphRunnerException e) {
                throw new RuntimeException("SkillAgent 执行失败：" + e.getMessage(), e);
            }
        });
    }

    /**
     * 技能清单：模型可见的技能元数据（渐进式披露的第一层）。
     */
    @GetMapping("/skills")
    public Mono<Map<String, Object>> listSkills() {
        List<SkillMetadata> skills = skillRegistry.listAll();
        List<Map<String, String>> items = skills.stream()
                .map(s -> Map.of(
                        "name", s.getName(),
                        "description", s.getDescription(),
                        "skillPath", String.valueOf(s.getSkillPath())))
                .collect(Collectors.toList());
        return Mono.just(Map.of(
                "registryType", skillRegistry.getRegistryType(),
                "count", String.valueOf(skills.size()),
                "skills", items));
    }

    private String resolveSessionId(String sessionId) {
        return (sessionId == null || sessionId.isBlank()) ? UUID.randomUUID().toString() : sessionId;
    }
}
