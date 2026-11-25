package com.demo.saa.domain;

import java.math.BigDecimal;

/**
 * 订单商品条目。
 */
public record OrderItem(String productId, String productName, int quantity, BigDecimal price) {

    public BigDecimal subtotal() {
        return price.multiply(BigDecimal.valueOf(quantity));
    }
}
