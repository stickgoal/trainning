package me.maiz.prepare.agentscopedemo.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 教学用离线示例公告工厂。
 *
 * <p>前 3 条字段取自真实公告结构，其余 17 条为教学模拟数据，
 * 截止时间统一安排在 2027 年，便于演示"距截止还有几天"的计算。
 *
 * <p>数据库迁移后，这些数据由 {@link me.maiz.prepare.agentscopedemo.config.DataInitializer}
 * 在应用启动时一次性灌库，Tools 运行时只读 DB，不再持有静态 List。
 */
public final class SampleNotices {

    private SampleNotices() {
    }

    public static List<BiddingNotice> build() {
        List<BiddingNotice> list = new ArrayList<>();

        BiddingNotice n1 = new BiddingNotice();
        n1.setNoticeId("GC-GCG261055X");
        n1.setTitle("中国医学科学院药用植物研究所科研保障房修缮改造工程");
        n1.setMethod("竞争性磋商");
        n1.setBudget(14_648_100.00);
        n1.setRegion("北京");
        n1.setPurchaser("中国医学科学院药用植物研究所");
        n1.setBidDeadline("2027-01-15 09:00:00");
        n1.setDocumentDeadline("2027-01-08 23:59:00");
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
        n2.setBidDeadline("2027-01-28 09:00:00");
        n2.setDocumentDeadline("2027-01-20 23:59:00");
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
        n3.setBidDeadline("2027-01-03 09:30:00");
        n3.setDocumentDeadline("2026-12-28 23:59:00");
        n3.setContractDurationDays(120);
        n3.setRequirements(List.of("本项目的特定资格要求: 无"));
        n3.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202611/t20261106_27637481.htm");
        list.add(n3);

        BiddingNotice n4 = new BiddingNotice();
        n4.setNoticeId("GC-GCG261058Y");
        n4.setTitle("陕西省教育厅教育数字化基础设施升级项目");
        n4.setMethod("公开招标");
        n4.setBudget(8_960_000.00);
        n4.setRegion("陕西");
        n4.setPurchaser("陕西省教育厅");
        n4.setBidDeadline("2027-01-12 09:30:00");
        n4.setDocumentDeadline("2027-01-05 23:59:00");
        n4.setContractDurationDays(180);
        n4.setRequirements(List.of(
                "投标人须具备电子与智能化工程专业承包二级及以上资质",
                "投标人近三年须具有同类信息化建设项目的业绩证明"));
        n4.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261201_00000004.htm");
        list.add(n4);

        BiddingNotice n5 = new BiddingNotice();
        n5.setNoticeId("JXX-CG-CS-2027001");
        n5.setTitle("淠河沿岸农村生活污水治理及环境整治工程");
        n5.setMethod("竞争性磋商");
        n5.setBudget(5_230_000.00);
        n5.setRegion("安徽");
        n5.setPurchaser("六安市金安区生态环境分局");
        n5.setBidDeadline("2027-01-18 10:00:00");
        n5.setDocumentDeadline("2027-01-10 23:59:00");
        n5.setContractDurationDays(150);
        n5.setAcceptsConsortium(true);
        n5.setRequirements(List.of(
                "供应商须具备市政公用工程施工总承包叁级及以上资质,且具有有效的安全生产许可证"));
        n5.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202612/t20261202_00000005.htm");
        list.add(n5);

        BiddingNotice n6 = new BiddingNotice();
        n6.setNoticeId("SCZB-2027-0106");
        n6.setTitle("四川省图书馆智慧图书馆建设采购项目");
        n6.setMethod("公开招标");
        n6.setBudget(3_780_000.00);
        n6.setRegion("四川");
        n6.setPurchaser("四川省图书馆");
        n6.setBidDeadline("2027-01-22 09:00:00");
        n6.setDocumentDeadline("2027-01-14 23:59:00");
        n6.setContractDurationDays(90);
        n6.setRequirements(List.of(
                "投标人须具备信息系统集成及服务三级及以上资质",
                "投标人须提供所投主要设备的原厂授权书"));
        n6.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261203_00000006.htm");
        list.add(n6);

        BiddingNotice n7 = new BiddingNotice();
        n7.setNoticeId("HBGG-2027-0112");
        n7.setTitle("孝感市医疗废物集中处置中心设备采购项目");
        n7.setMethod("竞争性谈判");
        n7.setBudget(2_150_000.00);
        n7.setRegion("湖北");
        n7.setPurchaser("孝感市生态环境局");
        n7.setBidDeadline("2027-01-25 14:00:00");
        n7.setDocumentDeadline("2027-01-16 23:59:00");
        n7.setContractDurationDays(60);
        n7.setRequirements(List.of(
                "供应商须具有有效的医疗器械生产许可证或医疗器械经营许可证"));
        n7.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jjtp/202612/t20261204_00000007.htm");
        list.add(n7);

        BiddingNotice n8 = new BiddingNotice();
        n8.setNoticeId("SDGP-370100-20270115");
        n8.setTitle("济南市历下区中小学体育场改造工程");
        n8.setMethod("竞争性磋商");
        n8.setBudget(6_420_000.00);
        n8.setRegion("山东");
        n8.setPurchaser("济南市历下区教育局");
        n8.setBidDeadline("2027-01-28 09:00:00");
        n8.setDocumentDeadline("2027-01-19 23:59:00");
        n8.setContractDurationDays(120);
        n8.setRequirements(List.of(
                "供应商须具备建筑工程施工总承包三级及以上资质,且具有有效的安全生产许可证"));
        n8.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202612/t20261205_00000008.htm");
        list.add(n8);

        BiddingNotice n9 = new BiddingNotice();
        n9.setNoticeId("GC-GCG261059X");
        n9.setTitle("中国科学院某研究所实验动物房改造工程");
        n9.setMethod("公开招标");
        n9.setBudget(12_500_000.00);
        n9.setRegion("北京");
        n9.setPurchaser("中国科学院某研究所");
        n9.setBidDeadline("2027-02-02 09:30:00");
        n9.setDocumentDeadline("2027-01-25 23:59:00");
        n9.setContractDurationDays(150);
        n9.setRequirements(List.of(
                "投标人须具备建筑装饰装修工程专业承包二级及以上资质",
                "投标人须具有有效的安全生产许可证"));
        n9.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261206_00000009.htm");
        list.add(n9);

        BiddingNotice n10 = new BiddingNotice();
        n10.setNoticeId("YNZC2027-J1-00118");
        n10.setTitle("大理州文旅大数据平台建设项目");
        n10.setMethod("公开招标");
        n10.setBudget(9_850_000.00);
        n10.setRegion("云南");
        n10.setPurchaser("大理白族自治州文化和旅游局");
        n10.setBidDeadline("2027-02-05 09:00:00");
        n10.setDocumentDeadline("2027-01-28 23:59:00");
        n10.setContractDurationDays(240);
        n10.setAcceptsConsortium(true);
        n10.setRequirements(List.of(
                "投标人须具备软件企业认定证书或CMMI三级及以上资质",
                "投标人近三年须具有大数据平台类项目业绩"));
        n10.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261207_00000010.htm");
        list.add(n10);

        BiddingNotice n11 = new BiddingNotice();
        n11.setNoticeId("JXGZ2026-07-1520-04");
        n11.setTitle("南昌大学绿色食品智能智造与营养健康工程化平台建设项目04包");
        n11.setMethod("公开招标");
        n11.setBudget(5_600_000.00);
        n11.setRegion("江西");
        n11.setPurchaser("南昌大学");
        n11.setBidDeadline("2027-02-08 09:30:00");
        n11.setDocumentDeadline("2027-01-31 23:59:00");
        n11.setContractDurationDays(120);
        n11.setRequirements(List.of("本项目的特定资格要求: 无"));
        n11.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261208_00000011.htm");
        list.add(n11);

        BiddingNotice n12 = new BiddingNotice();
        n12.setNoticeId("GZCG-2027-0203");
        n12.setTitle("贵阳市城市道路照明节能改造项目");
        n12.setMethod("竞争性磋商");
        n12.setBudget(4_320_000.00);
        n12.setRegion("贵州");
        n12.setPurchaser("贵阳市城市管理局");
        n12.setBidDeadline("2027-02-10 10:00:00");
        n12.setDocumentDeadline("2027-02-02 23:59:00");
        n12.setContractDurationDays(100);
        n12.setRequirements(List.of(
                "供应商须具备城市及道路照明工程专业承包三级及以上资质"));
        n12.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270102_00000012.htm");
        list.add(n12);

        BiddingNotice n13 = new BiddingNotice();
        n13.setNoticeId("FJGC-2027-0211");
        n13.setTitle("漳州市海洋预报减灾中心能力建设项目");
        n13.setMethod("询价");
        n13.setBudget(1_280_000.00);
        n13.setRegion("福建");
        n13.setPurchaser("漳州市自然资源局");
        n13.setBidDeadline("2027-02-12 15:00:00");
        n13.setDocumentDeadline("2027-02-04 23:59:00");
        n13.setContractDurationDays(45);
        n13.setRequirements(List.of(
                "供应商须具有海洋测绘或气象探测相关资质证书"));
        n13.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/xjgg/202701/t20270103_00000013.htm");
        list.add(n13);

        BiddingNotice n14 = new BiddingNotice();
        n14.setNoticeId("HNSZ-2027-0214");
        n14.setTitle("长沙市雨花区社区卫生服务中心医疗设备采购项目");
        n14.setMethod("公开招标");
        n14.setBudget(7_650_000.00);
        n14.setRegion("湖南");
        n14.setPurchaser("长沙市雨花区卫生健康局");
        n14.setBidDeadline("2027-02-16 09:00:00");
        n14.setDocumentDeadline("2027-02-08 23:59:00");
        n14.setContractDurationDays(90);
        n14.setAcceptsConsortium(true);
        n14.setRequirements(List.of(
                "投标人须具有有效的医疗器械经营许可证",
                "投标人须提供所投设备的原厂售后服务承诺函"));
        n14.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270104_00000014.htm");
        list.add(n14);

        BiddingNotice n15 = new BiddingNotice();
        n15.setNoticeId("JSZC-320100-2027020");
        n15.setTitle("南京市秦淮区老旧小区加装电梯工程");
        n15.setMethod("竞争性谈判");
        n15.setBudget(11_200_000.00);
        n15.setRegion("江苏");
        n15.setPurchaser("南京市秦淮区人民政府");
        n15.setBidDeadline("2027-02-18 09:30:00");
        n15.setDocumentDeadline("2027-02-10 23:59:00");
        n15.setContractDurationDays(200);
        n15.setRequirements(List.of(
                "供应商须具备特种设备安装改造修理许可证(电梯)及以上资质"));
        n15.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jjtp/202701/t20270105_00000015.htm");
        list.add(n15);

        BiddingNotice n16 = new BiddingNotice();
        n16.setNoticeId("GXCG-2027-0220");
        n16.setTitle("百色市乡村振兴产业园区标准厂房建设项目");
        n16.setMethod("公开招标");
        n16.setBudget(23_800_000.00);
        n16.setRegion("广西");
        n16.setPurchaser("百色市工业和信息化局");
        n16.setBidDeadline("2027-02-22 09:00:00");
        n16.setDocumentDeadline("2027-02-14 23:59:00");
        n16.setContractDurationDays(300);
        n16.setAcceptsConsortium(true);
        n16.setRequirements(List.of(
                "投标人须具备建筑工程施工总承包二级及以上资质,且具有有效的安全生产许可证"));
        n16.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270106_00000016.htm");
        list.add(n16);

        BiddingNotice n17 = new BiddingNotice();
        n17.setNoticeId("ZJCG-2027-0222");
        n17.setTitle("温州市智慧养老服务平台采购项目");
        n17.setMethod("竞争性磋商");
        n17.setBudget(3_960_000.00);
        n17.setRegion("浙江");
        n17.setPurchaser("温州市民政局");
        n17.setBidDeadline("2027-02-24 14:00:00");
        n17.setDocumentDeadline("2027-02-16 23:59:00");
        n17.setContractDurationDays(180);
        n17.setRequirements(List.of(
                "供应商须具备CMMI三级及以上或信息技术服务运行维护三级及以上资质"));
        n17.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270107_00000017.htm");
        list.add(n17);

        BiddingNotice n18 = new BiddingNotice();
        n18.setNoticeId("SHCG-2027-0225");
        n18.setTitle("上海市浦东新区公共法律服务中心信息化建设项目");
        n18.setMethod("公开招标");
        n18.setBudget(5_480_000.00);
        n18.setRegion("上海");
        n18.setPurchaser("上海市浦东新区司法局");
        n18.setBidDeadline("2027-02-26 09:30:00");
        n18.setDocumentDeadline("2027-02-18 23:59:00");
        n18.setContractDurationDays(120);
        n18.setRequirements(List.of(
                "投标人须具备电子与智能化工程专业承包二级及以上资质"));
        n18.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270108_00000018.htm");
        list.add(n18);

        BiddingNotice n19 = new BiddingNotice();
        n19.setNoticeId("CQCG-2027-0228");
        n19.setTitle("重庆市渝中区山城步道改造提升工程");
        n19.setMethod("竞争性磋商");
        n19.setBudget(8_720_000.00);
        n19.setRegion("重庆");
        n19.setPurchaser("重庆市渝中区城市管理局");
        n19.setBidDeadline("2027-03-01 10:00:00");
        n19.setDocumentDeadline("2027-02-20 23:59:00");
        n19.setContractDurationDays(150);
        n19.setRequirements(List.of(
                "供应商须具备市政公用工程施工总承包三级及以上资质,且具有有效的安全生产许可证"));
        n19.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270109_00000019.htm");
        list.add(n19);

        BiddingNotice n20 = new BiddingNotice();
        n20.setNoticeId("GSCG-2027-0302");
        n20.setTitle("兰州市轨道交通2号线站点周边综合整治工程");
        n20.setMethod("公开招标");
        n20.setBudget(15_600_000.00);
        n20.setRegion("甘肃");
        n20.setPurchaser("兰州市轨道交通有限公司");
        n20.setBidDeadline("2027-03-05 09:00:00");
        n20.setDocumentDeadline("2027-02-25 23:59:00");
        n20.setContractDurationDays(240);
        n20.setAcceptsConsortium(true);
        n20.setRequirements(List.of(
                "投标人须具备市政公用工程施工总承包二级及以上资质"));
        n20.setSourceUrl("https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270110_00000020.htm");
        list.add(n20);

        return list;
    }
}