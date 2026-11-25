package com.example.reactive.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 用 Reactor 的 Mono 封装 DeepSeek 官方 API（OpenAI 兼容接口）。
 *
 * 关键点：
 * 1. 阻塞的 HttpClient.send() 用 Mono.fromCallable 包起来 —— 只有被订阅时才真正执行（懒执行）。
 * 2. 用 subscribeOn(boundedElastic()) 把阻塞调用切到弹性线程池，绝不占用 parallel 计算线程。
 * 3. API Key 从系统环境变量 DEEPSEEK_API_KEY 读取，绝不写死在代码里。
 */
public class DeepSeekClient {

    private static final String BASE_URL = "https://api.deepseek.com";
    private static final String MODEL = "deepseek-flash";
    private static final String SYSTEM_PROMPT =
            "你是客服意图分类器。只输出一个 JSON：{\"intent\": \"查询天气|查询订单|闲聊\"}，不要输出任何多余文字。";

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /**
     * 返回「一次调用 = 一个结果」的 Mono。
     * 注意：此刻不会真的发请求，只有下游 subscribe() 时才执行。
     */
    public Mono<String> classify(String userInput) {
        return Mono.fromCallable(() -> doCall(userInput))
                .subscribeOn(Schedulers.boundedElastic());
    }

    /** 真正发起 HTTP 请求（阻塞方法），由 Mono 负责在合适的线程调度它。 */
    private String doCall(String userInput) throws Exception {
        String apiKey = System.getenv("DEEPSEEK_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("未配置环境变量 DEEPSEEK_API_KEY");
        }

        String body = mapper.writeValueAsString(Map.of(
                "model", MODEL,
                "messages", List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user", "content", userInput)),
                "max_tokens", 800,        // deepseek-flash 是推理模型，要给足额度，否则 content 为空
                "stream", false
        ));

        HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL + "/chat/completions"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " " + response.body());
        }

        JsonNode root = mapper.readTree(response.body());
        // 取 content 字段；推理模型的思考过程在 reasoning_content，不作为结果
        return root.path("choices").get(0).path("message").path("content").asText();
    }
}
