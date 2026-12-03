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