package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * 常用操作符。
 * map：同步一对一转换；flatMap：异步打平、顺序不保证；concatMap：保序打平。
 */
public class OperatorDemo {

    public static void main(String[] args) {
        // 1. map：一对一转换
        Log.title("1. map 一对一转换");
        Flux.just(1, 2, 3)
                .map(n -> n * 10)
                .subscribe(value -> Log.info("map -> %d", value));

        // 2. filter：过滤
        Log.title("2. filter 过滤偶数");
        Flux.range(1, 10)
                .filter(n -> n % 2 == 0)
                .subscribe(value -> Log.info("偶数 -> %d", value));

        // 3. flatMap：打平为多个流，交错执行，顺序不保证
        Log.title("3. flatMap 异步打平（注意输出顺序）");
        Flux.just("A", "B", "C")
                .flatMap(s -> Flux.just(s + "1", s + "2")
                        .delayElements(Duration.ofMillis(s.equals("B") ? 50 : 10)))
                .subscribe(value -> Log.info("flatMap -> %s", value));
        sleep(150); // 等待异步输出，避免串到下一章节

        // 4. concatMap：逐个订阅内部流，严格保序
        Log.title("4. concatMap 保序打平");
        Flux.just("A", "B", "C")
                .concatMap(s -> Flux.just(s + "1", s + "2"))
                .subscribe(value -> Log.info("concatMap -> %s", value));

        // 5. doOnXxx：插入副作用，调试链路时非常有用
        Log.title("5. doOnSubscribe / doOnNext / doOnComplete");
        Flux.just(1, 2, 3)
                .doOnSubscribe(subscription -> Log.info("doOnSubscribe"))
                .doOnNext(value -> Log.info("doOnNext -> %d", value))
                .doOnComplete(() -> Log.info("doOnComplete"))
                .subscribe();

        // 6. 聚合：reduce / collectList
        Log.title("6. reduce 求和、collectList 收集为列表");
        Flux.just(1, 2, 3, 4)
                .reduce(0, Integer::sum)
                .subscribe(value -> Log.info("求和 -> %d", value));

        Flux.just("a", "b", "c")
                .collectList()
                .subscribe(list -> Log.info("列表 -> %s", list));

        sleep(500);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
