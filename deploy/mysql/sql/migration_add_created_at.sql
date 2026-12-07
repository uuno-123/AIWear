-- ============================================================
-- AIWear 旧库迁移脚本：为旧版表结构补充 created_at 列与 idx_action 索引
--
-- 适用场景：数据库已经用旧版 init.sql 建过表（无 created_at / action 索引）
-- 该脚本全部使用 IF NOT EXISTS / 列存在性判断，可安全重复执行，
-- 不会删除或修改任何已有业务数据。
--
-- 使用方式：
--   mysql -u<user> -p ai_wear < migration_add_created_at.sql
-- ============================================================

USE ai_wear;

-- MySQL 不支持 ADD COLUMN IF NOT EXISTS，用存储过程做列存在性判断
DROP PROCEDURE IF EXISTS aiwear_add_column;
DELIMITER //
CREATE PROCEDURE aiwear_add_column(IN tbl VARCHAR(64), IN col VARCHAR(64), IN ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN ', ddl);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //
DELIMITER ;

CALL aiwear_add_column('users',   'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");
CALL aiwear_add_column('files',   'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");
CALL aiwear_add_column('records', 'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");

-- 索引（MySQL 用 information_schema.STATISTICS 判断）
DROP PROCEDURE IF EXISTS aiwear_add_index;
DELIMITER //
CREATE PROCEDURE aiwear_add_index(IN tbl VARCHAR(64), IN idx VARCHAR(64), IN ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND INDEX_NAME = idx
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD INDEX ', ddl);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //
DELIMITER ;

CALL aiwear_add_index('records', 'idx_action', "`idx_action` (`action`)");

DROP PROCEDURE IF EXISTS aiwear_add_column;
DROP PROCEDURE IF EXISTS aiwear_add_index;
