package com.example.dify.client;

import com.example.dify.dto.Dataset;
import com.example.dify.dto.DatasetPage;
import com.example.dify.dto.DocumentCreateResponse;
import com.example.dify.dto.IndexingStatusResponse;
import com.example.dify.dto.RetrievalRequest;
import com.example.dify.dto.RetrievalResponse;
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
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Dify 知识库接口客户端。
 *
 * <p>对应 Dify 文档「Knowledge API」。注意这类接口用的是
 * <b>知识库 Service API Key</b>（控制台 → 知识库 → Service API 创建），
 * 与应用 API Key 不是同一把。
 *
 * <p>典型用法：createDataset → createDocumentByText → 轮询 getIndexingStatus
 * 直到 completed → retrieve 验证检索效果。
 */
@Service
public class DifyKnowledgeClient {

    private static final Logger log = LoggerFactory.getLogger(DifyKnowledgeClient.class);

    private final RestClient restClient;

    public DifyKnowledgeClient(@Qualifier("difyKnowledgeRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /** 创建空知识库。索引方式默认高质量（high_quality，走向量 embedding） */
    public Dataset createDataset(String name) {
        return restClient.post()
                .uri("/datasets")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateDatasetRequest(name))
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(Dataset.class);
    }

    /** 知识库列表（分页） */
    public DatasetPage listDatasets(int page, int limit) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/datasets")
                        .queryParam("page", page)
                        .queryParam("limit", limit)
                        .build())
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(DatasetPage.class);
    }

    /**
     * 以纯文本创建文档并触发索引。文档创建是异步的，
     * 需用返回的 {@code batch} 轮询 {@link #getIndexingStatus}。
     */
    public DocumentCreateResponse createDocumentByText(String datasetId, String name, String text) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("text", text);
        body.put("indexing_technique", "high_quality");
        body.put("process_rule", Map.of("mode", "automatic"));
        return restClient.post()
                .uri("/datasets/{datasetId}/document/create-by-text", datasetId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(DocumentCreateResponse.class);
    }

    /** 轮询文档索引状态，直到 completed 或 error */
    public IndexingStatusResponse getIndexingStatus(String datasetId, String batch) {
        return restClient.get()
                .uri("/datasets/{datasetId}/documents/{batch}/indexing-status", datasetId, batch)
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(IndexingStatusResponse.class);
    }

    /**
     * 检索知识库，返回最相关的片段。
     * 既可用于「检索测试」，也可用于生产检索（把结果塞进 prompt 自己做 RAG）。
     */
    public RetrievalResponse retrieve(String datasetId, RetrievalRequest request) {
        return restClient.post()
                .uri("/datasets/{datasetId}/retrieve", datasetId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(org.springframework.http.HttpStatusCode::isError, this::handleError)
                .body(RetrievalResponse.class);
    }

    /** 把 Dify 的 4xx/5xx 响应转换成 DifyApiException（ErrorHandler 必须 void + throw） */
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

    /** POST /v1/datasets 请求体 */
    private record CreateDatasetRequest(String name) {
    }
}
