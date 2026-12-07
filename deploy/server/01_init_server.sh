#!/usr/bin/env bash
# ============================================================
# AIWear 阿里云 ECS 服务器初始化脚本（Linux，仅需 sudo 运行一次）
# 作用：安装 Docker Engine + Compose 插件，创建目录与 swap
# 用法: sudo bash 01_init_server.sh
# ============================================================
set -euo pipefail

echo "===== [1/5] 系统更新与基础工具 ====="
if command -v apt-get >/dev/null 2>&1; then       # Debian / Ubuntu
  apt-get update -y && apt-get install -y curl git vim unzip tar openssl ca-certificates
elif command -v yum >/dev/null 2>&1; then         # CentOS / Alibaba Cloud Linux
  yum update -y && yum install -y curl git vim unzip tar openssl ca-certificates
else
  echo "未识别包管理器，请手动安装 curl/git"; exit 1
fi

echo "===== [2/5] 安装 Docker Engine（官方脚本）====="
if ! command -v docker >/dev/null 2>&1; then
  curl -fsSL https://get.docker.com | sh
else
  echo "Docker 已安装: $(docker --version)"
fi
systemctl enable --now docker

echo "===== [3/5] 安装 Compose 插件 ====="
if ! docker compose version >/dev/null 2>&1; then
  mkdir -p /usr/local/lib/docker/cli-plugins
  ARCH=$(uname -m); case "$ARCH" in x86_64) A=x86_64;; aarch64) A=aarch64;; *) A=x86_64;; esac
  curl -SL "https://github.com/docker/compose/releases/latest/download/docker-compose-linux-$A" \
    -o /usr/local/lib/docker/cli-plugins/docker-compose
  chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
fi
docker compose version

echo "===== [4/5] 创建 swap（内存不足时兜底，4G 以下强烈建议）====="
if [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo "已创建 2G swap"
else
  echo "swap 已存在"
fi

echo "===== [5/5] 创建项目目录 ====="
mkdir -p /opt/aiwear && echo "项目目录: /opt/aiwear"

echo ""
echo "初始化完成。下一步：将项目 clone 到 /opt/aiwear，然后执行 02_deploy.sh"
echo "提示：模型文件(约1.2G)不在 Git 中，需单独传输，见 03_prepare_model.sh"
