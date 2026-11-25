package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * POST /v1/datasets/{dataset_id}/retrieve 响应。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RetrievalResponse(Query query, List<RetrievalRecord> records) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Query(String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RetrievalRecord(Double score, Segment segment) {
    }

    /** 命中片段（chunk） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Segment(
            String id,
            Integer position,
            String content,
            List<String> keywords,
            @JsonProperty("document_id") String documentId,
            DocumentRef document,
            Integer tokens,
            @JsonProperty("word_count") Integer wordCount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DocumentRef(
            String id,
            String name,
            @JsonProperty("data_source_type") String dataSourceType) {
    }
}
