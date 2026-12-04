package com.example.biddingservice.tool;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 投标记录的存储与查询。
 *
 * <p>课程用内存表模拟业务库：服务重启即清空，和主工程原先的 submit_bid 语义一致。
 * 换成数据库时只需替换本类，MCP 工具方法不用动。
 */
@Component
public class BidRecordStore {

    private final Map<String, BidRecord> records = new ConcurrentHashMap<>();

    /**
     * 新增一条投标记录。公告编号与项目名必填，其余可为空。
     *
     * @return 校验失败时返回错误原因；成功返回 null
     */
    public String add(String tenderId, String projectName, String note, String submitter, LocalDateTime now) {
        if (tenderId == null || tenderId.isBlank()) {
            return "缺少公告编号。";
        }
        if (projectName == null || projectName.isBlank()) {
            return "缺少项目名称。";
        }
        String id = UUID.randomUUID().toString();
        records.put(
                id,
                new BidRecord(
                        id,
                        tenderId.trim(),
                        projectName.trim(),
                        note == null || note.isBlank() ? "无" : note.trim(),
                        submitter == null || submitter.isBlank() ? "未署名" : submitter.trim(),
                        now));
        return null;
    }

    /** 查询本周（周一 00:00 至给定时刻）的记录，按提交时间升序。 */
    public List<BidRecord> weekly(LocalDateTime now) {
        LocalDateTime mondayStart = now.toLocalDate().with(DayOfWeek.MONDAY).atStartOfDay();
        return records.values().stream()
                .filter(r -> !r.submittedAt().isBefore(mondayStart) && !r.submittedAt().isAfter(now))
                .sorted(Comparator.comparing(BidRecord::submittedAt))
                .toList();
    }

    /** 供测试与运维检查当前内存表大小。 */
    public int size() {
        return records.size();
    }
}
