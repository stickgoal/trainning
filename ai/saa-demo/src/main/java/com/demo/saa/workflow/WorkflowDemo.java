package com.demo.saa.workflow;

import java.util.Map;

/**
 * 工作流演示统一接口。
 *
 * <p>高级封装版：每个工作流都是一个「Agent」——要么是 SAA 预置的 Flow Agent
 * （{@code SequentialAgent} / {@code ParallelAgent} / {@code LlmRoutingAgent}），
 * 要么是自定义 {@code FlowAgent}（条件 / 循环 / Plan-Execute / HITL）。
 * 全部通过 {@link #run(Map)} 统一执行：输入 Map 序列化为 JSON 作为 Agent 输入，
 * 返回最终 {@code OverAllState} 数据。
 *
 * <p><b>注意</b>：Flow Agent 的每个子步骤都是 LLM 驱动，执行需要可用的
 * {@code ChatModel}（DashScope API Key），与裸图版「无 Key 可跑」不同。
 */
public interface WorkflowDemo {

    /** 工作流唯一名称（同时是 API 路径键）。 */
    String name();

    /** 一句话说明，用于 API 目录展示。 */
    String description();

    /** 执行工作流，返回最终状态数据。 */
    Map<String, Object> run(Map<String, Object> input);
}
