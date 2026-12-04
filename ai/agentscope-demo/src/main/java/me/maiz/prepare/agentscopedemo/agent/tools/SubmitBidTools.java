package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

//@Component  换用MCP版本
@Slf4j
public class SubmitBidTools {


    /** 课程用内存表模拟"已提交"记录。 */
    private final Map<String, String> submitted = new ConcurrentHashMap<>();

    @Tool(
            name = "submit_bid",
            description = "提交某条招标公告的投标意向。这是写操作，会产生业务后果，调用前必须得到用户确认。",
            readOnly = false,
            concurrencySafe = false)
    public String submitBid(
            @ToolParam(name = "tender_id", description = "公告编号，如 T-2026-001") String tenderId,
            @ToolParam(name = "note", description = "备注，如拟投入的项目经理姓名") String note) {
        if (tenderId == null || tenderId.isBlank()) {
            return "提交失败：缺少公告编号。";
        }
        String record = "提交时间 " + LocalDateTime.now() + "，备注：" + (note == null ? "无" : note);
        submitted.put(tenderId, record);
        log.info("[bid] 已提交投标意向 tender={} note={}", tenderId, note);
        return "已提交 " + tenderId + " 的投标意向（" + record + "）。";
    }


}
