package com.example.dify.client;

import com.example.dify.dto.Dataset;
import com.example.dify.dto.DatasetPage;
import com.example.dify.dto.DocumentCreateResponse;
import com.example.dify.dto.IndexingStatusResponse;
import com.example.dify.dto.RetrievalRequest;
import com.example.dify.dto.RetrievalResponse;
import com.example.dify.support.MockDifyServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 知识库客户端测试。注意知识库接口用的是独立的知识库 API Key。
 */
class DifyKnowledgeClientTest {

    private MockDifyServer server;
    private DifyKnowledgeClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockDifyServer(request -> {
            if ("POST".equals(request.method()) && request.path().equals("/v1/datasets")) {
                return MockDifyServer.StubResponse.json("""
                        {"id":"ds-1","name":"Java 面试题库","embedding_model":"bge-m3","document_count":0}
                        """);
            }
            if ("POST".equals(request.method()) && request.path().equals("/v1/datasets/ds-1/document/create-by-text")) {
                return MockDifyServer.StubResponse.json("""
                        {"batch":"batch-1","document":{"id":"doc-1","name":"Java 基础.md"}}
                        """);
            }
            if ("GET".equals(request.method()) && request.path().equals("/v1/datasets/ds-1/documents/batch-1/indexing-status")) {
                return MockDifyServer.StubResponse.json("""
                        {"data":[{"id":"doc-1","indexing_status":"completed","error":null}]}
                        """);
            }
            if ("POST".equals(request.method()) && request.path().equals("/v1/datasets/ds-1/retrieve")) {
                return MockDifyServer.StubResponse.json("""
                        {
                          "query": {"content": "什么是 Dify"},
                          "records": [
                            {
                              "score": 0.92,
                              "segment": {
                                "id": "seg-1",
                                "position": 1,
                                "content": "Dify is an open-source LLM app development platform.",
                                "keywords": ["dify", "platform"],
                                "document_id": "doc-1",
                                "document": {"id": "doc-1", "name": "guide.txt", "data_source_type": "upload_file"}
                              }
                            }
                          ]
                        }
                        """);
            }
            if ("GET".equals(request.method()) && request.path().equals("/v1/datasets")) {
                return MockDifyServer.StubResponse.json("""
                        {"data":[{"id":"ds-1","name":"Java 面试题库"}],"has_more":false,"page":1,"limit":20,"total":1}
                        """);
            }
            return MockDifyServer.StubResponse.json(404, "{\"code\":\"not_found\",\"message\":\"Not Found\"}");
        });
        client = new DifyKnowledgeClient(RestClient.builder()
                .baseUrl(server.baseUrl())
                .defaultHeader("Authorization", "Bearer test-kb-key")
                .build());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void createDataset_returnsId() {
        Dataset dataset = client.createDataset("Java 面试题库");
        assertEquals("ds-1", dataset.id());
        assertEquals("Java 面试题库", dataset.name());
    }

    @Test
    void createDocumentByText_usesHighQualityIndexing() {
        DocumentCreateResponse resp = client.createDocumentByText("ds-1", "Java 基础.md", "# Java 基础\n\nJVM 是...");
        assertEquals("batch-1", resp.batch());

        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("/v1/datasets/ds-1/document/create-by-text", req.path());
        assertTrue(req.body().contains("\"indexing_technique\":\"high_quality\""));
        assertTrue(req.body().contains("JVM 是"));
    }

    @Test
    void getIndexingStatus_parsesStatus() {
        IndexingStatusResponse resp = client.getIndexingStatus("ds-1", "batch-1");
        assertEquals(1, resp.data().size());
        assertTrue(resp.data().get(0).isCompleted());
    }

    @Test
    void retrieve_parsesRecordsAndSegment() {
        RetrievalResponse resp = client.retrieve("ds-1", RetrievalRequest.semantic("什么是 Dify", 4));
        assertEquals(1, resp.records().size());
        assertEquals(0.92, resp.records().get(0).score());
        assertEquals("Dify is an open-source LLM app development platform.", resp.records().get(0).segment().content());
        assertEquals("guide.txt", resp.records().get(0).segment().document().name());

        MockDifyServer.RecordedRequest req = server.firstRequest();
        assertEquals("Bearer test-kb-key", req.authorization(), "知识库接口必须带知识库 Key");
        assertTrue(req.body().contains("\"search_method\":\"semantic_search\""));
        assertTrue(req.body().contains("\"top_k\":4"));
    }

    @Test
    void listDatasets_paginates() {
        DatasetPage page = client.listDatasets(1, 20);
        assertEquals(1, page.total());
        assertEquals(1, page.data().size());
    }
}
