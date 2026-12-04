package com.example.biddingservice.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class BidRecordStoreTest {

    private final BidRecordStore store = new BidRecordStore();

    @Test
    void rejectsMissingnoticeIdOrProjectName() {
        assertEquals("缺少公告编号。", store.add(" ", "项目", "备注", "张三", LocalDateTime.now()));
        assertEquals("缺少项目名称。", store.add("T-2026-001", null, "备注", "张三", LocalDateTime.now()));
        assertEquals(0, store.size());
    }

    @Test
    void appliesDefaultsForOptionalFields() {
        LocalDateTime now = LocalDateTime.now();
        assertEquals(null, store.add("T-2026-001", "  杭州市政道路  ", null, "  ", now));

        List<BidRecord> records = store.weekly(now);
        assertEquals(1, records.size());
        assertEquals("T-2026-001", records.get(0).noticeId());
        assertEquals("杭州市政道路", records.get(0).projectName());
        assertEquals("无", records.get(0).note());
        assertEquals("未署名", records.get(0).submitter());
        assertNotNull(records.get(0).id());
    }

    @Test
    void weeklyQueryOnlyReturnsRecordsFromMondayOnwards() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 10, 0);
        LocalDateTime lastSunday = LocalDateTime.of(2026, 11, 29, 23, 59);
        LocalDateTime mondayMorning = LocalDateTime.of(2026, 11, 30, 8, 30);
        LocalDateTime future = LocalDateTime.of(2026, 12, 5, 9, 0);

        store.add("T-OLD", "上周项目", "", "张三", lastSunday);
        store.add("T-NEW", "本周项目", "", "李四", mondayMorning);
        store.add("T-FUTURE", "未来项目", "", "王五", future);

        List<BidRecord> records = store.weekly(now);
        assertEquals(1, records.size());
        assertEquals("T-NEW", records.get(0).noticeId());
        assertTrue(store.weekly(mondayMorning).stream().anyMatch(r -> r.noticeId().equals("T-NEW")));
    }

    @Test
    void weeklyQueryIncludesMondayMidnightAndSortsByTime() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 10, 0);
        store.add("T-LATE", "晚提交", "", "张三", now.minusHours(1));
        store.add("T-EARLY", "周一零点", "", "李四", LocalDateTime.of(2026, 11, 30, 0, 0));

        List<BidRecord> records = store.weekly(now);
        assertEquals(2, records.size());
        assertEquals("T-EARLY", records.get(0).noticeId());
        assertEquals("T-LATE", records.get(1).noticeId());
    }
}
