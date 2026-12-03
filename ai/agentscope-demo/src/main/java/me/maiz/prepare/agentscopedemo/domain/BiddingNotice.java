package me.maiz.prepare.agentscopedemo.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@TableName(value = "bidding_notice", autoResultMap = true)
public class BiddingNotice {

    private static final DateTimeFormatter[] TIME_PATTERNS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd")
    };

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 项目编号，如 GC-GCG261055X。 */
    private String noticeId = "";

    /** 项目名称。 */
    private String title = "";

    /** 采购方式：公开招标 / 竞争性磋商 / 竞争性谈判 / 询价 / 单一来源 / 框架协议。 */
    private String method = "";

    /** 预算金额（元）。 */
    private double budget;

    /** 最高限价（元），可能为 null。 */
    private Double ceilingPrice;

    /** 地域，如"陕西"。 */
    private String region = "";

    /** 采购人。 */
    private String purchaser = "";

    /** 特定资格要求原文，逐条保留。 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    @Setter(AccessLevel.NONE)
    private List<String> requirements = new ArrayList<>();

    /** 是否接受联合体投标。 */
    private boolean acceptsConsortium;

    /** 投标截止时间。 */
    private String bidDeadline = "";

    /** 获取采购文件截止时间。 */
    private String documentDeadline = "";

    /** 合同履行期限（天）。 */
    private int contractDurationDays;

    /** 公告原文链接——每个结论都必须能回溯到这里。 */
    private String sourceUrl = "";

    /**
     * 自定义 setter，保证 requirements 永远不为 null。
     *
     * <p>MyBatis-Plus 通过 JacksonTypeHandler 反序列化 JSON 列时可能传 null，
     * 如果直接赋值会让 {@link #requirements} 变成 null，下游 {@code isEmpty()} 就 NPE。
     * 所以禁用 Lombok 的 setter 自己写一个 null-safe 的版本。
     */
    public void setRequirements(List<String> requirements) {
        this.requirements = requirements == null ? new ArrayList<>() : requirements;
    }

    public LocalDateTime deadlineDateTime() {
        return parseDateTime(bidDeadline);
    }

    public Long daysRemaining(LocalDateTime now) {
        LocalDateTime deadline = deadlineDateTime();
        if (deadline == null) {
            return null;
        }
        return java.time.Duration.between(now, deadline).toDays();
    }

    private static LocalDateTime parseDateTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        for (DateTimeFormatter pattern : TIME_PATTERNS) {
            try {
                return LocalDateTime.parse(trimmed, pattern);
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}