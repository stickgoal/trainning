package com.example.dify.client;

import com.example.dify.dto.AppInfo;
import com.example.dify.dto.ChatMessageRequest;
import com.example.dify.dto.ChatMessageResponse;
import com.example.dify.dto.ConversationPage;
import com.example.dify.exception.DifyApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpRequest;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Dify 聊天接口客户端（阻塞模式）。
 *
 * <p>对应 Dify 文档「Chat App API」：
 * POST /v1/chat-messages、GET /v1/conversations、POST /v1/conversations/{id}/name、GET /v1/info。
 */
@Service
public class DifyChatClient {

    private static final Logger log = LoggerFactory.getLogger(DifyChatClient.class);

    private final RestClient restClient;

    public DifyChatClient(@Qualifier("difyRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * 阻塞模式发送消息。{@code conversationId} 为空 = 新会话；否则继续该会话。
     *
     * @return 完整回答 + 会话 id + token 用量（+ RAG 引用来源）
     */
    public ChatMessageResponse sendMessage(ChatMessageRequest request) {
        log.debug("调用 Dify chat-messages: user={}, query={}", request.user(), request.query());
        return restClient.post()
                .uri("/chat-messages")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(ChatMessageResponse.class);
    }

    /** 应用信息：验证 API Key / 确认应用模式 */
    public AppInfo getAppInfo() {
        return restClient.get()
                .uri("/info")
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(AppInfo.class);
    }

    /** 当前用户的会话列表（按最近活跃排序） */
    public ConversationPage listConversations(String user, Integer limit) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/conversations")
                        .queryParam("user", user)
                        .queryParamIfPresent("limit", Optional.ofNullable(limit))
                        .build())
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(ConversationPage.class);
    }

    /** 重命名会话（或让 Dify 自动生成标题） */
    public void renameConversation(String conversationId, String name, String user) {
        restClient.post()
                .uri("/conversations/{conversationId}/name", conversationId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new RenameRequest(name, user))
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .toBodilessEntity();
    }

    /**
     * 把 Dify 的 4xx/5xx 响应转换成 DifyApiException。
     *
     * <p>⚠ 注意 RestClient 的 ErrorHandler 是「void + 抛异常」的接口
     * （{@code void handle(HttpRequest, ClientHttpResponse) throws IOException}），
     * <b>不是</b>返回异常的函数——写成 return 异常会被静默丢弃，错误响应会被当成正常响应解析。
     */
    private void handleError(HttpRequest request, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String body;
        try {
            body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            body = "<错误体读取失败: " + e.getMessage() + ">";
        }
        log.warn("Dify 返回错误: status={}, body={}", status, body);
        throw new DifyApiException(status, body);
    }

    /** POST /v1/conversations/{id}/name 请求体 */
    private record RenameRequest(String name, String user) {
    }
}
