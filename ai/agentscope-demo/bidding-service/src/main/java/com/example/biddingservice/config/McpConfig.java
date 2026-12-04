package com.example.biddingservice.config;

import com.example.biddingservice.tool.McpBidRecordTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MCP Server 配置。
 *
 * <p>与 demall-ai-mcp-server 一样：把 @Tool 方法注册为 ToolCallbackProvider，
 * Spring AI 的 MCP 自动配置会把它暴露给 tools/list 与 tools/call。
 */
@Configuration
public class McpConfig {

    @Bean
    public ToolCallbackProvider mcpToolCallbackProvider(McpBidRecordTools bidRecordTools) {
        return MethodToolCallbackProvider.builder().toolObjects(bidRecordTools).build();
    }
}
