package com.example.dify.service;

import com.example.dify.client.DifyKnowledgeClient;
import com.example.dify.dto.Dataset;
import com.example.dify.dto.DocumentCreateResponse;
import com.example.dify.dto.IndexingStatusResponse;
import com.example.dify.dto.RetrievalRequest;
import com.example.dify.dto.RetrievalResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 知识库业务层：封装「建库 → 灌文档 → 等索引 → 检索」的异步流程。
 */
@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);

    /** 索引等待上限：60 次 × 5 秒 = 5 分钟 */
    private static final int MAX_POLLS = 60;
    private static final long POLL_INTERVAL_MS = 5_000L;

    private final DifyKnowledgeClient client;

    public KnowledgeService(DifyKnowledgeClient client) {
        this.client = client;
    }

    public Dataset createDataset(String name) {
        return client.createDataset(name);
    }

    /** 建库并灌入一篇文本文档，等索引完成后返回 */
    public Dataset createDatasetWithDocument(String name, String documentName, String text) {
        Dataset dataset = client.createDataset(name);
        DocumentCreateResponse batch = client.createDocumentByText(dataset.id(), documentName, text);
        waitIndexing(dataset.id(), batch.batch());
        return dataset;
    }

    /** 检索（默认向量检索 topK） */
    public RetrievalResponse retrieve(String datasetId, String query, Integer topK) {
        int k = topK == null ? 4 : topK;
        return client.retrieve(datasetId, RetrievalRequest.semantic(query, k));
    }

    /**
     * 轮询索引状态直到全部完成或出错。
     * 索引在 Dify 的 Celery worker 里异步执行，本地 Ollama embedding 小模型下
     * 一篇文档通常几秒到几十秒。
     */
    private void waitIndexing(String datasetId, String batch) {
        for (int i = 0; i < MAX_POLLS; i++) {
            IndexingStatusResponse status = client.getIndexingStatus(datasetId, batch);
            boolean allDone = status.data().stream()
                    .allMatch(item -> item.isCompleted() || item.isError());
            if (allDone) {
                boolean hasError = status.data().stream().anyMatch(IndexingStatusResponse.IndexingStatusItem::isError);
                if (hasError) {
                    throw new IllegalStateException("文档索引失败: " + status);
                }
                log.info("文档索引完成: dataset={}, batch={}", datasetId, batch);
                return;
            }
            sleep();
        }
        throw new IllegalStateException("等待索引超时（5 分钟）: dataset=" + datasetId + ", batch=" + batch);
    }

    private void sleep() {
        try {
            Thread.sleep(POLL_INTERVAL_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待索引被中断", e);
        }
    }
}
