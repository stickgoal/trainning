package com.demo.saa.agent.tools;

import com.demo.saa.domain.Refund;
import com.demo.saa.service.RefundService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 退款工具：Agent 调用这些工具操作真实的退款业务流程（含业务规则校验）。
 */
@Component
public class RefundTools {

    private final RefundService refundService;

    public RefundTools(RefundService refundService) {
        this.refundService = refundService;
    }

    @Tool(description = """
            为用户订单申请退款。会执行完整的业务规则校验：订单状态是否可退、是否已有进行中的退款、\
            7天无理由退货是否超期、金额是否超过自动退款限额。调用成功返回退款单号与处理结果，\
            校验失败会返回具体的失败原因（请将原因如实转告用户）。""")
    public String applyRefund(
            @ToolParam(description = "订单号，例如 SO20261015001") String orderNo,
            @ToolParam(description = "退款原因，例如：商品质量问题、7天无理由退货、尺码不合适") String reason,
            @ToolParam(description = "是否为7天无理由退货：true=是，false=否") boolean noReasonReturn) {
        try {
            Refund refund = refundService.applyRefund(orderNo, reason, noReasonReturn);
            return String.format("""
                            退款申请已提交：
                            - 退款单号：%s
                            - 订单号：%s
                            - 退款金额：¥%s
                            - 退款原因：%s
                            - 处理状态：%s
                            - 处理说明：%s""",
                    refund.getRefundNo(), refund.getOrderNo(), refund.getAmount(),
                    refund.getReason(), refund.getStatus().getLabel(), refund.getRemark());
        } catch (IllegalArgumentException e) {
            return "退款申请失败：" + e.getMessage();
        }
    }

    @Tool(description = "根据退款单号查询退款进度（审核中/已退款/已驳回）与到账说明。")
    public String queryRefundProgress(@ToolParam(description = "退款单号，例如 RF1001") String refundNo) {
        return refundService.findRefund(refundNo)
                .map(r -> String.format("退款单 %s：状态「%s」，退款金额 ¥%s，申请时间 %s，说明：%s",
                        r.getRefundNo(), r.getStatus().getLabel(), r.getAmount(), r.getApplyTime(), r.getRemark()))
                .orElse("未查询到退款单 " + refundNo + "，请确认退款单号是否正确");
    }

    @Tool(description = "根据订单号查询该订单关联的退款单（适用于用户只记得订单号的场景）。")
    public String queryRefundByOrder(@ToolParam(description = "订单号，例如 SO20261015001") String orderNo) {
        return refundService.findRefundByOrder(orderNo)
                .map(r -> String.format("订单 %s 关联的退款单 %s：状态「%s」，退款金额 ¥%s，申请时间 %s，说明：%s",
                        orderNo, r.getRefundNo(), r.getStatus().getLabel(), r.getAmount(), r.getApplyTime(), r.getRemark()))
                .orElse("订单 " + orderNo + " 暂无退款记录");
    }
}
