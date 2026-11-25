package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Flux：表示 0 到 N 个元素的异步序列。
 * 序列可以以 onComplete（正常结束）或 onError（异常终止）收尾。
 */
public class FluxDemo {

    public static void main(String[] args) {
        // 1. just：固定元素
        Log.title("1. Flux.just 发布固定元素");
        Flux.just("Spring", "Spring Boot", "Reactor")
                .subscribe(value -> Log.info("onNext -> %s", value));

        // 2. fromIterable：把集合适配成 Flux
        Log.title("2. Flux.fromIterable 从集合创建");
        List<String> names = Arrays.asList("Alice", "Bob", "Carol");
        Flux.fromIterable(names)
                .subscribe(value -> Log.info("onNext -> %s", value));

        // 3. range：整数区间
        Log.title("3. Flux.range 生成整数区间");
        Flux.range(1, 5)
                .subscribe(value -> Log.info("range -> %d", value));

        // 4. generate：同步逐个生成，适合演示背压
        Log.title("4. Flux.generate 逐个生成（配合 take 限制数量）");
        Flux.generate(
                () -> 0,                                  // 初始状态
                (state, sink) -> {                        // 每次生成一个元素
                    sink.next("第 " + state + " 条");
                    return state + 1;                     // 返回新状态
                })
                .take(3)
                .subscribe(value -> Log.info("generate -> %s", value));

        // 5. interval：定时序列（异步），take(5) 后自动完成
        Log.title("5. Flux.interval 每 200ms 发一个序号，取 5 个");
        Flux.interval(Duration.ofMillis(200))
                .take(5)
                .subscribe(
                        value -> Log.info("interval -> %d", value),
                        error -> Log.info("onError -> %s", error.getMessage()),
                        () -> Log.info("onComplete")
                );

        // interval 在并行线程上运行，主线程要等待才能看到输出
        sleep(1500);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
