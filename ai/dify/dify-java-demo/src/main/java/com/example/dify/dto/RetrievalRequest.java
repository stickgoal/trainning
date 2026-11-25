package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * POST /v1/datasets/{dataset_id}/retrieve 请求体（知识库检索）。
 *
 * <p>同一个接口既用于控制台「检索测试」，也用于生产检索。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RetrievalRequest(
        String query,
        @JsonProperty("retrieval_model") RetrievalModel retrievalModel) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RetrievalModel(
            /** semantic_search=向量 / full_text_search=全文 / hybrid_search=混合 */
            @JsonProperty("search_method") String searchMethod,
            @JsonProperty("top_k") Integer topK,
            @JsonProperty("score_threshold_enabled") Boolean scoreThresholdEnabled,
            @JsonProperty("score_threshold") Double scoreThreshold,
            @JsonProperty("reranking_model") RerankingModel rerankingModel) {
    }

    /** 重排序模型（可选）。不配则按向量相似度原样返回 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RerankingModel(
            @JsonProperty("reranking_provider_name") String providerName,
            @JsonProperty("reranking_model_name") String modelName) {
    }

    /** 便捷工厂：纯向量检索，返回 topK 个片段 */
    public static RetrievalRequest semantic(String query, int topK) {
        return new RetrievalRequest(query, new RetrievalModel("semantic_search", topK, null, null, null));
    }

    /** 便捷工厂：混合检索（向量 + 全文关键词），中文场景通常比纯向量更稳 */
    public static RetrievalRequest hybrid(String query, int topK) {
        return new RetrievalRequest(query, new RetrievalModel("hybrid_search", topK, null, null, null));
    }
}
