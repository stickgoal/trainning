package com.example.biddingservice.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class McpBidRecordToolsTest {

    private final McpBidRecordTools tools = new McpBidRecordTools(new BidRecordStore());

    @Test
    void queryReturnsFriendlyMessageWhenNoRecords() {
        assertEquals("本周暂无投标记录。", tools.queryWeeklyBidRecords());
    }

    @Test
    void addedRecordIsVisibleInWeeklyQuery() {
        String added = tools.addBidRecord("T-2026-001", "杭州市政道路", "张三", "拟投入张工");
        assertTrue(added.contains("T-2026-001"));

        String weekly = tools.queryWeeklyBidRecords();
        assertTrue(weekly.contains("本周投标记录（共 1 条）"));
        assertTrue(weekly.contains("杭州市政道路"));
        assertTrue(weekly.contains("提交人：张三"));
        assertTrue(weekly.contains("拟投入张工"));
    }

    @Test
    void invalidInputReturnsReadableFailure() {
        assertTrue(tools.addBidRecord("", "项目", "张三", "").contains("缺少公告编号"));
        assertTrue(tools.addBidRecord("T-2026-001", "", "张三", "").contains("缺少项目名称"));
        assertEquals("本周暂无投标记录。", tools.queryWeeklyBidRecords());
    }
}
