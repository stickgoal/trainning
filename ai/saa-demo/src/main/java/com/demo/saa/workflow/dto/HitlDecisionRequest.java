package com.demo.saa.workflow.dto;

/**
 * Human-in-the-Loop 人工决策请求。
 *
 * @param threadId 启动时返回的线程 ID
 * @param approved 是否同意退款
 * @param comment  审批意见（可选）
 */
public record HitlDecisionRequest(

        String threadId,

        boolean approved,

        String comment) {
}
