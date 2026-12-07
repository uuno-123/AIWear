-- ============================================================
-- AIWear 数据库初始化脚本（安全版本）
-- 权威脚本位于 deploy/mysql/sql/schema.sql，本文件与之保持一致。
--
-- 安全修复：旧版本使用 DROP TABLE IF EXISTS，每次执行都会清空业务数据。
-- 现在改为 CREATE TABLE IF NOT EXISTS，重复执行不会删除任何已有数据。
--
-- 使用方式：
--   新库：mysql -u<user> -p ai_wear < init.sql
--   旧库升级（补充 created_at 列）：另见 deploy/mysql/sql/migration_add_created_at.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS users (
  id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  username     VARCHAR(64)           DEFAULT NULL   COMMENT '用户名（邮箱验证码登录时即邮箱）',
  email        VARCHAR(128)          DEFAULT NULL   COMMENT '邮箱（用户名密码注册时为 NULL）',
  password_hash VARCHAR(256)         DEFAULT NULL   COMMENT 'BCrypt密码哈希（邮箱验证码用户为 NULL）',
  created_at   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_username (username),
  UNIQUE KEY uk_email    (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

CREATE TABLE IF NOT EXISTS files (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '图片ID',
  user_id     BIGINT       NOT NULL                COMMENT '上传用户ID',
  file_name   VARCHAR(256) NOT NULL                COMMENT '文件名',
  file_size   BIGINT       NOT NULL                COMMENT '图片大小（字节）',
  oss_url     VARCHAR(512) NOT NULL                COMMENT 'OSS访问地址',
  created_at  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='图片表';

CREATE TABLE IF NOT EXISTS records (
  id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  user_id        BIGINT       NOT NULL                COMMENT '操作用户ID',
  action         VARCHAR(32)  NOT NULL                COMMENT '操作类型：edit / merge',
  input_oss_url1 VARCHAR(512) NOT NULL                COMMENT '输入图1 OSS地址',
  input_oss_url2 VARCHAR(512)          DEFAULT NULL   COMMENT '输入图2 OSS地址（edit时为空）',
  instruction    VARCHAR(1024)         DEFAULT NULL   COMMENT 'AI指令',
  result_url     VARCHAR(512)          DEFAULT NULL   COMMENT 'AI临时结果图地址',
  output_oss_url VARCHAR(512)          DEFAULT NULL   COMMENT '最终 OSS 持久化地址',
  created_at     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_user_id (user_id),
  KEY idx_action  (action)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='历史记录表';
