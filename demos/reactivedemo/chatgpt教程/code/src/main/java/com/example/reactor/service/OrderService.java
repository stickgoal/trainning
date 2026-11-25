package com.example.reactor.service;
import com.example.reactor.domain.*;
import com.example.reactor.infra.DemoRepositories;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
@Service
public class OrderService {
    private final DemoRepositories repositories;
    public OrderService(DemoRepositories repositories) { this.repositories = repositories; }
    public Mono<OrderView> findView(String id) {
        return repositories.order(id).switchIfEmpty(Mono.error(new OrderNotFoundException(id)))
            .flatMap(order -> Mono.zip(repositories.user(order.userId()), findItems(order.itemIds()).collectList())
                .map(tuple -> new OrderView(order, tuple.getT1(), tuple.getT2(), total(tuple.getT2()))));
    }
    private Flux<Item> findItems(List<String> ids) {
        // concatMap 明确保留输入顺序；真实远程调用可评估有界并发的 flatMapSequential。
        return Flux.fromIterable(ids).concatMap(repositories::item);
    }
    private BigDecimal total(List<Item> items) { return items.stream().map(Item::price).reduce(BigDecimal.ZERO, BigDecimal::add); }
}
