package com.example.dify.support;

import com.sun.net.httpserver.HttpServer;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * 测试替身：用 JDK 自带的 {@link HttpServer} 模拟 Dify API。
 *
 * <p>不引 WireMock / MockWebServer，不起 Spring， Junior 友好：
 * 一个 Lambda 决定「收到什么请求返回什么响应」，同时记录请求供断言。
 */
public final class MockDifyServer implements AutoCloseable {

    /** 记录到的请求 */
    public record RecordedRequest(String method, String path, String query, String body, String authorization) {
    }

    /** 桩响应 */
    public record StubResponse(int status, String contentType, String body) {

        public static StubResponse json(String body) {
            return new StubResponse(200, MediaType.APPLICATION_JSON_VALUE, body);
        }

        public static StubResponse json(int status, String body) {
            return new StubResponse(status, MediaType.APPLICATION_JSON_VALUE, body);
        }

        public static StubResponse sse(String body) {
            return new StubResponse(200, "text/event-stream; charset=UTF-8", body);
        }
    }

    private final HttpServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

    /**
     * @param handler 收到请求后返回桩响应（可按 method/path 分发）
     */
    public MockDifyServer(Function<RecordedRequest, StubResponse> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            RecordedRequest request = new RecordedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getQuery(),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("Authorization"));
            requests.add(request);

            StubResponse response = handler.apply(request);
            byte[] body = response.body() == null ? new byte[0] : response.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", response.contentType());
            exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            } else {
                exchange.close();
            }
        });
        server.start();
    }

    /** Dify API base（带 /v1），直接喂给客户端配置 */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    public List<RecordedRequest> requests() {
        return requests;
    }

    /** 取第一条（通常也是唯一一条）请求 */
    public RecordedRequest firstRequest() {
        return requests.get(0);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
