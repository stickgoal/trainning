package com.example.reactive;

import com.example.reactive.support.Log;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 错误处理。
 * 关键认知：onError 是「终止信号」，出错后序列立即结束，后续元素不会再发。
 */
public class ErrorHandlingDemo {

    public static void main(String[] args) {
        // 1. 错误会终止序列
        Log.title("1. 错误是终止信号：0 之后的 4 不会被发出");
        Flux.just(1, 2, 0, 4)
                .map(n -> 10 / n)
                .subscribe(
                        value -> Log.info("onNext -> %d", value),
                        error -> Log.info("onError -> %s", error.getMessage())
                );

        // 2. onErrorReturn：出错时返回一个默认值（同样会终止序列）
        Log.title("2. onErrorReturn 返回默认值 -1");
        Flux.just(1, 0, 3)
                .map(n -> 10 / n)
                .onErrorReturn(-1)
                .subscribe(value -> Log.info("onNext -> %d", value));

        // 3. onErrorResume：出错时切换到备用流，可以继续发多个元素
        Log.title("3. onErrorResume 切换到备用流");
        Flux.just(1, 0, 3)
                .map(n -> 10 / n)
                .onErrorResume(error -> {
                    Log.info("捕获错误：%s，切换备用流", error.getMessage());
                    return Flux.just(99, 100);
                })
                .subscribe(value -> Log.info("onNext -> %d", value));

        // 4. onErrorMap：转换异常类型，保留原始异常作为 cause
        Log.title("4. onErrorMap 包装异常");
        Mono.just("bad")
                .map(Integer::parseInt)
                .onErrorMap(e -> new IllegalStateException("数字格式非法", e))
                .subscribe(
                        value -> Log.info("onNext -> %d", value),
                        error -> Log.info("onError -> %s: %s",
                                error.getClass().getSimpleName(), error.getMessage())
                );

        // 5. retry(n)：重新订阅 n 次，注意副作用会重复执行
        Log.title("5. retry(3)：失败后重新订阅，第 3 次成功");
        AtomicInteger attempts = new AtomicInteger();
        Mono.fromCallable(() -> {
            int count = attempts.incrementAndGet();
            Log.info("第 %d 次尝试", count);
            if (count < 2) {
                throw new RuntimeException("临时故障");
            }
            return "成功";
        })
                .retry(3)
                .subscribe(
                        value -> Log.info("最终结果 -> %s", value),
                        error -> Log.info("最终失败 -> %s", error.getMessage())
                );
    }
}
