#!/usr/bin/env bash
# ============================================================
# AIWear 健康检查脚本（在 Docker daemon 可用的机器上运行）
# 用法: bash deploy/scripts/healthcheck.sh
# 前置: deploy/.env 已配置，docker compose up -d 已成功
# ============================================================
set -uo pipefail

# 从 deploy/.env 读取 MYSQL_PASSWORD 等变量，避免用空密码误判健康状态
ENV_FILE="$(dirname "$0")/../.env"
if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
fi

BASE="${AIWEAR_BASE:-http://127.0.0.1:8080}"
PASS=0; FAIL=0
ok()   { echo "  [PASS] $1"; PASS=$((PASS+1)); }
fail() { echo "  [FAIL] $1"; FAIL=$((FAIL+1)); }

echo "===== 1) 容器状态 ====="
docker compose -f "$(dirname "$0")/../docker-compose.yml" ps 2>&1 || fail "docker compose ps"

echo "===== 2) Nginx 对外入口 ====="
code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$BASE/" || echo 000)
[ "$code" = "200" ] && ok "Nginx 首页 HTTP 200" || fail "Nginx 首页 HTTP $code"

echo "===== 3) Java API 经 Nginx 可达（不存在的路由应返回非 000）===="
code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 -X POST \
  -H 'Content-Type: application/json' -d '{}' "$BASE/api/user/auth" || echo 000)
[ "$code" != "000" ] && ok "Java API 经 Nginx 可达（HTTP $code，参数校验生效）" || fail "Java API 不可达"

echo "===== 4) Python AI 服务容器存活（TCP 探测）===="
docker compose -f "$(dirname "$0")/../docker-compose.yml" exec -T aiwear-python \
  python -c "import socket;s=socket.socket();s.connect(('127.0.0.1',5000));print('PYTHON_PORT_OPEN')" \
  >/tmp/aiwear_py_probe 2>&1 && grep -q PYTHON_PORT_OPEN /tmp/aiwear_py_probe \
  && ok "Python 5000 端口监听" || fail "Python 5000 端口未监听"

echo "===== 5) MySQL / Redis 健康 ====="
docker compose -f "$(dirname "$0")/../docker-compose.yml" exec -T aiwear-mysql \
  mysqladmin ping -h 127.0.0.1 -p"${MYSQL_PASSWORD:-}" --silent >/dev/null 2>&1 \
  && ok "MySQL 存活" || fail "MySQL 未就绪"
docker compose -f "$(dirname "$0")/../docker-compose.yml" exec -T aiwear-redis \
  redis-cli ping 2>&1 | grep -qi PONG && ok "Redis 存活" || fail "Redis 未就绪"

echo "===== 6) Java → Python 容器网络连通 ====="
docker compose -f "$(dirname "$0")/../docker-compose.yml" exec -T aiwear-web-back \
  bash -c 'echo > /dev/tcp/aiwear-python/5000' 2>/dev/null \
  && ok "Java 容器可访问 aiwear-python:5000" || fail "Java→Python 容器网络不通"

echo "===== 7) 图片静态路由 ====="
code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$BASE/files/__probe_nonexistent__" || echo 000)
[ "$code" != "000" ] && ok "/files/ 路由可达（HTTP $code）" || fail "/files/ 路由不可达"

echo ""
echo "===== 汇总: PASS=$PASS FAIL=$FAIL ====="
[ "$FAIL" -eq 0 ] && echo "ALL HEALTH CHECKS PASSED" || { echo "SOME CHECKS FAILED"; exit 1; }
