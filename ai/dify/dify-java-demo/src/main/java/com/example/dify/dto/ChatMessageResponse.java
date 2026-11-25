package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * POST /v1/chat-messages 阻塞模式响应。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatMessageResponse(
        String event,
        String id,
        @JsonProperty("message_id") String messageId,
        @JsonProperty("conversation_id") String conversationId,
        String mode,
        String answer,
        @JsonProperty("created_at") Long createdAt,
        @JsonProperty("task_id") String taskId,
        ChatMetadata metadata) {

    /** usage = token 用量；retrieverResources = 知识库引用来源（RAG 场景） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChatMetadata(
            Usage usage,
            @JsonProperty("retriever_resources") List<RetrieverResource> retrieverResources) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Usage(
            @JsonProperty("prompt_tokens") Integer promptTokens,
            @JsonProperty("completion_tokens") Integer completionTokens,
            @JsonProperty("total_tokens") Integer totalTokens,
            Double latency,
            @JsonProperty("total_price") String totalPrice,
            String currency) {
    }

    /** 知识库检索命中的片段，可直接展示给用户当"引用来源" */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RetrieverResource(
            @JsonProperty("dataset_id") String datasetId,
            @JsonProperty("dataset_name") String datasetName,
            @JsonProperty("document_id") String documentId,
            @JsonProperty("document_name") String documentName,
            @JsonProperty("segment_id") String segmentId,
            Integer position,
            Double score,
            String content) {
    }
}
