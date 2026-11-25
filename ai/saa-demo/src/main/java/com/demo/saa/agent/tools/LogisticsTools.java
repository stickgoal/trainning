package com.demo.saa.agent.tools;

import com.demo.saa.domain.LogisticsTrace;
import com.demo.saa.domain.Order;
import com.demo.saa.service.MockDataService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 物流查询工具。
 */
@Component
public class LogisticsTools {

    private final MockDataService mockDataService;

    public LogisticsTools(MockDataService mockDataService) {
        this.mockDataService = mockDataService;
    }

    @Tool(description = "根据订单号查询物流轨迹，返回承运公司、运单号以及按时间倒序的完整物流节点。")
    public String trackLogistics(@ToolParam(description = "订单号，例如 SO20261015001") String orderNo) {
        Optional<Order> orderOpt = mockDataService.findOrder(orderNo);
        if (orderOpt.isEmpty()) {
            return "未查询到订单 " + orderNo + "，请确认订单号是否正确";
        }
        Order order = orderOpt.get();
        if (order.getLogisticsNo() == null) {
            return "订单 " + orderNo + " 尚未发货（当前状态：" + order.getStatus().getLabel() + "），暂无物流信息";
        }
        Optional<LogisticsTrace> traceOpt = mockDataService.findLogistics(orderNo);
        if (traceOpt.isEmpty()) {
            return "订单 " + orderNo + " 已发货，运单号 " + order.getLogisticsNo() + "，但暂无轨迹数据";
        }
        LogisticsTrace trace = traceOpt.get();
        String nodes = trace.getTraces().stream()
                .sorted((a, b) -> b.time().compareTo(a.time()))
                .map(n -> String.format("  - %s %s：%s", n.time(), n.location(), n.description()))
                .collect(Collectors.joining("\n"));
        return String.format("""
                        物流信息：
                        - 订单号：%s
                        - 运单号：%s
                        - 承运公司：%s
                        - 最新状态：%s
                        - 物流轨迹（由新到旧）：
                        %s""",
                orderNo, trace.getLogisticsNo(), trace.getCompany(),
                trace.getTraces().get(trace.getTraces().size() - 1).description(), nodes);
    }

    @Tool(description = "根据订单号估算预计送达时间，仅对已发货订单有效。")
    public String estimateDeliveryTime(@ToolParam(description = "订单号，例如 SO20261015001") String orderNo) {
        return mockDataService.findOrder(orderNo)
                .map(order -> {
                    if (order.getShipTime() == null) {
                        return "订单 " + orderNo + " 尚未发货，发货后 1-3 天送达（预计 "
                                + java.time.LocalDate.now().plusDays(3) + " 前后）";
                    }
                    return "订单 " + orderNo + " 已于 " + order.getShipTime().toLocalDate() + " 发货，"
                            + "预计 " + order.getShipTime().toLocalDate().plusDays(2) + " 前后送达";
                })
                .orElse("未查询到订单 " + orderNo);
    }
}
