drop table if exists sys_user;
CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    username VARCHAR(64) NOT NULL COMMENT '用户名',
    password VARCHAR(128) NOT NULL COMMENT 'BCrypt 密码',
    nickname VARCHAR(64) DEFAULT NULL COMMENT '昵称',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 默认管理员 admin / admin123；INSERT IGNORE 保证重复启动不会重复插入
INSERT IGNORE INTO sys_user (username, password, nickname, created_at)
VALUES ('admin', '$2a$10$N1YjYXmLHAuNc4o76Z04DOt9J2T90.vShDUAzbEF1qykLtcvqdd1G', '管理员', NOW());

-- 招标公告表
DROP TABLE IF EXISTS bidding_notice;
CREATE TABLE bidding_notice (
    id                  BIGINT          NOT NULL AUTO_INCREMENT COMMENT '主键',
    notice_id           VARCHAR(64)     NOT NULL COMMENT '项目编号，如 GC-GCG261055X',
    title               VARCHAR(512)    NOT NULL DEFAULT '' COMMENT '项目名称',
    method              VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '采购方式',
    budget              DOUBLE          NOT NULL DEFAULT 0 COMMENT '预算金额（元）',
    ceiling_price       DOUBLE          DEFAULT NULL COMMENT '最高限价（元）',
    region              VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '地域',
    purchaser           VARCHAR(256)    NOT NULL DEFAULT '' COMMENT '采购人',
    requirements        TEXT            COMMENT '特定资格要求，JSON 数组',
    accepts_consortium  TINYINT(1)      NOT NULL DEFAULT 0 COMMENT '是否接受联合体',
    bid_deadline        VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '投标截止时间',
    document_deadline   VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '获取采购文件截止时间',
    contract_duration_days INT          NOT NULL DEFAULT 0 COMMENT '合同履行期限（天）',
    source_url          VARCHAR(1024)   NOT NULL DEFAULT '' COMMENT '公告原文链接',
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_bidding_notice_id (notice_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='政府采购招标公告';

INSERT IGNORE INTO bidding_notice (notice_id, title, method, budget, region, purchaser, requirements, accepts_consortium, bid_deadline, document_deadline, contract_duration_days, source_url) VALUES
('GC-GCG261055X', '中国医学科学院药用植物研究所科研保障房修缮改造工程', '竞争性磋商', 14648100.00, '北京', '中国医学科学院药用植物研究所', '[\"响应人须具备建筑工程施工总承包三级(含)以上资质,同时具备有效的安全生产许可证资质\",\"项目经理须具备建筑工程注册建造师建筑工程专业注册建造师二级及以上资格,具有有效的安全生产考核合格证书(B 本)\"]', 0, '2027-01-15 09:00:00', '2027-01-08 23:59:00', 120, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202611/t20261106_27637481.htm'),
('JXX-CG-CS-2026076', '登源河伏岭段沿线村庄污水治理及环境整治工程', '竞争性磋商', 3514872.15, '安徽', '宣城市相关单位', '[\"供应商须具备市政公用工程施工总承包叁级及以上资质,且具有有效的安全生产许可证\"]', 0, '2027-01-28 09:00:00', '2027-01-20 23:59:00', 200, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202611/t20261107_27641056.htm'),
('JXGZ2026-07-1520-03', '南昌大学绿色食品智能智造与营养健康工程化平台建设项目03包', '公开招标', 4198000.00, '江西', '南昌大学', '[\"本项目的特定资格要求: 无\"]', 0, '2027-01-03 09:30:00', '2026-12-28 23:59:00', 120, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202611/t20261106_27637481.htm'),
('GC-GCG261058Y', '陕西省教育厅教育数字化基础设施升级项目', '公开招标', 8960000.00, '陕西', '陕西省教育厅', '[\"投标人须具备电子与智能化工程专业承包二级及以上资质\",\"投标人近三年须具有同类信息化建设项目的业绩证明\"]', 0, '2027-01-12 09:30:00', '2027-01-05 23:59:00', 180, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261201_00000004.htm'),
('JXX-CG-CS-2027001', '淠河沿岸农村生活污水治理及环境整治工程', '竞争性磋商', 5230000.00, '安徽', '六安市金安区生态环境分局', '[\"供应商须具备市政公用工程施工总承包叁级及以上资质,且具有有效的安全生产许可证\"]', 1, '2027-01-18 10:00:00', '2027-01-10 23:59:00', 150, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202612/t20261202_00000005.htm'),
('SCZB-2027-0106', '四川省图书馆智慧图书馆建设采购项目', '公开招标', 3780000.00, '四川', '四川省图书馆', '[\"投标人须具备信息系统集成及服务三级及以上资质\",\"投标人须提供所投主要设备的原厂授权书\"]', 0, '2027-01-22 09:00:00', '2027-01-14 23:59:00', 90, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261203_00000006.htm'),
('HBGG-2027-0112', '孝感市医疗废物集中处置中心设备采购项目', '竞争性谈判', 2150000.00, '湖北', '孝感市生态环境局', '[\"供应商须具有有效的医疗器械生产许可证或医疗器械经营许可证\"]', 0, '2027-01-25 14:00:00', '2027-01-16 23:59:00', 60, 'https://www.ccgp.gov.cn/cggg/dfgg/jjtp/202612/t20261204_00000007.htm'),
('SDGP-370100-20270115', '济南市历下区中小学体育场改造工程', '竞争性磋商', 6420000.00, '山东', '济南市历下区教育局', '[\"供应商须具备建筑工程施工总承包三级及以上资质,且具有有效的安全生产许可证\"]', 0, '2027-01-28 09:00:00', '2027-01-19 23:59:00', 120, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202612/t20261205_00000008.htm'),
('GC-GCG261059X', '中国科学院某研究所实验动物房改造工程', '公开招标', 12500000.00, '北京', '中国科学院某研究所', '[\"投标人须具备建筑装饰装修工程专业承包二级及以上资质\",\"投标人须具有有效的安全生产许可证\"]', 0, '2027-02-02 09:30:00', '2027-01-25 23:59:00', 150, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261206_00000009.htm'),
('YNZC2027-J1-00118', '大理州文旅大数据平台建设项目', '公开招标', 9850000.00, '云南', '大理白族自治州文化和旅游局', '[\"投标人须具备软件企业认定证书或CMMI三级及以上资质\",\"投标人近三年须具有大数据平台类项目业绩\"]', 1, '2027-02-05 09:00:00', '2027-01-28 23:59:00', 240, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261207_00000010.htm'),
('JXGZ2026-07-1520-04', '南昌大学绿色食品智能智造与营养健康工程化平台建设项目04包', '公开招标', 5600000.00, '江西', '南昌大学', '[\"本项目的特定资格要求: 无\"]', 0, '2027-02-08 09:30:00', '2027-01-31 23:59:00', 120, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202612/t20261208_00000011.htm'),
('GZCG-2027-0203', '贵阳市城市道路照明节能改造项目', '竞争性磋商', 4320000.00, '贵州', '贵阳市城市管理局', '[\"供应商须具备城市及道路照明工程专业承包三级及以上资质\"]', 0, '2027-02-10 10:00:00', '2027-02-02 23:59:00', 100, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270102_00000012.htm'),
('FJGC-2027-0211', '漳州市海洋预报减灾中心能力建设项目', '询价', 1280000.00, '福建', '漳州市自然资源局', '[\"供应商须具有海洋测绘或气象探测相关资质证书\"]', 0, '2027-02-12 15:00:00', '2027-02-04 23:59:00', 45, 'https://www.ccgp.gov.cn/cggg/dfgg/xjgg/202701/t20270103_00000013.htm'),
('HNSZ-2027-0214', '长沙市雨花区社区卫生服务中心医疗设备采购项目', '公开招标', 7650000.00, '湖南', '长沙市雨花区卫生健康局', '[\"投标人须具有有效的医疗器械经营许可证\",\"投标人须提供所投设备的原厂售后服务承诺函\"]', 1, '2027-02-16 09:00:00', '2027-02-08 23:59:00', 90, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270104_00000014.htm'),
('JSZC-320100-2027020', '南京市秦淮区老旧小区加装电梯工程', '竞争性谈判', 11200000.00, '江苏', '南京市秦淮区人民政府', '[\"供应商须具备特种设备安装改造修理许可证(电梯)及以上资质\"]', 0, '2027-02-18 09:30:00', '2027-02-10 23:59:00', 200, 'https://www.ccgp.gov.cn/cggg/dfgg/jjtp/202701/t20270105_00000015.htm'),
('GXCG-2027-0220', '百色市乡村振兴产业园区标准厂房建设项目', '公开招标', 23800000.00, '广西', '百色市工业和信息化局', '[\"投标人须具备建筑工程施工总承包二级及以上资质,且具有有效的安全生产许可证\"]', 1, '2027-02-22 09:00:00', '2027-02-14 23:59:00', 300, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270106_00000016.htm'),
('ZJCG-2027-0222', '温州市智慧养老服务平台采购项目', '竞争性磋商', 3960000.00, '浙江', '温州市民政局', '[\"供应商须具备CMMI三级及以上或信息技术服务运行维护三级及以上资质\"]', 0, '2027-02-24 14:00:00', '2027-02-16 23:59:00', 180, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270107_00000017.htm'),
('SHCG-2027-0225', '上海市浦东新区公共法律服务中心信息化建设项目', '公开招标', 5480000.00, '上海', '上海市浦东新区司法局', '[\"投标人须具备电子与智能化工程专业承包二级及以上资质\"]', 0, '2027-02-26 09:30:00', '2027-02-18 23:59:00', 120, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270108_00000018.htm'),
('CQCG-2027-0228', '重庆市渝中区山城步道改造提升工程', '竞争性磋商', 8720000.00, '重庆', '重庆市渝中区城市管理局', '[\"供应商须具备市政公用工程施工总承包三级及以上资质,且具有有效的安全生产许可证\"]', 0, '2027-03-01 10:00:00', '2027-02-20 23:59:00', 150, 'https://www.ccgp.gov.cn/cggg/dfgg/jzxcs/202701/t20270109_00000019.htm'),
('GSCG-2027-0302', '兰州市轨道交通2号线站点周边综合整治工程', '公开招标', 15600000.00, '甘肃', '兰州市轨道交通有限公司', '[\"投标人须具备市政公用工程施工总承包二级及以上资质\"]', 1, '2027-03-05 09:00:00', '2027-02-25 23:59:00', 240, 'https://www.ccgp.gov.cn/cggg/dfgg/gkzb/202701/t20270110_00000020.htm');