package com.demo.saa.domain;

/**
 * 订单状态。
 */
public enum OrderStatus {

    /** 待付款 */
    PENDING_PAYMENT("待付款"),
    /** 已付款，待发货 */
    PAID("已付款，待发货"),
    /** 已发货 */
    SHIPPED("已发货"),
    /** 已签收 */
    DELIVERED("已签收"),
    /** 交易完成 */
    COMPLETED("已完成"),
    /** 已取消 */
    CANCELLED("已取消"),
    /** 退款中 */
    REFUNDING("退款中"),
    /** 已退款 */
    REFUNDED("已退款");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** 是否处于可申请退款的状态（业务规则）。 */
    public boolean refundable() {
        return this == PAID || this == SHIPPED || this == DELIVERED;
    }
}
