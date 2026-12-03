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