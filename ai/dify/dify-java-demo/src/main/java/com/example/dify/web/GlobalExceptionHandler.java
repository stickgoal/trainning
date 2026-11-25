package com.example.dify.web;

import com.example.dify.exception.DifyApiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * 统一异常处理：把 Dify 的错误和参数校验错误转成 RFC 7807 ProblemDetail。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** Dify 返回的 4xx/5xx：透传状态码，附带 Dify 原始错误体方便排查 */
    @ExceptionHandler(DifyApiException.class)
    public ResponseEntity<ProblemDetail> handleDifyApi(DifyApiException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.valueOf(e.getStatus()), e.getMessage());
        pd.setTitle("Dify API Error");
        pd.setProperty("difyBody", e.getBody());
        return ResponseEntity.status(e.getStatus()).body(pd);
    }

    /** @Valid 参数校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "请求参数校验失败");
        List<String> errors = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .toList();
        pd.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(pd);
    }

    /** 兜底 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleOther(Exception e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, String.valueOf(e.getMessage()));
        pd.setTitle("Internal Error");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(pd);
    }
}
