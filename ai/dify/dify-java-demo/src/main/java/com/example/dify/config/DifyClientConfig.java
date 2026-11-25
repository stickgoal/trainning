package com.example.dify.config;

import java.net.http.HttpClient;
import java.time.Duration;

import io.netty.channel.ChannelOption;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Dify HTTP 客户端配置。
 *
 * <p>两个客户端分工：
 * <ul>
 *   <li>{@link RestClient}：阻塞式调用（聊天阻塞模式、工作流、知识库管理），同步 API 友好；</li>
 *   <li>{@link WebClient}：流式调用（SSE），唯一能在 MVC 应用里优雅消费事件流的方式。</li>
 * </ul>
 *
 * <p>💡 Java 视角：就像给 Feign/RestTemplate 统一配 baseUrl 和鉴权头，
 * 这里只不过把「用户密码」换成了 Dify 的 Bearer API Key。
 */
@Configuration
@EnableConfigurationProperties(DifyProperties.class)
public class DifyClientConfig {

    /** 应用接口（/chat-messages、/workflows/run）用的 RestClient，携带应用 API Key */
    @Bean
    public RestClient difyRestClient(DifyProperties props) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        return RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(new JdkClientHttpRequestFactory(jdkClient))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.getAppApiKey())
                .build();
    }

    /**
     * 知识库接口（/datasets/**）用的 RestClient。
     * 注意：知识库 Key 与应用 Key 是两把不同的 Key（Dify 控制台 → 知识库 → Service API）。
     */
    @Bean
    public RestClient difyKnowledgeRestClient(DifyProperties props) {
        HttpClient jdkClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        return RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .requestFactory(new JdkClientHttpRequestFactory(jdkClient))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.getKnowledgeApiKey())
                .build();
    }

    /** 流式（SSE）WebClient，同样携带应用 API Key */
    @Bean
    public WebClient difyWebClient(DifyProperties props) {
        reactor.netty.http.client.HttpClient reactorClient = reactor.netty.http.client.HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
                .responseTimeout(props.getTimeout());
        return WebClient.builder()
                .baseUrl(props.getBaseUrl())
                .clientConnector(new ReactorClientHttpConnector(reactorClient))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + props.getAppApiKey())
                // 单条 SSE 事件（message_end 带 usage 元数据）可能超过默认 256KB
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
    }
}
