#!/usr/bin/env bash
# ============================================================
# AIWear 一键部署/更新脚本（在 ECS 上执行）
# 作用：拉取代码 → 构建前端 → 构建镜像 → 启动全栈 → 健康检查
# 用法: cd /opt/aiwear && sudo bash deploy/server/02_deploy.sh
# 前置: 01_init_server.sh 已执行；deploy/.env 已配置真实密钥；模型已就绪
# ============================================================
set -euo pipefail

PROJECT_DIR="${AIWEAR_DIR:-/opt/aiwear}"
cd "$PROJECT_DIR"
echo "项目目录: $(pwd)"

# ---- 0) 检查密钥配置 ----
if [ ! -f deploy/.env ]; then
  echo "错误: deploy/.env 不存在。请先 cp deploy/.env.example deploy/.env 并填入真实密钥"; exit 1
fi
for key in MYSQL_ROOT_PASSWORD MYSQL_PASSWORD JWT_SECRET; do
  grep -q "^$key=CHANGE_ME\|^$key=$" deploy/.env && { echo "错误: $key 未配置真实值"; exit 1; } || true
done
echo "[OK] 密钥配置检查通过"

# ---- 1) 拉取/更新代码 ----
if [ -d .git ]; then
  echo "===== 拉取最新代码 ====="
  git pull --ff-only
else
  echo "错误: 当前目录不是 Git 仓库，请先 git clone <repo> ."; exit 1
fi

# ---- 2) 检查模型 ----
MODEL_DIR="AIWearPython/models/clip-vit-base-patch16"
if [ ! -f "$MODEL_DIR/pytorch_model.bin" ]; then
  echo "警告: CLIP 模型权重不存在，AI 检索功能将不可用。请先执行 03_prepare_model.sh"
fi
echo "模型目录: $(ls -lh "$MODEL_DIR" 2>/dev/null | head -3 || echo '缺失')"

# ---- 3) 构建前端 ----
echo "===== 构建 Vue 前端 ====="
cd fronted
if [ ! -d node_modules ]; then npm install; fi
npm run build
cd ..

# ---- 4) 构建并启动镜像 ----
echo "===== 构建并启动 Docker Compose ====="
cd deploy
docker compose -p aiwear up -d --build

echo "===== 等待服务稳定（60秒）====="
sleep 60

# ---- 5) 健康检查 ----
echo "===== 健康检查 ====="
docker compose -p aiwear ps
bash scripts/healthcheck.sh || echo "警告: 部分健康检查未通过，请查看日志"

echo ""
echo "部署完成。访问地址: http://$(curl -s ifconfig.me 2>/dev/null || echo '<ECS公网IP>'):8080/"
echo "查看日志: docker compose -p aiwear logs -f aiwear-web-back"
