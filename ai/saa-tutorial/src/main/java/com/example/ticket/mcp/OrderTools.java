package com.example.ticket.mcp;

import com.example.ticket.domain.Logistics;
import com.example.ticket.domain.Order;
import com.example.ticket.domain.RefundResult;
import com.example.ticket.service.OrderService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 售后业务工具集。
 *
 * 关键点：MCP Server 与业务代码的边界就在这个类。
 * - 业务逻辑在 {@link OrderService}，是普通 Java 代码；
 * - 本类只负责把业务方法「声明」为工具，用 {@code @Tool} + {@code @ToolParam}。
 *
 * description 必须写清楚，否则模型无法判断何时调用该工具——
 * 它是模型唯一能看到的「说明书」。
 */
@Component
public class OrderTools {

    private final OrderService orderService;

    public OrderTools(OrderService orderService) {
        this.orderService = orderService;
    }

    @Tool(description = "根据订单号查询订单详情，包括客户、金额和订单状态。当用户询问订单信息、订单金额或订单状态时使用。")
    public Order queryOrder(
            @ToolParam(description = "订单号，形如 SO20241001001") String orderNo) {
        return orderService.queryOrder(orderNo);
    }

    @Tool(description = "根据订单号查询物流轨迹和承运商。当用户询问快递、物流、发货、签收进度时使用。")
    public Logistics queryLogistics(
            @ToolParam(description = "订单号，形如 SO20241001001") String orderNo) {
        return orderService.queryLogistics(orderNo);
    }

    @Tool(description = "对指定订单申请退款。注意：退款金额超过 1000 元时不会直接成功，而是返回需要人工审批的结果。只有在用户明确要求退款，且已经查询过订单金额之后，才调用此工具。")
    public RefundResult applyRefund(
            @ToolParam(description = "要退款的订单号") String orderNo,
            @ToolParam(description = "退款金额，必须是数字，例如 99.00") BigDecimal amount,
            @ToolParam(description = "退款原因，例如「商品与描述不符」") String reason) {
        return orderService.applyRefund(orderNo, amount, reason);
    }
}