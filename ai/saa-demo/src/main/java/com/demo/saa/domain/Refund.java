package com.demo.saa.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款单（模拟数据）。
 */
public class Refund {

    public enum Status {
        /** 审核中 */
        REVIEWING("审核中"),
        /** 已退款 */
        REFUNDED("已退款"),
        /** 已驳回 */
        REJECTED("已驳回");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private String refundNo;
    private String orderNo;
    private BigDecimal amount;
    private String reason;
    private Status status;
    private LocalDateTime applyTime;
    private String remark;

    public String getRefundNo() {
        return refundNo;
    }

    public void setRefundNo(String refundNo) {
        this.refundNo = refundNo;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public LocalDateTime getApplyTime() {
        return applyTime;
    }

    public void setApplyTime(LocalDateTime applyTime) {
        this.applyTime = applyTime;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
