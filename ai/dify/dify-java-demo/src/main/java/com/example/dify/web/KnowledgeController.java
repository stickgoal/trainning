package com.example.dify.web;

import com.example.dify.service.KnowledgeService;
import com.example.dify.dto.Dataset;
import com.example.dify.dto.RetrievalResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识库接口：建库 + 检索测试。
 *
 * <p>文档上传走 POST /api/kb/documents（multipart 文件），
 * 这里演示最常用的「文本文档」路径，足够跑通 RAG 全流程。
 */
@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    /** 创建知识库 */
    @PostMapping("/datasets")
    public Dataset createDataset(@Valid @RequestBody CreateDatasetRequest req) {
        return knowledgeService.createDataset(req.name());
    }

    /** 检索测试：直接查知识库，返回最相关的片段 */
    @PostMapping("/retrieve")
    public RetrievalResponse retrieve(@Valid @RequestBody RetrieveRequest req) {
        return knowledgeService.retrieve(req.datasetId(), req.query(), req.topK());
    }

    public record CreateDatasetRequest(@NotBlank(message = "name 不能为空") String name) {
    }
}
