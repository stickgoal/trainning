package com.example.dify.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Dify 连接配置，对应 application.yml 中 {@code dify.*}。
 *
 * <p>💡 Java 视角：等价于 Spring 里常见的 {@code @ConfigurationProperties} 外部化配置，
 * 和配 DataSource 一个思路——地址、账号（API Key）、超时。
 */
@ConfigurationProperties(prefix = "dify")
public class DifyProperties {

    /** Dify 服务地址（含 /v1），例如 {@code http://localhost/v1} */
    private String baseUrl = "http://localhost/v1";

    /** 应用 API Key（聊天/工作流应用）。服务端持有，切勿提交 Git 或下发前端 */
    private String appApiKey = "";

    /** 知识库 Service API Key（知识库接口专用，与应用 Key 不是同一个） */
    private String knowledgeApiKey = "";

    /** 请求超时（流式场景指响应空闲超时） */
    private Duration timeout = Duration.ofSeconds(120);

    /** 默认终端用户标识，Dify 用它隔离不同用户的会话与文件 */
    private String defaultUser = "demo-user";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getAppApiKey() {
        return appApiKey;
    }

    public void setAppApiKey(String appApiKey) {
        this.appApiKey = appApiKey;
    }

    public String getKnowledgeApiKey() {
        return knowledgeApiKey;
    }

    public void setKnowledgeApiKey(String knowledgeApiKey) {
        this.knowledgeApiKey = knowledgeApiKey;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public String getDefaultUser() {
        return defaultUser;
    }

    public void setDefaultUser(String defaultUser) {
        this.defaultUser = defaultUser;
    }
}
