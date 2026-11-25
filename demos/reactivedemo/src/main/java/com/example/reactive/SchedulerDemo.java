package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * 线程调度。观察线程名是理解这两个操作符的最快方式：
 * subscribeOn：影响「订阅」发生在哪个线程，对整条链生效（多个时以最靠近源头的为准）。
 * publishOn ：只影响「它之后」的操作符在哪个线程执行，可多次插入切换线程。
 */
public class SchedulerDemo {

    public static void main(String[] args) {
        // 1. 默认在当前线程执行
        Log.title("1. 不指定调度器：在 main 线程执行");
        Flux.just(1, 2, 3)
                .doOnNext(value -> Log.info("默认线程 -> %d", value))
                .subscribe();

        // 2. subscribeOn：订阅动作及整条链都在 boundedElastic 线程
        Log.title("2. subscribeOn(boundedElastic) 影响整条链");
        Flux.just(1, 2, 3)
                .subscribeOn(Schedulers.boundedElastic())
                .map(value -> {
                    Log.info("map -> %d", value);
                    return value * 10;
                })
                .doOnNext(value -> Log.info("下游 -> %d", value))
                .subscribe();
        sleep(100); // 异步链，等待输出归位

        // 3. publishOn：只影响其后的操作符
        Log.title("3. publishOn(parallel) 只切换之后的线程");
        Flux.just(1, 2, 3)
                .doOnNext(value -> Log.info("publishOn 之前 -> %d", value))
                .publishOn(Schedulers.parallel())
                .map(value -> {
                    Log.info("publishOn 之后 -> %d", value);
                    return value * 10;
                })
                .subscribe();
        sleep(100);

        // 4. 组合使用：上游与下游分别在不同线程
        Log.title("4. subscribeOn + publishOn 组合");
        Flux.range(1, 3)
                .subscribeOn(Schedulers.boundedElastic())
                .doOnNext(value -> Log.info("上游 -> %d", value))
                .publishOn(Schedulers.parallel())
                .doOnNext(value -> Log.info("下游 -> %d", value))
                .subscribe();
        sleep(100);

        // 5. 选型速查
        Log.title("5. 调度器选型");
        Log.info("parallel()       固定线程池，适合 CPU 密集型计算");
        Log.info("boundedElastic() 可伸缩线程池，适合阻塞 I/O（JDBC、HTTP 调用）");
        Log.info("single()         单线程复用，适合需要严格顺序的场景");
        Log.info("immediate()      当前线程直接执行，适合测试");

        sleep(1000);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
