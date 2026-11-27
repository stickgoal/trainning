package me.maiz.prepare.agentscopeflow.domain;

import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Data
public class BiddingNotice{

    private static final DateTimeFormatter[] TIME_PATTERNS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd")
    };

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
     * 解析投标截止时间。
     *
     * <p>教学要点：解析失败返回 {@code null}（表示"未知"），
     * 而不是返回一个默认值。因为在投标场景里，"时间未知"绝不能被当成"时间充裕"。
     */
    public LocalDateTime deadlineDateTime() {
        return parseDateTime(bidDeadline);
    }

    /**
     * 距投标截止还有几天。
     *
     * @return 天数；截止时间无法解析时返回 {@code null}（未知）
     */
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
                // 继续尝试下一个格式
            }
        }
        return null;
    }

    // ---------- getter / setter（Jackson 需要） ----------

    public String getNoticeId() {
        return noticeId;
    }

    public void setNoticeId(String noticeId) {
        this.noticeId = noticeId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public double getBudget() {
        return budget;
    }

    public void setBudget(double budget) {
        this.budget = budget;
    }

    public Double getCeilingPrice() {
        return ceilingPrice;
    }

    public void setCeilingPrice(Double ceilingPrice) {
        this.ceilingPrice = ceilingPrice;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getPurchaser() {
        return purchaser;
    }

    public void setPurchaser(String purchaser) {
        this.purchaser = purchaser;
    }

    public List<String> getRequirements() {
        return requirements;
    }

    public void setRequirements(List<String> requirements) {
        this.requirements = requirements == null ? new ArrayList<>() : requirements;
    }

    public boolean isAcceptsConsortium() {
        return acceptsConsortium;
    }

    public void setAcceptsConsortium(boolean acceptsConsortium) {
        this.acceptsConsortium = acceptsConsortium;
    }

    public String getBidDeadline() {
        return bidDeadline;
    }

    public void setBidDeadline(String bidDeadline) {
        this.bidDeadline = bidDeadline;
    }

    public String getDocumentDeadline() {
        return documentDeadline;
    }

    public void setDocumentDeadline(String documentDeadline) {
        this.documentDeadline = documentDeadline;
    }

    public int getContractDurationDays() {
        return contractDurationDays;
    }

    public void setContractDurationDays(int contractDurationDays) {
        this.contractDurationDays = contractDurationDays;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }
    
}
