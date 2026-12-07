#!/usr/bin/env bash
# ============================================================
# AIWear 备份脚本（在 ECS 上执行，建议加入 crontab 每日运行）
# 备份内容：MySQL 全库 + Redis RDB + 图片 + 模型配置 + .env
# 用法: sudo bash deploy/server/04_backup.sh
# ============================================================
set -euo pipefail

PROJECT_DIR="${AIWEAR_DIR:-/opt/aiwear}"
BACKUP_DIR="${AIWEAR_BACKUP_DIR:-/opt/aiwear-backups}"
KEEP_DAYS="${AIWEAR_BACKUP_KEEP_DAYS:-7}"
TS=$(date +%Y%m%d_%H%M%S)
TARGET="$BACKUP_DIR/$TS"
mkdir -p "$TARGET"

cd "$PROJECT_DIR/deploy"

echo "===== [1/4] MySQL 全库备份 ====="
MYSQL_PW=$(grep '^MYSQL_PASSWORD=' .env | head -1 | cut -d= -f2-)
MYSQL_USER_NAME=$(grep '^MYSQL_USER=' .env | head -1 | cut -d= -f2- || echo aiwear)
docker compose -p aiwear exec -T aiwear-mysql \
  mysqldump --single-transaction -u"$MYSQL_USER_NAME" -p"$MYSQL_PW" \
  --all-databases 2>/dev/null | gzip > "$TARGET/mysql.sql.gz"
echo "MySQL 备份: $(du -h "$TARGET/mysql.sql.gz" | cut -f1)"

echo "===== [2/4] Redis 持久化数据 ====="
docker compose -p aiwear exec -T aiwear-redis redis-cli BGSAVE >/dev/null 2>&1 || true
sleep 2
docker cp aiwear-redis:/data/dump.rdb "$TARGET/redis-dump.rdb" 2>/dev/null && \
  echo "Redis 备份: $(du -h "$TARGET/redis-dump.rdb" | cut -f1)" || echo "Redis RDB 暂未生成，跳过"

echo "===== [3/4] 用户图片 + 模型配置 ====="
tar czf "$TARGET/storage.tar.gz" -C "$PROJECT_DIR" \
  AIWear/local-oss AIWear/uploads 2>/dev/null
tar czf "$TARGET/model-config.tar.gz" -C "$PROJECT_DIR/AIWearPython/models/clip-vit-base-patch16" \
  config.json preprocessor_config.json tokenizer.json tokenizer_config.json vocab.json merges.txt special_tokens_map.json 2>/dev/null || true
echo "存储备份: $(du -h "$TARGET/storage.tar.gz" | cut -f1)"

echo "===== [4/4] 配置与版本信息 ====="
cp "$PROJECT_DIR/deploy/.env" "$TARGET/env.backup" 2>/dev/null || true
cd "$PROJECT_DIR" && git rev-parse HEAD > "$TARGET/git-commit.txt" 2>/dev/null || true

echo "" > "$TARGET/COMPLETE"
echo "备份完成: $TARGET"
echo "总大小: $(du -sh "$TARGET" | cut -f1)"

echo "===== 清理 $KEEP_DAYS 天前的旧备份 ====="
find "$BACKUP_DIR" -maxdepth 1 -type d -name "20*" -mtime +"$KEEP_DAYS" -exec rm -rf {} + 2>/dev/null || true
