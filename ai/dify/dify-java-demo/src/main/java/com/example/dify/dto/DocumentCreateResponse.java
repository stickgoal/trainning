package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * POST /v1/datasets/{dataset_id}/document/create-by-text 响应。
 *
 * <p>文档创建是异步的：返回的 {@code batch} 用于轮询索引状态
 * （GET /v1/datasets/{dataset_id}/documents/{batch}/indexing-status）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DocumentCreateResponse(String batch, JsonNode document) {
}
