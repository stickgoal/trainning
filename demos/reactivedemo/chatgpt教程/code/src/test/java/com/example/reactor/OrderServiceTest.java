package com.example.reactor;
import com.example.reactor.infra.DemoRepositories;
import com.example.reactor.service.OrderService;
import com.example.reactor.service.OrderNotFoundException;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;
class OrderServiceTest {
    private final OrderService service = new OrderService(new DemoRepositories());
    @Test void aggregatesOrderAndItems() {
        StepVerifier.create(service.findView("1001"))
            .assertNext(view -> {
                org.junit.jupiter.api.Assertions.assertEquals("u-7", view.user().id());
                org.junit.jupiter.api.Assertions.assertEquals(2, view.items().size());
                org.junit.jupiter.api.Assertions.assertEquals(new java.math.BigDecimal("217.00"), view.total());
            }).verifyComplete();
    }
    @Test void missingOrderIsAnError() {
        StepVerifier.create(service.findView("missing"))
            .expectError(OrderNotFoundException.class).verify();
    }
}
