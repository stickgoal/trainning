package com.example.biddingservice.tool;

import java.time.LocalDateTime;

/** 一条投标记录：MCP 新增工具写入的数据，查询工具读出的也是它。 */
public record BidRecord(
        String id,
        String noticeId,
        String projectName,
        String note,
        String submitter,
        LocalDateTime submittedAt) {}
