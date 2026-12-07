-- AI Wear 业务表结构（users / files / records）
-- 注意：这个文件放在 docker-entrypoint-initdb.d 只会在 MySQL 数据目录为空（从未初始化过）时自动执行。
-- 如果 MySQL 已启动过，需要手动进入容器执行（密码请使用你自己配置的 MYSQL_PASSWORD）：
--   docker exec -i aiwear-mysql mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" ai_wear < /opt/sql/schema.sql

USE ai_wear;

-- 用户表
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

-- 图片表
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

-- 历史记录表（编辑/合并操作）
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
