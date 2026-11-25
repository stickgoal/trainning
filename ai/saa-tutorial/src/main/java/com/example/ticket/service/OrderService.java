package com.example.ticket.service;

import com.example.ticket.domain.Logistics;
import com.example.ticket.domain.Order;
import com.example.ticket.domain.RefundResult;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 售后业务服务。
 *
 * 这是被MCP Server 暴露的「业务侧」代码——它本身不含任何 AI 逻辑，
 * 就是普通的服务层方法。改成暴露成 MCP 工具后，AI Agent 才能远程调用它。
 *
 * 为了让示例可独立运行，这里用内存 Map 模拟数据库。
 */
@Service
public class OrderService {

    /** 演示数据：小额 99 元，大额 3000 元，用于触发不同的退款策略。 */
    private final Map<String, Order> orders = new LinkedHashMap<>();

    /** 退款审批阈值：超过此金额需人工审批。 */
    public static final BigDecimal APPROVAL_THRESHOLD = new BigDecimal("1000");

    public OrderService() {
        orders.put("SO20241001001", new Order("SO20241001001", "C001",
                new BigDecimal("99.00"), "DELIVERED",
                LocalDateTime.of(2024, 10, 1, 10, 30)));
        orders.put("SO20241001002", new Order("SO20241001002", "C002",
                new BigDecimal("3000.00"), "SHIPPED",
                LocalDateTime.of(2024, 10, 2, 14, 20)));
    }

    public Order queryOrder(String orderNo) {
        return orders.get(orderNo);
    }

    public Logistics queryLogistics(String orderNo) {
        Order order = orders.get(orderNo);
        if (order == null) {
            return null;
        }
        String carrier = "SHIPPED".equals(order.status()) ? "顺丰速运" : "京东物流";
        return new Logistics(orderNo, carrier,
                "SHIPPED".equals(order.status())
                        ? "运输中，已到达上海转运中心"
                        : "已签收，签收人本人",
                order.amount());
    }

    /**
     * 申请退款。这里是「业务规则」所在：金额超过阈值时返回 NEED_APPROVAL，
     * 后续教程中该分支会接上人机协同（HITL）人工审批节点。
     */
    public RefundResult applyRefund(String orderNo, BigDecimal amount, String reason) {
        Order order = orders.get(orderNo);
        if (order == null) {
            return new RefundResult(orderNo, amount, "FAILED", "订单不存在");
        }
        if (amount.compareTo(order.amount()) > 0) {
            return new RefundResult(orderNo, amount, "FAILED",
                    "退款金额超过订单金额 " + order.amount());
        }
        if (amount.compareTo(APPROVAL_THRESHOLD) > 0) {
            return new RefundResult(orderNo, amount, "NEED_APPROVAL",
                    "退款金额 " + amount + " 超过审批阈值 " + APPROVAL_THRESHOLD + "，需人工审批。原因：" + reason);
        }
        return new RefundResult(orderNo, amount, "SUCCESS", "退款成功：" + amount);
    }
}