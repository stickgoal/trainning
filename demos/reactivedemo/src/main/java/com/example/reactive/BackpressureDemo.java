package com.example.reactive;

import com.example.reactive.support.Log;
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;

/**
 * 背压（Backpressure）：下游通过 request(n) 告诉上游「我只要 n 个」，
 * 避免快速生产者压垮慢速消费者。Reactive Streams 规范的核心。
 */
public class BackpressureDemo {

    public static void main(String[] args) {
        // 1. 观察下游的请求量
        Log.title("1. doOnRequest 观察请求量（默认无限请求）");
        Flux.range(1, 100)
                .doOnRequest(n -> Log.info("上游收到 request -> %s", n == Long.MAX_VALUE ? "MAX" : n))
                .take(5)
                .subscribe(value -> Log.info("onNext -> %d", value));

        // 2. BaseSubscriber：手动控制节奏，处理完一个再要一个
        Log.title("2. BaseSubscriber 手动 request(1)");
        Flux.range(1, 5)
                .doOnRequest(n -> Log.info("上游收到 request -> %d", n))
                .subscribe(new BaseSubscriber<Integer>() {
                    @Override
                    protected void hookOnSubscribe(Subscription subscription) {
                        Log.info("订阅建立，先请求 1 个");
                        subscription.request(1);
                    }

                    @Override
                    protected void hookOnNext(Integer value) {
                        Log.info("处理完 -> %d，再要 1 个", value);
                        request(1);
                    }

                    @Override
                    protected void hookOnComplete() {
                        Log.info("hookOnComplete");
                    }
                });

        // 3. 溢出策略：消费者慢于生产者时丢弃来不及处理的元素
        Log.title("3. onBackpressureDrop 丢弃处理不过来的元素");
        Flux.interval(Duration.ofMillis(10))
                .onBackpressureDrop(dropped -> Log.info("丢弃 -> %d", dropped))
                .take(5)
                .publishOn(Schedulers.parallel(), 1) // prefetch=1，一次只拉一个
                .subscribe(
                        value -> {
                            Log.info("慢速处理 -> %d", value);
                            sleep(30);
                        },
                        error -> Log.info("onError -> %s", error.getMessage())
                );

        sleep(1200);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
