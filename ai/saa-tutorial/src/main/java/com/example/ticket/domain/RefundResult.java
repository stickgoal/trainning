package com.example.ticket.domain;

import java.math.BigDecimal;

/**
 * 退款结果。
 *
 * @param orderNo 订单号
 * @param amount  退款金额
 * @param result  处理结果：SUCCESS / NEED_APPROVAL
 * @param message 说明
 */
public record RefundResult(
        String orderNo,
        BigDecimal amount,
        String result,
        String message
) {
    public boolean needApproval() {
        return "NEED_APPROVAL".equals(result);
    }
}