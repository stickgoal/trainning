package com.example.reactor.service;
public class OrderNotFoundException extends RuntimeException {
    public OrderNotFoundException(String id) { super("订单不存在: " + id); }
}
