#!/usr/bin/env bash
# ============================================================
# AIWear 回滚脚本（在 ECS 上执行）
# 用法: sudo bash deploy/server/05_rollback.sh <git-commit-hash>
# 回滚只切代码版本并重建，不触碰数据库与图片数据
# ============================================================
set -euo pipefail

PROJECT_DIR="${AIWEAR_DIR:-/opt/aiwear}"
COMMIT="${1:-}"
if [ -z "$COMMIT" ]; then
  echo "错误: 请提供回滚目标 commit。用法: bash 05_rollback.sh <commit-hash>"
  echo "最近提交: "; cd "$PROJECT_DIR" && git log --oneline -10
  exit 1
fi

cd "$PROJECT_DIR"
echo "===== 回滚到 $COMMIT ====="
git checkout "$COMMIT"

echo "===== 重新构建前端 ====="
cd fronted && npm run build && cd ..

echo "===== 重建并启动服务（数据卷保留）====="
cd deploy && docker compose -p aiwear up -d --build

echo "===== 等待稳定 ====="
sleep 45
docker compose -p aiwear ps
echo "回滚完成。当前版本: $(git rev-parse --short HEAD)"
echo "注意: 如需回退到更新前版本，再次执行本脚本并传入原 commit 即可。"
