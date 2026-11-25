package com.example.ticket.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单。
 *
 * @param orderNo     订单号
 * @param customerId  客户 id
 * @param amount      订单金额
 * @param status      订单状态：PAID / SHIPPED / DELIVERED / REFUNDED
 * @param createTime  下单时间
 */
public record Order(
        String orderNo,
        String customerId,
        BigDecimal amount,
        String status,
        LocalDateTime createTime
) {
}