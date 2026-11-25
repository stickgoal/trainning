package com.example.ticket.config;

import com.example.ticket.mcp.OrderTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把 {@link OrderTools} 里的 {@code @Tool} 方法注册为工具集合。
 *
 * 有了这个 Bean：
 * - 若本应用是 MCP Server，这些工具会被注册进 MCP Server，供远程客户端发现和调用；
 * - 若本应用是 MCP Client，注入 {@link ToolCallbackProvider} 就能拿到远程 MCP Server 暴露的工具。
 */
@Configuration(proxyBeanMethods = false)
public class ToolProviderConfig {

    /**
     * Spring AI 会自动发现容器里的 ToolCallbackProvider，
     * 并把它交给 MCP Server 或 ChatClient 使用。
     *
     * 注意：@Bean 方法名不要和工具类名相同（orderTools），
     * 否则会与 @Component 扫描到的 orderTools Bean 发生重名冲突。
     */
    @Bean
    public ToolCallbackProvider orderToolCallbackProvider(OrderTools orderTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(orderTools)
                .build();
    }
}