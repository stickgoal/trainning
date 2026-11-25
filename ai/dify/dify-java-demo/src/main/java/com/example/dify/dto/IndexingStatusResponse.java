package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** GET /v1/datasets/{dataset_id}/documents/{batch}/indexing-status 响应 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IndexingStatusResponse(List<IndexingStatusItem> data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IndexingStatusItem(
            String id,
            /** waiting → parsing → cleaning → splitting → indexing → completed / error */
            @JsonProperty("indexing_status") String indexingStatus,
            @JsonProperty("processing_started_at") Double processingStartedAt,
            @JsonProperty("processing_finished_at") Double processingFinishedAt,
            String error) {

        public boolean isCompleted() {
            return "completed".equals(indexingStatus);
        }

        public boolean isError() {
            return "error".equals(indexingStatus);
        }
    }
}
