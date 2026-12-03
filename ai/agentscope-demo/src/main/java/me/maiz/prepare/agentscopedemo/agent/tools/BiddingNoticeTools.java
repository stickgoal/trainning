package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.domain.BiddingNotice;
import org.springframework.stereotype.Component;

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
 */
@Component
@Slf4j
public class BiddingNoticeTools {

    /**
     * 教学用离线数据源。
     *
     * <p>字段取自中国政府采购网真实公告结构。生产环境替换为 HTTP 抓取
     * {@code ccgp.gov.cn/cggg/dfgg/gkzb/} 等栏目即可。
     */
    private static final List<BiddingNotice> SAMPLE_BiddingNoticeS = buildSamples();

    /**
     * 暴露示例公告，供离线演示与测试复用。
     *
     * <p>教学要点：数据只存在一处，避免"示例与实现不同步"这类隐性 Bug。
     */
    public static List<BiddingNotice> sampleBiddingNotices() {
        return List.copyOf(SAMPLE_BiddingNoticeS);
    }

    /**
     * 采集招标公告列表。
     *
     * @param region 地域过滤，空字符串表示不限
     * @param limit  返回条数上限
     * @return 公告摘要列表（JSON 字符串）
     */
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
        log.info("查询招标公告：{},{}",region, limit);
        int max = limit == null || limit <= 0 ? 20 : Math.min(limit, 50);
        List<String> items = new ArrayList<>();

        for (BiddingNotice n : SAMPLE_BiddingNoticeS) {
            if (n.getRequirements().isEmpty() && !n.getTitle().contains("平台建设")) {
                // 跳过示例中的非招标类条目
                continue;
            }
            if (region != null && !region.isBlank() && !n.getRegion().contains(region)) {
                continue;
            }
            items.add(String.format(
                    "{\"BiddingNoticeId\":\"%s\",\"title\":\"%s\",\"method\":\"%s\",\"budget\":%.2f,"
                            + "\"region\":\"%s\",\"purchaser\":\"%s\",\"bidDeadline\":\"%s\","
                            + "\"documentDeadline\":\"%s\",\"contractDurationDays\":%d}",
                    n.getNoticeId(), n.getTitle(), n.getMethod(), n.getBudget(),
                    n.getRegion(), n.getPurchaser(), n.getBidDeadline(),
                    n.getDocumentDeadline(), n.getContractDurationDays()));

            if (items.size() >= max) {
                break;
            }
        }

        String result = "[" + String.join(",", items) + "]";
        log.info("结果：{}", result);
        return result;
    }

    /**
     * 按项目编号获取公告详情与原文。
     *
     * @param BiddingNoticeId 项目编号，如 GC-GCG261055X
     * @return 公告详情（JSON 字符串），含资格要求原文与来源链接
     */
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

        for (BiddingNotice n : SAMPLE_BiddingNoticeS) {
            if (n.getNoticeId().equals(BiddingNoticeId)) {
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
        }
        return "{\"error\":\"未找到项目 " + BiddingNoticeId + "\"}";
    }

    /** 构造三条教学用示例公告，字段取自真实公告。 */
    private static List<BiddingNotice> buildSamples() {
        List<BiddingNotice> list = new ArrayList<>();

        BiddingNotice n1 = new BiddingNotice();
        n1.setNoticeId("GC-GCG261055X");
        n1.setTitle("中国医学科学院药用植物研究所科研保障房修缮改造工程");
        n1.setMethod("竞争性磋商");
        n1.setBudget(14_648_100.00);
        n1.setRegion("北京");
        n1.setPurchaser("中国医学科学院药用植物研究所");
        n1.setBidDeadline("2026-12-15 09:00:00");
        n1.setDocumentDeadline("2026-12-08 23:59:00");
        n1.setContractDurationDays(120);
        n1.setRequirements(List.of(
                "响应人须具备建筑工程施工总承包三级(含)以上资质,同时具备有效的安全生产许可证资质",
                "项目经理须具备建筑工程注册建造师建筑工程专业注册建造师二级及以上资格,"
                        + "具有有效的安全生产考核合格证书(B 本)"));
        n1.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202611/t20261106_27637481.htm");
        list.add(n1);

        BiddingNotice n2 = new BiddingNotice();
        n2.setNoticeId("JXX-CG-CS-2026076");
        n2.setTitle("登源河伏岭段沿线村庄污水治理及环境整治工程");
        n2.setMethod("竞争性磋商");
        n2.setBudget(3_514_872.15);
        n2.setRegion("安徽");
        n2.setPurchaser("宣城市相关单位");
        n2.setBidDeadline("2026-12-28 09:00:00");
        n2.setDocumentDeadline("2026-12-20 23:59:00");
        n2.setContractDurationDays(200);
        n2.setRequirements(List.of(
                "供应商须具备市政公用工程施工总承包叁级及以上资质,且具有有效的安全生产许可证"));
        n2.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202611/t20261107_27641056.htm");
        list.add(n2);

        BiddingNotice n3 = new BiddingNotice();
        n3.setNoticeId("JXGZ2026-07-1520-03");
        n3.setTitle("南昌大学绿色食品智能智造与营养健康工程化平台建设项目03包");
        n3.setMethod("公开招标");
        n3.setBudget(4_198_000.00);
        n3.setRegion("江西");
        n3.setPurchaser("南昌大学");
        n3.setBidDeadline("2026-12-03 09:30:00");
        n3.setDocumentDeadline("2026-11-28 23:59:00");
        n3.setContractDurationDays(120);
        n3.setRequirements(List.of("本项目的特定资格要求: 无"));
        n3.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202611/t20261106_27637481.htm");
        list.add(n3);

        return list;
    }
}
