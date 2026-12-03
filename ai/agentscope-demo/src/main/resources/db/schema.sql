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
