package com.example.reactor.infra;
import com.example.reactor.domain.*;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
@Component
public class DemoRepositories {
    private final Map<String, Order> orders = Map.of("1001", new Order("1001", "u-7", java.util.List.of("p-1", "p-2")));
    public Mono<Order> order(String id) { return Mono.justOrEmpty(orders.get(id)); }
    public Mono<User> user(String id) { return Mono.just(new User(id, "林同学")); }
    public Mono<Item> item(String id) {
        if (id.equals("p-1")) return Mono.just(new Item(id, "响应式编程指南", new BigDecimal("89.00")));
        if (id.equals("p-2")) return Mono.just(new Item(id, "Java 高级实战", new BigDecimal("128.00")));
        return Mono.empty();
    }
}
