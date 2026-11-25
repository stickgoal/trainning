package com.example.dify.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** POST /api/kb/retrieve 请求体 */
public record RetrieveRequest(
        @NotBlank(message = "datasetId 不能为空")
        String datasetId,
        @NotBlank(message = "query 不能为空")
        String query,
        @Positive(message = "topK 必须为正数")
        @Max(value = 20, message = "topK 最大 20")
        Integer topK) {
}
