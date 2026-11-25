package com.demo.saa.service;

import com.demo.saa.domain.Order;
import com.demo.saa.domain.OrderStatus;
import com.demo.saa.domain.Refund;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模拟数据与退款业务规则的单元测试（不依赖大模型，随时可跑）。
 */
class MockDataServiceTest {

    private final MockDataService mockDataService = new MockDataService();
    private final RefundService refundService = new RefundService(mockDataService);

    MockDataServiceTest() {
        mockDataService.init();
    }

    @Test
    void findOrder_shouldNormalizeCase() {
        Optional<Order> order = mockDataService.findOrder("so20261015001");
        assertTrue(order.isPresent());
        assertEquals(OrderStatus.SHIPPED, order.get().getStatus());
    }

    @Test
    void findOrder_shouldReturnEmptyForUnknown() {
        assertTrue(mockDataService.findOrder("SO_NOT_EXIST").isEmpty());
    }

    @Test
    void listUserOrders_shouldReturnAllForUser() {
        assertEquals(2, mockDataService.findOrdersByUser("U1001").size());
        assertEquals(2, mockDataService.findOrdersByUser("U1002").size());
    }

    @Test
    void searchProducts_shouldMatchKeyword() {
        assertFalse(mockDataService.searchProducts("耳机").isEmpty());
        assertFalse(mockDataService.searchProducts("数码").isEmpty());
        assertTrue(mockDataService.searchProducts("不存在的商品").isEmpty());
    }

    @Test
    void applyRefund_shouldRejectUnpaidOrder() {
        // 订单 SO20261015004 为待付款状态
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> refundService.applyRefund("SO20261015004", "不想要了", true));
        assertTrue(ex.getMessage().contains("待付款"));
    }

    @Test
    void applyRefund_shouldAutoRefundSmallAmount() {
        // 订单 SO20261015003：459 元，低于 5000 元自动退款
        Refund refund = refundService.applyRefund("SO20261015003", "尺码不合适", false);
        assertEquals(Refund.Status.REFUNDED, refund.getStatus());
        assertEquals("459.00", refund.getAmount().toPlainString());
        // 订单状态应同步为已退款
        assertEquals(OrderStatus.REFUNDED,
                mockDataService.findOrder("SO20261015003").orElseThrow().getStatus());
    }

    @Test
    void applyRefund_shouldSendLargeAmountToReview() {
        // 订单 SO20261015002：5499 元，超过 5000 元转人工审核
        Refund refund = refundService.applyRefund("SO20261015002", "屏幕有亮点", false);
        assertEquals(Refund.Status.REVIEWING, refund.getStatus());
        assertTrue(refund.getRemark().contains("人工审核"));
    }

    @Test
    void applyRefund_shouldRejectDuplicateForRefundedOrder() {
        refundService.applyRefund("SO20261015003", "尺码不合适", false);
        // 已退款订单不可再次申请
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> refundService.applyRefund("SO20261015003", "又想要了", false));
        assertTrue(ex.getMessage().contains("不支持申请退款"));
    }

    @Test
    void applyRefund_shouldRejectExpiredNoReasonReturn() {
        // 订单 SO20261015002 签收于 16 天前，超过 7 天无理由期限
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> refundService.applyRefund("SO20261015002", "7天无理由", true));
        assertTrue(ex.getMessage().contains("7 天无理由"));
    }
}
