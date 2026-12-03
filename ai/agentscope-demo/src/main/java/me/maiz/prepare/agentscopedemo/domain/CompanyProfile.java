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