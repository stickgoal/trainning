package com.example.dify.exception;

/**
 * Dify API 调用异常。携带 HTTP 状态码和 Dify 返回的原始错误体，便于排查。
 */
public class DifyApiException extends RuntimeException {

    private final int status;
    private final String body;

    public DifyApiException(int status, String body) {
        super("Dify API 调用失败: HTTP " + status + " - " + body);
        this.status = status;
        this.body = body;
    }

    public int getStatus() {
        return status;
    }

    public String getBody() {
        return body;
    }
}
