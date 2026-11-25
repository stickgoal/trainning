package com.example.ticket.mcp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

/**
 * 独立的 MCP Server 进程：把售后业务能力暴露成 MCP 服务。
 *
 * 为什么要单独一个进程？
 * 因为企业真实场景里，「提供工具的业务服务」和「使用工具的 AI 应用」
 * 通常就是两个独立的微服务。这里用两个进程演示，避免误解成同进程内调用。
 *
 * 注意 @ComponentScan：MCP Server 必须能扫到 config 包，
 * 因为暴露 @Tool 方法靠的是 ToolProviderConfig 里声明的 ToolCallbackProvider Bean。
 */
@SpringBootApplication
@ComponentScan(basePackages = {
        "com.example.ticket.mcp",
        "com.example.ticket.service",
        "com.example.ticket.config"
})
public class McpServerApp {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApp.class, args);
    }
}