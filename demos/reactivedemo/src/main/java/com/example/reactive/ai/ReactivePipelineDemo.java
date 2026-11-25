package com.example.reactive.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.List;

/**
 * 主线任务：批量意图分类流水线。
 * 8 条用户输入 → 并发调 DeepSeek → 解析 JSON → 打印结果。
 *
 * 集中展示了 Reactor 的核心能力：
 * flatMap 并发、doOnXxx 观测、onErrorResume/重试容错、concatMap 保序、背压限流。
 * 对应教材第三章、第四章。
 */
public class ReactivePipelineDemo {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final List<String> INPUTS = List.of(
            "成都今天天气怎么样", "我的订单到哪了", "你好呀", "帮我看看北京明天会不会下雨",
            "谢谢你的帮助", "我要退货", "现在几点了随便问问", "能帮我查下物流吗"
    );

    public static void main(String[] args) {
        DeepSeekClient client = new DeepSeekClient();
        long start = System.currentTimeMillis();

        Flux.fromIterable(INPUTS)                       // 1. 数据源：8 条输入
                .doOnNext(s -> System.out.println("[发出] " + s))
                // 2. flatMap 并发调用，concurrency=4 限制同时在途的请求数（这就是背压思想的体现）
                .flatMap(input -> client.classify(input)
                                .timeout(Duration.ofSeconds(25))                       // 单条超时保护
                                .retry(1)                                              // 失败重试 1 次
                                .onErrorResume(e -> Mono.just("{\"intent\":\"错误\",\"error\":\"" + e.getMessage() + "\"}"))
                                .map(ReactivePipelineDemo::extractIntent)              // 解析 intent
                                .map(intent -> input + "  ==>  " + intent),
                        4)
                .doOnNext(line -> System.out.println("[结果] " + line))
                .then()                                                                // 只关心完成信号
                .doOnSuccess(v -> System.out.printf("%n全部完成，耗时 %d ms%n",
                        System.currentTimeMillis() - start))
                .block();                                                              // main 方法里阻塞等待结束
    }

    /** 从模型返回的 JSON 里安全取出 intent 字段 */
    private static String extractIntent(String json) {
        try {
            JsonNode node = MAPPER.readTree(json);
            return node.path("intent").asText(json);
        } catch (Exception e) {
            return "解析失败: " + json;
        }
    }
}
