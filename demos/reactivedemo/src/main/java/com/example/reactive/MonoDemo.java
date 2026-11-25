package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mono：表示 0 或 1 个元素的异步序列。
 * 三个信号：onNext（最多一次）、onComplete / onError（二选一，终结信号）。
 */
public class MonoDemo {

    public static void main(String[] args) {
        // 1. just：组装时就确定了值
        Log.title("1. Mono.just 发布单个元素");
        Mono<String> hello = Mono.just("Hello Reactor");
        hello.subscribe(value -> Log.info("onNext -> %s", value));

        // 2. empty：不发元素，只发完成信号
        Log.title("2. Mono.empty 只发 onComplete");
        Mono.empty().subscribe(
                value -> Log.info("onNext -> %s", value),
                error -> Log.info("onError -> %s", error.getMessage()),
                () -> Log.info("onComplete（没有元素）")
        );

        // 3. 懒执行：不订阅就不执行
        Log.title("3. fromCallable 是懒执行的");
        Mono<String> lazy = Mono.fromCallable(() -> {
            Log.info("fromCallable 内部开始计算");
            return "lazy value";
        });
        Log.info("先创建 Mono，此刻尚未订阅");
        lazy.subscribe(value -> Log.info("第一次订阅 -> %s", value));
        lazy.subscribe(value -> Log.info("第二次订阅 -> %s", value));

        // 4. defer：每次订阅都重新创建序列
        Log.title("4. Mono.defer 每次订阅重新生成值");
        AtomicInteger counter = new AtomicInteger(0);
        Mono<Integer> deferred = Mono.defer(() -> Mono.just(counter.incrementAndGet()));
        deferred.subscribe(value -> Log.info("defer 第1次订阅 -> %d", value));
        deferred.subscribe(value -> Log.info("defer 第2次订阅 -> %d", value));

        // 5. 对比 just：值在组装时固定，与订阅次数无关
        Log.title("5. 对比 just：值在组装时就固定了");
        Mono<Integer> fixed = Mono.just(counter.incrementAndGet());
        fixed.subscribe(value -> Log.info("just 第1次订阅 -> %d", value));
        fixed.subscribe(value -> Log.info("just 第2次订阅 -> %d", value));
    }
}
