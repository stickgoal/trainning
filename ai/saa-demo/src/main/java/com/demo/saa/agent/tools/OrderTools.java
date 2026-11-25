package com.demo.saa.agent.tools;

import com.demo.saa.domain.Order;
import com.demo.saa.domain.OrderItem;
import com.demo.saa.service.MockDataService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

/**
 * 订单查询工具：Agent 通过这些工具访问「订单中心」的真实数据。
 */
@Component
public class OrderTools {

    private final MockDataService mockDataService;

    public OrderTools(MockDataService mockDataService) {
        this.mockDataService = mockDataService;
    }

    @Tool(description = "根据订单号查询订单详情，包括订单状态、下单/支付/发货时间、商品清单、收货地址、订单金额。")
    public String queryOrderByOrderNo(@ToolParam(description = "订单号，例如 SO20261015001") String orderNo) {
        return mockDataService.findOrder(orderNo)
                .map(this::format)
                .orElse("未查询到订单 " + orderNo + "，请确认订单号是否正确");
    }

    @Tool(description = "查询某个用户的全部历史订单列表（按创建时间倒序），返回订单号、状态、金额概要。")
    public String listUserOrders(@ToolParam(description = "用户ID，例如 U1001") String userId) {
        var orders = mockDataService.findOrdersByUser(userId);
        if (orders.isEmpty()) {
            return "用户 " + userId + " 暂无订单";
        }
        return "用户 " + userId + " 共 " + orders.size() + " 笔订单：\n" + orders.stream()
                .map(o -> String.format("- 订单号 %s | 状态：%s | 金额：¥%s | 下单时间：%s",
                        o.getOrderNo(), o.getStatus().getLabel(), o.getTotalAmount(), o.getCreateTime()))
                .collect(Collectors.joining("\n"));
    }

    @Tool(description = "仅查询订单当前所处的状态（待付款/已付款待发货/已发货/已签收/已完成/已取消/退款中/已退款）。")
    public String getOrderStatus(@ToolParam(description = "订单号，例如 SO20261015001") String orderNo) {
        return mockDataService.findOrder(orderNo)
                .map(o -> "订单 " + o.getOrderNo() + " 当前状态：" + o.getStatus().getLabel()
                        + "（创建时间 " + o.getCreateTime() + "）")
                .orElse("未查询到订单 " + orderNo);
    }

    private String format(Order order) {
        String items = order.getItems().stream()
                .map(i -> String.format("  - %s ×%d，单价 ¥%s，小计 ¥%s",
                        i.productName(), i.quantity(), i.price(), i.subtotal()))
                .collect(Collectors.joining("\n"));
        return String.format("""
                        订单详情：
                        - 订单号：%s
                        - 状态：%s
                        - 订单金额：¥%s
                        - 下单时间：%s
                        - 支付时间：%s
                        - 发货时间：%s
                        - 签收时间：%s
                        - 运单号：%s
                        - 收货地址：%s
                        - 商品清单：
                        %s""",
                order.getOrderNo(), order.getStatus().getLabel(), order.getTotalAmount(),
                order.getCreateTime(), order.getPayTime(), order.getShipTime(), order.getDeliverTime(),
                order.getLogisticsNo() == null ? "未发货，暂无运单号" : order.getLogisticsNo(),
                order.getAddress(), items);
    }
}
