package com.demo.saa.service;

import com.demo.saa.domain.Order;
import com.demo.saa.domain.OrderStatus;
import com.demo.saa.domain.Refund;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 退款业务服务：包含真实的业务规则校验，体现「Agent 工具背后是真实业务系统」。
 *
 * <p>业务规则：
 * <ol>
 *     <li>订单必须存在；</li>
 *     <li>订单状态必须为 已付款/已发货/已签收（待付款、已取消、退款中的订单不可重复申请）；</li>
 *     <li>已签收订单申请「7天无理由」退款时，签收时间不得超过 7 天；</li>
 *     <li>退款金额超过 5000 元需转人工审核（状态为审核中并备注）；</li>
 *     <li>5000 元以内自动退款（即时到账，模拟）。</li>
 * </ol>
 */
@Service
public class RefundService {

    /** 自动退款金额上限，超过则转人工审核 */
    private static final BigDecimal AUTO_REFUND_LIMIT = new BigDecimal("5000.00");

    /** 7 天无理由退货期限（小时） */
    private static final long NO_REASON_RETURN_HOURS = 7 * 24L;

    private final MockDataService mockDataService;

    private final Map<String, Refund> refunds = new ConcurrentHashMap<>();
    private final AtomicLong refundSeq = new AtomicLong(1000);

    public RefundService(MockDataService mockDataService) {
        this.mockDataService = mockDataService;
    }

    /**
     * 申请退款。
     *
     * @param orderNo 订单号
     * @param reason  退款原因
     * @param noReasonReturn 是否为「7天无理由」类型退货（会影响时效校验）
     * @return 退款单；若业务规则不通过则抛出 {@link IllegalArgumentException}
     */
    public Refund applyRefund(String orderNo, String reason, boolean noReasonReturn) {
        Order order = mockDataService.findOrder(orderNo)
                .orElseThrow(() -> new IllegalArgumentException("未查询到订单 " + orderNo + "，请确认订单号是否正确"));

        if (!order.getStatus().refundable()) {
            throw new IllegalArgumentException("订单当前状态为「" + order.getStatus().getLabel()
                    + "」，不支持申请退款。如有疑问请联系人工客服");
        }

        Optional<Refund> existing = refunds.values().stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo())
                        && r.getStatus() == Refund.Status.REVIEWING)
                .findFirst();
        if (existing.isPresent()) {
            throw new IllegalArgumentException("该订单已有一笔进行中的退款申请（退款单号 " + existing.get().getRefundNo()
                    + "），请勿重复提交");
        }

        if (noReasonReturn && order.getDeliverTime() != null) {
            LocalDateTime deadline = order.getDeliverTime().plusHours(NO_REASON_RETURN_HOURS);
            if (LocalDateTime.now().isAfter(deadline)) {
                throw new IllegalArgumentException("该订单已于 " + order.getDeliverTime().toLocalDate()
                        + " 签收，超过 7 天无理由退货期限（截止 " + deadline.toLocalDate() + "），无法办理无理由退货");
            }
        }

        String refundNo = "RF" + refundSeq.incrementAndGet();
        Refund refund = new Refund();
        refund.setRefundNo(refundNo);
        refund.setOrderNo(order.getOrderNo());
        refund.setAmount(order.getTotalAmount());
        refund.setReason(reason);
        refund.setApplyTime(LocalDateTime.now());
        if (order.getTotalAmount().compareTo(AUTO_REFUND_LIMIT) > 0) {
            refund.setStatus(Refund.Status.REVIEWING);
            refund.setRemark("退款金额超过 " + AUTO_REFUND_LIMIT + " 元，已转人工审核，预计 1-3 个工作日完成");
        } else {
            refund.setStatus(Refund.Status.REFUNDED);
            refund.setRemark("自动退款已完成，款项将原路退回，预计 1-3 个工作日到账");
        }
        refunds.put(refundNo, refund);

        // 同步更新订单状态，模拟业务流程
        order.setStatus(Refund.Status.REVIEWING == refund.getStatus() ? OrderStatus.REFUNDING : OrderStatus.REFUNDED);
        return refund;
    }

    /**
     * 查询退款进度。
     */
    public Optional<Refund> findRefund(String refundNo) {
        return Optional.ofNullable(refunds.get(refundNo == null ? "" : refundNo.trim().toUpperCase()));
    }

    /**
     * 查询某订单的退款单。
     */
    public Optional<Refund> findRefundByOrder(String orderNo) {
        return refunds.values().stream()
                .filter(r -> r.getOrderNo().equalsIgnoreCase(orderNo.trim()))
                .max(java.util.Comparator.comparing(Refund::getApplyTime));
    }
}
