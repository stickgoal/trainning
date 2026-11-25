package com.example.ticket.domain;

import java.math.BigDecimal;

/**
 * 物流轨迹。
 *
 * @param orderNo  订单号
 * @param carrier  承运商
 * @param status   当前状态描述
 * @param amount   订单金额（退款计算需要）
 */
public record Logistics(
        String orderNo,
        String carrier,
        String status,
        BigDecimal amount
) {
}