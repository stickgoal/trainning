package com.example.reactive.ai;

import reactor.core.publisher.Mono;

/**
 * 最小闭环：一次 DeepSeek 调用 = 一个 Mono。
 * 对应教材第二章「最小闭环」。
 */
public class SingleCallDemo {

    public static void main(String[] args) {
        DeepSeekClient client = new DeepSeekClient();

        Mono<String> result = client.classify("成都今天天气怎么样");

        System.out.println("组装完毕，此刻还没有发出任何请求...");

        // subscribe() 才是启动开关：没有它，上面那行什么都不会发生。
        // 但 HTTP 调用在 boundedElastic 线程异步执行，若这里只用 subscribe()，
        // main 线程会立刻结束、来不及看到结果。所以演示里用 block() 等它返回。
        // 记住：block() 只适合在 demo / main 里用，业务链路里应保持全异步。
        String json = result.block();
        System.out.println("收到结果: " + json);
    }
}
