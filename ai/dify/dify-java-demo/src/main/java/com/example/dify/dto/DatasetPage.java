package com.example.dify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** GET /v1/datasets 响应：知识库分页列表 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DatasetPage(
        List<Dataset> data,
        @JsonProperty("has_more") Boolean hasMore,
        Integer page,
        Integer limit,
        Integer total) {
}
