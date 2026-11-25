package com.example.reactive;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 响应式代码的测试范式：StepVerifier。
 * 它把「期望的信号序列」声明出来，并验证 subscribe / request / cancel 等交互。
 */
class StepVerifierTest {

    @Test
    @DisplayName("验证 Flux 依次发出的元素和完成信号")
    void verifyFluxSequence() {
        Flux<Integer> flux = Flux.just(1, 2, 3).map(n -> n * 2);

        StepVerifier.create(flux)
                .expectNext(2)
                .expectNext(4)
                .expectNext(6)
                .verifyComplete();
    }

    @Test
    @DisplayName("验证错误信号：类型与消息")
    void verifyError() {
        Mono<Integer> mono = Mono.just("bad")
                .map(Integer::parseInt)
                .onErrorMap(e -> new IllegalStateException("数字格式非法", e));

        StepVerifier.create(mono)
                .expectErrorMatches(e -> e instanceof IllegalStateException
                        && "数字格式非法".equals(e.getMessage()))
                .verify();
    }

    @Test
    @DisplayName("虚拟时间：3 秒的定时任务瞬间测完，无需真实等待")
    void verifyWithVirtualTime() {
        StepVerifier.withVirtualTime(() -> Flux.interval(Duration.ofSeconds(1)).take(3))
                .expectSubscription()
                .thenAwait(Duration.ofSeconds(3))
                .expectNext(0L, 1L, 2L)
                .verifyComplete();
    }

    @Test
    @DisplayName("空 Mono：不发元素，只发完成信号")
    void verifyEmptyMono() {
        StepVerifier.create(Mono.empty())
                .verifyComplete();
    }

    @Test
    @DisplayName("只关心数量时用 expectNextCount，避免断言顺序")
    void verifyElementCount() {
        Flux<Integer> flux = Flux.just(1, 2, 3).flatMap(n -> Mono.just(n * n));

        StepVerifier.create(flux)
                .expectNextCount(3)
                .verifyComplete();
    }

    @Test
    @DisplayName("验证背压：初始请求 0，手动逐步 request")
    void verifyBackpressure() {
        StepVerifier.create(Flux.just(1, 2, 3), 0)
                .expectSubscription()
                .thenRequest(1)
                .expectNext(1)
                .thenRequest(2)
                .expectNext(2, 3)
                .verifyComplete();
    }

    @Test
    @DisplayName("验证 doOnNext 等副作用确实执行")
    void verifySideEffect() {
        AtomicInteger counter = new AtomicInteger();
        Flux<Integer> flux = Flux.just(1, 2, 3).doOnNext(n -> counter.incrementAndGet());

        StepVerifier.create(flux)
                .expectNext(1, 2, 3)
                .verifyComplete();

        assertEquals(3, counter.get());
    }
}
