### 02 给 Agent 装上工具

> 本篇结束你能看到：编译通过，六个工具就绪。
>
> Agent 这时候还不会说话——别急，下一篇接上模型和接口就能看到它调工具了。

#### 一、先想清楚 Tool 是什么

大模型**只会输出文字**。它查不了数据库、写不了文件、也算不准加减乘除。

Tool 就是你写的一个普通 Java 方法，加上 `@Tool` 注解。框架会读方法签名和注解，自动生成一份「菜单」给模型看：

```text
工具名：fetch_BiddingNotice_list
说明：采集政府采购招标公告列表……只返回招标类公告，不含中标公告与终止公告
参数：region  (string, 可选)  地域过滤，如『陕西』『安徽』；留空表示不限地域
      limit   (int,    可选)  返回条数上限，默认 20，最大 50
```

模型看着菜单点菜：「我要 `fetch_BiddingNotice_list`，region 传"陕西"」。**真正跑方法的是你的 JVM**，跑完把结果塞回对话，模型再接着想。

**记住这个分工：模型负责"决定调什么、传什么参数"，你的代码负责"真正干活"。** 这个「想 → 调 → 看结果 → 再想」的循环就是 ReAct，`03` 你会在事件流里亲眼看到它转起来。

由此也能推出：**菜单写得清不清楚，直接决定模型点菜点得对不对。** 下面写工具时你会反复体会到这一点。

#### 二、数据层：4 个文件

先让工具有数据可查。四个文件各一句话：

| 文件 | 是什么 |
|---|---|
| `BiddingNotice` | 一条招标公告，对应数据库的 `bidding_notice` 表 |
| `CompanyProfile` | **我们这家公司**的资质档案：有哪些资质、覆盖哪些地区、预算上限多少。目前是写死在代码里的默认值，真实项目可以改成从数据库读 |
| `BidEvaluationResult` | 评估结果的结构：结论、得分、理由、风险 |
| `BiddingNoticeMapper` | MyBatis-Plus 的 Mapper，用来查公告表 |

```java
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
```

```java
package me.maiz.prepare.agentscopedemo.domain;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class CompanyProfile {

    private String companyName = "";

    private List<String> qualifications = new ArrayList<>();

    private List<String> regions = new ArrayList<>();

    private double maxBudget;

    private int minContractDays = 30;

    private int maxContractDays = 365;

    private int minDaysBeforeDeadline = 7;

    private boolean acceptConsortium = true;

    private List<String> preferredMethods = new ArrayList<>(List.of("公开招标", "竞争性磋商", "竞争性谈判"));

    private List<String> rejectedKeywords = new ArrayList<>();

    public static CompanyProfile defaultProfile() {
        CompanyProfile p = new CompanyProfile();
        p.setCompanyName("华东建工集团有限公司");
        p.setQualifications(new ArrayList<>(List.of(
                "市政公用工程施工总承包一级",
                "建筑工程施工总承包二级",
                "电子与智能化工程专业承包二级",
                "有效的安全生产许可证"
        )));
        p.setRegions(new ArrayList<>(List.of("浙江", "上海", "江苏", "安徽", "江西", "福建", "山东")));
        p.setMaxBudget(30_000_000.00);
        p.setMinContractDays(30);
        p.setMaxContractDays(365);
        p.setMinDaysBeforeDeadline(7);
        p.setAcceptConsortium(true);
        p.setPreferredMethods(new ArrayList<>(List.of("公开招标", "竞争性磋商", "竞争性谈判")));
        p.setRejectedKeywords(new ArrayList<>(List.of("机电工程", "医疗器械", "医疗废物")));
        return p;
    }
}
```

```java
package me.maiz.prepare.agentscopedemo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BidEvaluationResult {

    public enum Level {
        RECOMMENDED("建议投标"),
        RISKY("谨慎评估"),
        BLOCKED("不可投标");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private String noticeId;

    private String noticeTitle;

    private Level level;

    private int score;

    @Builder.Default
    private List<String> reasons = new ArrayList<>();

    @Builder.Default
    private List<String> risks = new ArrayList<>();

    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"noticeId\":\"").append(escape(noticeId)).append("\",");
        sb.append("\"noticeTitle\":\"").append(escape(noticeTitle)).append("\",");
        sb.append("\"level\":\"").append(level.name()).append("\",");
        sb.append("\"levelLabel\":\"").append(level.label()).append("\",");
        sb.append("\"score\":").append(score).append(",");
        sb.append("\"reasons\":[");
        for (int i = 0; i < reasons.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escape(reasons.get(i))).append("\"");
        }
        sb.append("],");
        sb.append("\"risks\":[");
        for (int i = 0; i < risks.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escape(risks.get(i))).append("\"");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
```

```java
package me.maiz.prepare.agentscopedemo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import me.maiz.prepare.agentscopedemo.domain.BiddingNotice;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BiddingNoticeMapper extends BaseMapper<BiddingNotice> {
}
```

> 公告数据有两个来源：数据库里那 20 条，以及 `SampleNotices`（底座里已铺好）内置的离线样例。工具代码里都处理了，你不用管切换。

#### 三、工具一：公司档案（最小示例）

先看一个最精简的，把注解的每个属性看清楚。

```java
package me.maiz.prepare.agentscopedemo.agent.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.tool.Tool;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.domain.CompanyProfile;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
@Slf4j
public class CompanyProfileTools {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Tool(
            name = "company_profile",
            description = "获取本公司的资质档案，用于判断招标公告是否匹配。返回公司名称、核心资质、覆盖地域、预算上限、回避关键词等关键信息。"
                    + "在调用 evaluate_bid_worthiness 之前，建议先调用本工具确认公司资质现状。",
            readOnly = true,
            concurrencySafe = true)
    public String getCompanyProfile() {
        CompanyProfile p = CompanyProfile.defaultProfile();

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("companyName", p.getCompanyName());
        profile.put("registeredCapital", "12000 万元");
        profile.put("registeredLocation", "杭州");
        profile.put("qualifications", p.getQualifications());
        profile.put("missingQualificationsHint", "无机电工程施工总承包资质，机电类项目基本不可投");
        profile.put("regions", p.getRegions());
        profile.put("maxBudget", p.getMaxBudget());
        profile.put("contractDaysRange", new int[]{p.getMinContractDays(), p.getMaxContractDays()});
        profile.put("minDaysBeforeDeadline", p.getMinDaysBeforeDeadline());
        profile.put("acceptConsortium", p.isAcceptConsortium());
        profile.put("preferredMethods", p.getPreferredMethods());
        profile.put("rejectedKeywords", p.getRejectedKeywords());

        try {
            String json = objectMapper.writeValueAsString(profile);
            log.info("返回公司档案：{}", p.getCompanyName());
            return json;
        } catch (Exception e) {
            log.error("序列化公司档案失败", e);
            return "{\"error\":\"序列化公司档案失败: " + e.getMessage() + "\"}";
        }
    }
}
```

四个要点，重要性不一样：

- `@Component`：交给 Spring 管，后面 `AppConfig` 才能注入它。常规操作。
- **`name`：模型看到的工具名。** 模型是按这个名字和下面的描述来决定调不调的，跟你 Java 方法叫什么没关系。起名要让人一眼看懂它是干什么的。
- **`description`：写给模型看的说明书。** 这是整个注解里最影响调用成功率的部分。注意这个例子里最后那句「在调用 `evaluate_bid_worthiness` 之前，建议先调用本工具」——这是在**教模型调用的顺序**，比在系统提示词里写更贴近现场。
- `readOnly = true, concurrencySafe = true`：声明「我不改任何数据、可以多个一起跑」。权限系统会据此自动放行，调度器据此并行执行。

#### 四、工具二三四：查公告、看详情、评估

```java
package me.maiz.prepare.agentscopedemo.agent.tools;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.domain.BiddingNotice;
import me.maiz.prepare.agentscopedemo.domain.CompanyProfile;
import me.maiz.prepare.agentscopedemo.domain.SampleNotices;
import me.maiz.prepare.agentscopedemo.dto.BidEvaluationResult;
import me.maiz.prepare.agentscopedemo.mapper.BiddingNoticeMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 政府采购公告采集工具集。
 *
 * <p>对应"课时一：核心抽象"与"课时二：Agent 循环"。
 *
 * <p>教学要点：
 * <ol>
 *   <li>{@code @Tool} 注解让普通 Java 方法变成模型可调用的工具，
 *       框架自动从方法签名与注解推导 JSON Schema；</li>
 *   <li>{@code @ToolParam} 的 description 就是模型看到的参数说明，
 *       <b>写清楚比写代码更重要</b>——它是模型调用成功率的直接决定因素；</li>
 *   <li>{@code readOnly = true} 声明该工具无副作用，权限系统会自动放行；</li>
 *   <li>{@code concurrencySafe = true} 声明该工具可并发调用，框架会并行执行。</li>
 * </ol>
 *
 * <p>数据层迁移：原 {@code SAMPLE_BiddingNoticeS} 静态 List 已抽成
 * {@link SampleNotices} 工厂，由 {@code DataInitializer} 在应用启动时灌入库，
 * 本类所有查询改走 {@link BiddingNoticeMapper}。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class BiddingNoticeTools {

    private final BiddingNoticeMapper biddingNoticeMapper;

    /**
     * 暴露示例公告，供离线演示与测试复用（测试时 DB 为空也能拿到数据）。
     */
    public static List<BiddingNotice> sampleBiddingNotices() {
        return List.copyOf(SampleNotices.build());
    }

    @Tool(
            name = "fetch_BiddingNotice_list",
            description = "采集政府采购招标公告列表。返回的公告包含项目编号、名称、采购方式、预算金额、投标截止时间等字段。"
                    + "注意：只返回招标类公告（公开招标/竞争性磋商/竞争性谈判/询价），不含中标公告与终止公告。",
            readOnly = true,
            concurrencySafe = true)
    public String fetchBiddingNoticeList(
            @ToolParam(name = "region",
                    description = "地域过滤，如『陕西』『安徽』；留空表示不限地域",
                    required = false) String region,
            @ToolParam(name = "limit",
                    description = "返回条数上限，默认 20，最大 50",
                    required = false) Integer limit) {
        log.info("查询招标公告：{},{}", region, limit);
        int max = limit == null || limit <= 0 ? 20 : Math.min(limit, 50);

        LambdaQueryWrapper<BiddingNotice> wrap = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(region)) {
            wrap.like(BiddingNotice::getRegion, region);
        }
        wrap.in(BiddingNotice::getMethod, "公开招标", "竞争性磋商", "竞争性谈判", "询价");

        List<BiddingNotice> rows = biddingNoticeMapper.selectPage(new Page<>(1, max), wrap).getRecords();

        List<String> items = new ArrayList<>();
        for (BiddingNotice n : rows) {
            items.add(String.format(
                    "{\"BiddingNoticeId\":\"%s\",\"title\":\"%s\",\"method\":\"%s\",\"budget\":%.2f,"
                            + "\"region\":\"%s\",\"purchaser\":\"%s\",\"bidDeadline\":\"%s\","
                            + "\"documentDeadline\":\"%s\",\"contractDurationDays\":%d}",
                    n.getNoticeId(), n.getTitle(), n.getMethod(), n.getBudget(),
                    n.getRegion(), n.getPurchaser(), n.getBidDeadline(),
                    n.getDocumentDeadline(), n.getContractDurationDays()));
        }

        String result = "[" + String.join(",", items) + "]";
        log.info("结果：{}", result);
        return result;
    }

    @Tool(
            name = "fetch_BiddingNotice_detail",
            description = "按项目编号获取招标公告的完整详情，包括特定资格要求原文、"
                    + "是否接受联合体、合同履行期限与公告来源链接。"
                    + "抽取资格要求时必须逐字引用本工具返回的 requirements 字段，不得改写或概括。",
            readOnly = true,
            concurrencySafe = true)
    public String fetchBiddingNoticeDetail(
            @ToolParam(name = "BiddingNoticeId",
                    description = "项目编号，如 GC-GCG261055X",
                    required = true) String BiddingNoticeId) {

        BiddingNotice n = findNotice(BiddingNoticeId);
        if (n == null) {
            return "{\"error\":\"未找到项目 " + BiddingNoticeId + "\"}";
        }

        StringBuilder reqs = new StringBuilder();
        for (String r : n.getRequirements()) {
            if (reqs.length() > 0) {
                reqs.append("；");
            }
            reqs.append(r);
        }
        return String.format(
                "{\"BiddingNoticeId\":\"%s\",\"title\":\"%s\",\"method\":\"%s\",\"budget\":%.2f,"
                        + "\"region\":\"%s\",\"purchaser\":\"%s\",\"bidDeadline\":\"%s\","
                        + "\"documentDeadline\":\"%s\",\"contractDurationDays\":%d,"
                        + "\"acceptsConsortium\":%s,\"requirements\":[%s],"
                        + "\"sourceUrl\":\"%s\",\"rawText\":\"%s\"}",
                n.getNoticeId(), n.getTitle(), n.getMethod(), n.getBudget(),
                n.getRegion(), n.getPurchaser(), n.getBidDeadline(),
                n.getDocumentDeadline(), n.getContractDurationDays(),
                n.isAcceptsConsortium(),
                "\"" + reqs.toString().replace("\"", "\\\"") + "\"",
                n.getSourceUrl(),
                n.getTitle() + "。项目编号 " + n.getNoticeId()
                        + "，预算金额 " + String.format("%.2f", n.getBudget()) + " 元。"
                        + "资格要求：" + reqs);
    }

    @Tool(
            name = "evaluate_bid_worthiness",
            description = "评估一条招标公告是否值得投标。输入公告编号，返回评估结论（建议投标/谨慎评估/不可投标）、综合得分(0-100)、"
                    + "加分理由与风险提示。评估基于公司资质档案进行确定性规则判定：硬性门槛不满足直接返回 BLOCKED 且得分为 0。"
                    + "每条理由和风险都是确定性生成的，大模型可以直接引用原文。",
            readOnly = true,
            concurrencySafe = true)
    public String evaluateBidWorthiness(
            @ToolParam(name = "noticeId",
                    description = "要评估的招标公告编号，如 GC-GCG261055X",
                    required = true) String noticeId) {

        log.info("评估公告是否值得投标：{}", noticeId);

        BiddingNotice notice = findNotice(noticeId);
        if (notice == null) {
            return "{\"error\":\"未找到项目 " + noticeId + "\"}";
        }

        CompanyProfile profile = CompanyProfile.defaultProfile();
        LocalDateTime now = LocalDateTime.now();

        List<String> reasons = new ArrayList<>();
        List<String> risks = new ArrayList<>();
        List<String> blockers = new ArrayList<>();

        checkQualifications(notice, profile, blockers, reasons, risks);

        checkBudget(notice, profile, blockers, reasons, risks);

        checkDeadline(notice, profile, now, blockers, reasons, risks);

        checkContractDuration(notice, profile, blockers, reasons, risks);

        checkRejectedKeywords(notice, profile, blockers);

        if (notice.getRequirements().isEmpty()
                || (notice.getRequirements().size() == 1
                        && notice.getRequirements().get(0).contains("无"))) {
            reasons.add("本项目无特定资格要求，资质门槛极低");
        }

        int score = computeScore(notice, profile, reasons, risks);

        BidEvaluationResult.Level level;
        if (!blockers.isEmpty()) {
            level = BidEvaluationResult.Level.BLOCKED;
            score = 0;
            risks.clear();
            risks.addAll(blockers);
        } else if (score >= 70) {
            level = BidEvaluationResult.Level.RECOMMENDED;
        } else {
            level = BidEvaluationResult.Level.RISKY;
        }

        BidEvaluationResult result = BidEvaluationResult.builder()
                .noticeId(notice.getNoticeId())
                .noticeTitle(notice.getTitle())
                .level(level)
                .score(score)
                .reasons(reasons)
                .risks(risks)
                .build();

        log.info("评估结果 notice={} level={} score={}", noticeId, level, score);
        return result.toJson();
    }

    private BiddingNotice findNotice(String noticeId) {
        if (noticeId == null || noticeId.isBlank()) {
            return null;
        }
        return biddingNoticeMapper.selectOne(new LambdaQueryWrapper<BiddingNotice>()
                .eq(BiddingNotice::getNoticeId, noticeId));
    }

    private void checkQualifications(BiddingNotice notice, CompanyProfile profile,
                                     List<String> blockers, List<String> reasons, List<String> risks) {
        List<String> reqs = notice.getRequirements();
        if (reqs == null || reqs.isEmpty()) {
            return;
        }
        if (reqs.size() == 1 && reqs.get(0).contains("无")) {
            return;
        }

        int total = reqs.size();
        int matched = 0;
        StringBuilder unmatched = new StringBuilder();

        for (String req : reqs) {
            boolean hit = false;
            for (String qual : profile.getQualifications()) {
                if (req.contains(qual) || qualCovers(qual, req)) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                matched++;
            } else {
                if (unmatched.length() > 0) unmatched.append("；");
                unmatched.append(req);
            }
        }

        if (matched == 0 && total > 0) {
            blockers.add("资质门槛未覆盖：公司现有资质均不匹配公告要求（待匹配：" + unmatched + "）");
        } else if (matched < total) {
            risks.add("部分资质未完全覆盖：已匹配 " + matched + "/" + total + " 条（待补充：" + unmatched + "）");
        } else {
            reasons.add("资质完全匹配（" + matched + "/" + total + " 条）");
        }
    }

    private static boolean qualCovers(String companyQual, String requirement) {
        String[] levels = {"一级", "二级", "三级", "特级"};
        for (String lv : levels) {
            String companyLevel = extractLevel(companyQual);
            String reqLevel = extractLevel(requirement);
            if (companyLevel != null && reqLevel != null) {
                int ci = indexOf(levels, companyLevel);
                int ri = indexOf(levels, reqLevel);
                if (ci >= 0 && ri >= 0 && ci <= ri) {
                    return requirement.contains(stripLevel(companyQual));
                }
            }
        }
        return false;
    }

    private static String extractLevel(String s) {
        String[] levels = {"特级", "一级", "二级", "三级"};
        for (String lv : levels) {
            if (s.contains(lv)) return lv;
        }
        return null;
    }

    private static String stripLevel(String s) {
        return s.replace("特级", "").replace("一级", "")
                .replace("二级", "").replace("三级", "").trim();
    }

    private static int indexOf(String[] arr, String target) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(target)) return i;
        }
        return -1;
    }

    private void checkBudget(BiddingNotice notice, CompanyProfile profile,
                             List<String> blockers, List<String> reasons, List<String> risks) {
        double budget = notice.getBudget();
        double max = profile.getMaxBudget();
        double budgetThirtyPct = budget * 0.3;

        if (budget > max) {
            blockers.add("预算 " + String.format("%.0f", budget) + " 元超出公司承受上限 " + String.format("%.0f", max) + " 元");
        } else if (budget > max * 0.8) {
            risks.add("预算接近上限（" + String.format("%.0f", budget) + "/" + String.format("%.0f", max) + " 元），资金压力较大");
        } else if (budget > budgetThirtyPct) {
            reasons.add("预算金额适中（" + String.format("%.0f", budget) + " 元），在安全区间内");
        } else {
            reasons.add("预算金额较小（" + String.format("%.0f", budget) + " 元），风险可控");
        }
    }

    private void checkDeadline(BiddingNotice notice, CompanyProfile profile, LocalDateTime now,
                               List<String> blockers, List<String> reasons, List<String> risks) {
        Long daysRemaining = notice.daysRemaining(now);
        int minDays = profile.getMinDaysBeforeDeadline();

        if (daysRemaining == null) {
            risks.add("投标截止时间格式异常，无法计算剩余天数");
            return;
        }
        if (daysRemaining < 0) {
            blockers.add("投标截止时间已过（逾期 " + Math.abs(daysRemaining) + " 天）");
        } else if (daysRemaining < minDays) {
            blockers.add("距投标截止仅剩 " + daysRemaining + " 天，少于最低要求 " + minDays + " 天");
        } else if (daysRemaining < 14) {
            risks.add("距投标截止仅 " + daysRemaining + " 天，时间较紧");
        } else {
            reasons.add("距投标截止还有 " + daysRemaining + " 天，时间充裕");
        }
    }

    private void checkContractDuration(BiddingNotice notice, CompanyProfile profile,
                                       List<String> blockers, List<String> reasons, List<String> risks) {
        int days = notice.getContractDurationDays();
        int min = profile.getMinContractDays();
        int max = profile.getMaxContractDays();

        if (days > max) {
            blockers.add("合同履行期限 " + days + " 天，超出公司最大可接工期 " + max + " 天");
        } else if (days < min) {
            blockers.add("合同履行期限 " + days + " 天，低于公司最小周期 " + min + " 天");
        } else if (days > max * 0.7) {
            risks.add("合同工期较长（" + days + " 天），资源占用周期偏久");
        } else {
            reasons.add("合同履行期限 " + days + " 天，在合理范围内");
        }
    }

    private void checkRejectedKeywords(BiddingNotice notice, CompanyProfile profile, List<String> blockers) {
        String hay = notice.getTitle() + (notice.getRequirements() == null ? "" : String.join("；", notice.getRequirements()));
        for (String kw : profile.getRejectedKeywords()) {
            if (kw != null && !kw.isBlank() && hay.contains(kw)) {
                blockers.add("项目标题或资格要求包含公司回避关键词：" + kw);
            }
        }
    }

    private int computeScore(BiddingNotice notice, CompanyProfile profile,
                             List<String> reasons, List<String> risks) {
        int score = 0;

        List<String> reqs = notice.getRequirements();
        if (reqs != null && !reqs.isEmpty() && !(reqs.size() == 1 && reqs.get(0).contains("无"))) {
            int total = reqs.size();
            int matched = 0;
            for (String req : reqs) {
                for (String qual : profile.getQualifications()) {
                    if (req.contains(qual) || qualCovers(qual, req)) {
                        matched++;
                        break;
                    }
                }
            }
            score += Math.min(30, matched * 15);
        } else {
            score += 25;
        }

        double budget = notice.getBudget();
        double max = profile.getMaxBudget();
        if (budget <= max * 0.5) {
            score += 25;
        } else if (budget <= max * 0.8) {
            score += 18;
        } else {
            score += 10;
        }

        LocalDateTime now = LocalDateTime.now();
        Long daysRemaining = notice.daysRemaining(now);
        if (daysRemaining != null) {
            if (daysRemaining >= 30) {
                score += 20;
            } else if (daysRemaining >= 14) {
                score += 15;
            } else {
                score += 8;
            }
        }

        if (profile.getRegions().stream().anyMatch(r -> notice.getRegion().contains(r))) {
            score += 10;
            reasons.add("项目地域 " + notice.getRegion() + " 在公司覆盖范围内");
        } else {
            score += 2;
            risks.add("项目地域 " + notice.getRegion() + " 不在公司常规覆盖范围内");
        }

        if (notice.isAcceptsConsortium()) {
            score += 8;
            reasons.add("接受联合体投标，必要时可借力外部伙伴");
        }

        if (profile.getPreferredMethods().contains(notice.getMethod())) {
            score += 7;
            reasons.add("采购方式为" + notice.getMethod() + "，属公司偏好范畴");
        }

        return Math.min(100, score);
    }
}
```

**（1）参数怎么写，模型才不填错**

```java
@ToolParam(name = "region", description = "地域过滤，如『陕西』『安徽』；留空表示不限地域", required = false) String region
@ToolParam(name = "noticeId", description = "要评估的招标公告编号，如 GC-GCG261055X", required = true) String noticeId
```

三条经验：

- **给例子**。「如 GC-GCG261055X」比「公告编号」强十倍——模型照着样例填，格式就不会错。
- **说清"不填会怎样"**。「留空表示不限地域」，模型就知道什么时候可以不传。
- **`required` 如实标**。可选的标 `false`，模型才敢省略；必填的标 `true`，模型漏传时框架会拦住。

再看 `fetch_BiddingNotice_list` 的描述，它专门加了一句「不含中标公告与终止公告」。政府采购网站上「中标公告」和「招标公告」混在一起，不提前说清楚，模型会把中标结果当成可投项目推荐给你。**描述里把"不包含什么"写明白，和写清"包含什么"一样重要。**

**（2）为什么打分要用 Java 规则，而不是让模型评**

`evaluate_bid_worthiness` 的打分是**用 Java 规则算的**。看它的规则段，结构是：

```text
第一步：判硬性门槛（资质够不够、预算超没超、截止过了没）
         任何一条不满足 → 直接返回 BLOCKED，得分 0，后面不用算
第二步：门槛都过了，再逐项加减分
第三步：汇总成结论 + 得分 + 理由 + 风险
```

为什么不让模型评？三个理由：

- **算术会错。** 「预算 4200 万的三倍」模型可能算成 12000 万，也可能算成 14000 万。
- **不可复现。** 同一个项目今天评 85 分，明天评 72 分，你没法跟领导解释。
- **无法审计。** 客户问「为什么判我们不可投」，模型给不出可追溯的依据；规则可以。

**所以原则是：确定性的判断留在代码里，模型只负责理解需求和组织语言。** 模型看到的是「调这个工具、传个编号、拿到一张评分表」，然后它把评分表翻译成人话告诉业务员。

**（3）大文件怎么读**

这个类有 400 多行，别从头读到尾。推荐顺序：

1. 先看三个 `@Tool` 注解——这是模型唯一能"看到"的部分，决定了它会不会用、用得对不对。
2. 再看 `evaluateBidWorthiness` 的规则段：先判硬性门槛，再逐项加减分。这是全类最有业务价值的 30 行。
3. 然后看 `fetchBiddingNoticeList` 怎么在「查数据库」和「用离线样例」之间兜底。
4. 剩下的字段拼接、JSON 组装，扫一眼知道在干什么就行。

> 已知小瑕疵：`fetch_BiddingNotice_list` 用了 MyBatis-Plus 的 `selectPage`，但工程没配分页插件，所以 limit 不一定生效。不影响跑通。

#### 五、工具五六：两个"有后果"的动作

```java
package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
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
```

```java
package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;

/**
 * 把简报落盘到工作区。
 *
 * <p>这是写操作，所以 {@code readOnly = false}：第 3 章配的 ASK 规则会拦它，
 * 换成 HarnessAgent 后同理——权限是工具箱级别的，不会因为换了 Agent 形态就失效。
 */
@Component
public class ReportTools {

    @Value("${app.agentscope.workspace}")
    private String workspace;


    @Tool(
            name = "save_report",
            description = "把投标简报保存为 Markdown 文件到工作区 reports 目录，返回文件路径。标题会成为文件名。",
            readOnly = false,
            concurrencySafe = false)
    public String saveReport(
            @ToolParam(name = "title", description = "简报标题，如 投标简报-2026-12-01") String title,
            @ToolParam(name = "content", description = "简报正文，Markdown 格式") String content) {
        if (content == null || content.isBlank()) {
            return "保存失败：正文为空。";
        }
        String safeTitle = sanitize(title == null || title.isBlank() ? "投标简报-" + LocalDate.now() : title);
        Path dir = Paths.get(workspace, "reports");
        Path file = dir.resolve(safeTitle + ".md");
        try {
            Files.createDirectories(dir);
            Files.writeString(file, content, StandardCharsets.UTF_8);
            return "已保存：" + file.toAbsolutePath().normalize() + "（" + content.length() + " 字符）";
        } catch (IOException e) {
            return "保存失败：" + e.getMessage();
        }
    }

    private String sanitize(String title) {
        String cleaned = title.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "-");
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }
}
```

这两个和前面四个的区别就一个属性：**`readOnly = false`**。

这意味着它们**会改变点什么**——`submit_bid` 改业务状态（提交投标意向），`save_report` 往磁盘写文件。只读工具随便调不会出事，写工具调错了是有后果的。

所以框架对它们区别对待：权限系统不会自动放行，要等你 `04` 里配规则。到时候你会给 `submit_bid` 挂上「必须人工确认」，给 `save_report` 配成直接放行——**同样是写操作，后果不同，待遇就不同。** 这是权限设计的基本思路。

课程里 `submit_bid` 用内存 Map 模拟提交记录，重启就清空，方便你反复演练确认/拒绝。这种写法的局限（别的系统用不了、数据不持久）会在 `06` 篇暴露，到时候把它搬进一个独立的服务——**现在先按这里的写法做**，后面才能看清改了什么。

#### 六、本篇检查

```bash
mvn -DskipTests compile
```

- [ ] 编译通过
- [ ] `domain/` 下新增 `BiddingNotice`、`CompanyProfile`
- [ ] `dto/` 下新增 `BidEvaluationResult`
- [ ] `mapper/` 下新增 `BiddingNoticeMapper`
- [ ] `agent/tools/` 下四个类齐全，共六个 `@Tool`

现在手里有六件兵器，但还没人会用。下一篇把 Agent 装起来。
