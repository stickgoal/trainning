package com.example.dify;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 冒烟测试：验证 Spring 上下文能正常装配
 * （RestClient / WebClient / Service / Controller 全部就位）。
 */
@SpringBootTest(properties = {
        "dify.base-url=http://127.0.0.1:1/v1",
        "dify.app-api-key=test-key",
        "dify.knowledge-api-key=test-kb-key"
})
class DifyDemoApplicationTests {

    @Test
    void contextLoads() {
    }
}
