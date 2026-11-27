package me.maiz.prepare.agentscopeflow.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 投标方资质画像。
 *
 * <p>这是"评估子代理"判断是否合适的唯一依据：子代理在系统提示词里拿到这份画像，
 * 再逐条比对公告的资格要求。
 *
 * <p>配置位置见 {@code application.yml} 的 {@code app.company}，改配置即可换公司，
 * 不需要改任何提示词。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.company")
public class CompanyProfile {

    /** 公司名称。 */
    private String name = "示例建设集团有限公司";

    /** 注册资本。 */
    private String registeredCapital = "6000 万元人民币";

    /** 持有的资质证书（含有效期）。 */
    private List<String> qualifications = new ArrayList<>(List.of(
            "建筑工程施工总承包二级",
            "安全生产许可证（有效期至 2027-06-30）"));

    /** 人员证书情况。 */
    private List<String> personnel = new ArrayList<>(List.of(
            "建筑工程专业一级注册建造师 2 名，均持有安全生产考核合格证书（B 本）"));

    /** 可承接地域。 */
    private List<String> regions = new ArrayList<>(List.of("北京", "江西"));

    /** 可承接的最大单个合同额。 */
    private String maxContractAmount = "3000 万元";

    /** 类似业绩。 */
    private List<String> similarProjects = new ArrayList<>(List.of(
            "某科研院所保障房修缮改造工程（合同额 1280 万元，工期 120 天）"));

    /**
     * 渲染成提示词里的一段文本。
     *
     * <p>用固定的小标题 + 列表，模型比读 JSON 更不容易漏项。
     */
    public String toPromptBlock() {
        StringBuilder sb = new StringBuilder();
        sb.append("- 公司名称：").append(name).append('\n');
        sb.append("- 注册资本：").append(registeredCapital).append('\n');
        sb.append("- 持有资质：").append('\n');
        appendItems(sb, qualifications);
        sb.append("- 人员证书：").append('\n');
        appendItems(sb, personnel);
        sb.append("- 可承接地域：").append(String.join("、", regions)).append('\n');
        sb.append("- 可承接最大合同额：").append(maxContractAmount).append('\n');
        sb.append("- 类似业绩：").append('\n');
        appendItems(sb, similarProjects);
        return sb.toString();
    }

    private static void appendItems(StringBuilder sb, List<String> items) {
        if (items == null || items.isEmpty()) {
            sb.append("  - （无）").append('\n');
            return;
        }
        for (String item : items) {
            sb.append("  - ").append(item).append('\n');
        }
    }
}
