package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.ConnectableFlux;
import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * 冷流 vs 热流：
 * 冷流（Cold）：每次订阅都重新产生一份独立数据，订阅者之间互不影响。
 * 热流（Hot） ：所有订阅者共享同一个数据源，订阅晚的会错过之前的信号。
 */
public class ColdHotDemo {

    public static void main(String[] args) {
        // 1. 冷流：每个订阅者都完整收到 1、2、3
        Log.title("1. 冷流：两个订阅者各收到完整数据");
        Flux<Integer> cold = Flux.just(1, 2, 3)
                .doOnNext(value -> Log.info("冷流发出 -> %d", value));
        cold.subscribe(value -> Log.info("订阅者A -> %d", value));
        cold.subscribe(value -> Log.info("订阅者B -> %d", value));

        // 2. ConnectableFlux：调用 connect() 才开始发送，所有订阅者共享
        Log.title("2. ConnectableFlux：connect() 后两个订阅者共享同一序列");
        ConnectableFlux<Long> hot = Flux.interval(Duration.ofMillis(200))
                .take(5)
                .publish();
        hot.subscribe(value -> Log.info("热流A -> %d", value));
        hot.subscribe(value -> Log.info("热流B -> %d", value));
        Log.info("调用 connect() 开始发送");
        hot.connect();

        sleep(1200);

        // 3. refCount：第一个订阅者到来时自动连接，最后一个取消时自动断开
        Log.title("3. publish().refCount() 自动连接与断开");
        Flux<Long> shared = Flux.interval(Duration.ofMillis(300))
                .take(5)
                .publish()
                .refCount();
        shared.subscribe(value -> Log.info("refCount A -> %d", value));
        shared.subscribe(value -> Log.info("refCount B -> %d", value));

        sleep(1800);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
