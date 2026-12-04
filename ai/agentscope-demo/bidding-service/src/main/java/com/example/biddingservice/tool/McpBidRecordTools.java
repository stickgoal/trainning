package com.example.biddingservice.tool;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 通过 MCP 暴露的两个投标记录工具，实现与 demall-ai-mcp-server 的 Mcp*Tools 同构。 */
@Component
public class McpBidRecordTools {

    private static final Logger log = LoggerFactory.getLogger(McpBidRecordTools.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static final String QUERY_TOOL = "query_weekly_bid_records";
    public static final String ADD_TOOL = "add_bid_record";

    private final BidRecordStore store;

    public McpBidRecordTools(BidRecordStore store) {
        this.store = store;
    }

    @Tool(
            name = QUERY_TOOL,
            description = "查询本周（周一 00:00 至当前时刻）新增的投标记录，返回每条记录的公告编号、项目名、提交人、提交时间和备注。")
    public String queryWeeklyBidRecords() {
        log.info("MCP 工具调用: {}", QUERY_TOOL);
        List<BidRecord> records = store.weekly(LocalDateTime.now());
        if (records.isEmpty()) {
            return "本周暂无投标记录。";
        }
        StringBuilder sb = new StringBuilder("本周投标记录（共 " + records.size() + " 条）：\n");
        for (BidRecord r : records) {
            sb.append("- ")
                    .append(r.noticeId())
                    .append(" ｜ ")
                    .append(r.projectName())
                    .append(" ｜ 提交人：")
                    .append(r.submitter())
                    .append(" ｜ 提交时间：")
                    .append(r.submittedAt().format(TIME))
                    .append(" ｜ 备注：")
                    .append(r.note())
                    .append('\n');
        }
        return sb.toString().stripTrailing();
    }

    @Tool(
            name = ADD_TOOL,
            description = "新增一条投标记录。公告编号和项目名称必填；提交人与备注可为空。这是写操作，调用前须得到用户确认。")
    public String addBidRecord(
            @ToolParam(description = "招标公告编号，如 T-2026-001") String noticeId,
            @ToolParam(description = "项目名称") String projectName,
            @ToolParam(description = "提交人姓名，可为空；不填记为未署名", required = false) String submitter,
            @ToolParam(description = "备注，如拟投入的项目经理，可为空", required = false) String note) {
        log.info("MCP 工具调用: {}, tender_id={}, project_name={}", ADD_TOOL, noticeId, projectName);
        String error = store.add(noticeId, projectName, note, submitter, LocalDateTime.now());
        if (error != null) {
            return "新增投标记录失败：" + error;
        }
        return "已新增投标记录："
                + noticeId.trim()
                + " ｜ "
                + projectName.trim()
                + " ｜ 提交人："
                + (submitter == null || submitter.isBlank() ? "未署名" : submitter.trim());
    }
}
