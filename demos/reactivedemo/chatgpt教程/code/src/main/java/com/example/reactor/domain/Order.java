package com.example.reactor.domain;
import java.util.List;
public record Order(String id, String userId, List<String> itemIds) { public Order { itemIds = List.copyOf(itemIds); } }
