package com.example.reactor.api;
import com.example.reactor.domain.OrderView;
import com.example.reactor.service.OrderService;
import com.example.reactor.service.OrderNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderService service;
    public OrderController(OrderService service) { this.service = service; }
    @GetMapping("/{id}") public Mono<OrderView> get(@PathVariable String id) { return service.findView(id); }
    @ExceptionHandler(OrderNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Mono<String> notFound(OrderNotFoundException ex) { return Mono.just(ex.getMessage()); }
}
