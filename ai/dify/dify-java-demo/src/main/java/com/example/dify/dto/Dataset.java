package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 知识库（dataset）概要 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Dataset(
        String id,
        String name,
        String description,
        String permission,
        @JsonProperty("embedding_model") String embeddingModel,
        @JsonProperty("embedding_available") Boolean embeddingAvailable,
        @JsonProperty("document_count") Integer documentCount,
        @JsonProperty("word_count") Integer wordCount,
        @JsonProperty("created_at") Long createdAt) {
}
