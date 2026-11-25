package com.example.dify;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Dify Java 客户端示例应用入口。
 *
 * <p>启动后：
 * <ul>
 *   <li>演示页面：http://localhost:8080/ （流式聊天）</li>
 *   <li>健康检查：http://localhost:8080/actuator/health</li>
 *   <li>Dify 连通性：http://localhost:8080/api/dify/info</li>
 * </ul>
 */
@SpringBootApplication
public class DifyDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DifyDemoApplication.class, args);
    }
}
