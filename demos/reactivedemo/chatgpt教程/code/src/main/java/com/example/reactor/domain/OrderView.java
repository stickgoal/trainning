package com.example.reactor.domain;
import java.math.BigDecimal;
import java.util.List;
public record OrderView(Order order, User user, List<Item> items, BigDecimal total) { public OrderView { items = List.copyOf(items); } }
