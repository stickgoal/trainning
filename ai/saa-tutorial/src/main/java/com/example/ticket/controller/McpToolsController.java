package com.example.ticket.controller;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MCP 工具清单查询接口。
 *
 * 作用：让「AI 应用到底拿到了哪些工具」变得可见。
 * 没有模型也能验证 MCP Client 是否成功发现了远程工具。
 */
@RestController
@RequestMapping("/mcp")
public class McpToolsController {

    /**
     * Spring AI 自动配置的 MCP 客户端会注册一个
     * SyncMcpToolCallbackProvider（ToolCallbackProvider 的实现），
     * 这里直接注入即可拿到远程 MCP Server 暴露的全部工具。
     */
    private final ToolCallbackProvider mcpToolCallbacks;

    public McpToolsController(ToolCallbackProvider mcpToolCallbacks) {
        this.mcpToolCallbacks = mcpToolCallbacks;
    }

    @GetMapping("/tools")
    public Map<String, Object> tools() {
        ToolCallback[] callbacks = mcpToolCallbacks.getToolCallbacks();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", callbacks.length);
        for (ToolCallback cb : callbacks) {
            ToolDefinition def = cb.getToolDefinition();
            result.put(def.name(), def.description());
        }
        return result;
    }
}