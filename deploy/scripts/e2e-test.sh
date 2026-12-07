#!/usr/bin/env bash
# ============================================================
# AIWear 端到端测试脚本（Docker daemon 可用时运行）
# 使用独立测试数据：专用测试邮箱 + 临时图片，绝不触碰现有用户数据。
# 用法: bash deploy/scripts/e2e-test.sh
# 注意: AI 生成类接口（edit/merge）需要真实 DASHSCOPE_API_KEY，
#       未配置时会跳过并标注 SKIP，不伪造通过结果。
# ============================================================
set -uo pipefail

BASE="${AIWEAR_BASE:-http://127.0.0.1:8080}"
TEST_EMAIL="e2e_test_$(date +%s)@example.invalid"
PASS=0; FAIL=0; SKIP=0
ok()   { echo "  [PASS] $1"; PASS=$((PASS+1)); }
fail() { echo "  [FAIL] $1"; FAIL=$((FAIL+1)); }
skip() { echo "  [SKIP] $1"; SKIP=$((SKIP+1)); }
code_of() { curl -s -o "$1" -w '%{http_code}' --max-time 120 "${@:2}"; }

TMPDIR_TEST=$(mktemp -d)
trap 'rm -rf "$TMPDIR_TEST"' EXIT

echo "===== T1 用户注册（用户名密码，独立测试账号 $TEST_EMAIL）===="
BODY="$TMPDIR_TEST/t1.json"
code=$(code_of "$BODY" -X POST -H 'Content-Type: application/json' \
  -d "{\"account\":\"$TEST_EMAIL\",\"password\":\"E2eTest@2026\"}" "$BASE/api/user/auth")
echo "  HTTP $code / resp: $(head -c 200 "$BODY")"
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "测试用户注册+登录成功" || fail "注册/登录失败"
TOKEN=$(grep -o '"token":"[^"]*"' "$BODY" | head -1 | cut -d'"' -f4)
[ -n "$TOKEN" ] && ok "获取到 JWT Token" || fail "未获取到 Token"

echo "===== T2 生成独立测试图片 ====="
python - "$TMPDIR_TEST/test.png" <<'PY'
import sys
from PIL import Image, ImageDraw
img = Image.new('RGB', (224, 224), (120, 180, 220))
d = ImageDraw.Draw(img); d.rectangle([50,50,170,170], fill=(220,120,120))
img.save(sys.argv[1])
PY
[ -f "$TMPDIR_TEST/test.png" ] && ok "测试图片已生成" || fail "测试图片生成失败"

echo "===== T3 图片上传（Java→Python 审核→向量→落库→local-oss）===="
BODY="$TMPDIR_TEST/t3.json"
code=$(code_of "$BODY" -X POST -H "Authorization: Bearer $TOKEN" \
  -F "file=@$TMPDIR_TEST/test.png" "$BASE/api/file/upload/image")
echo "  HTTP $code / resp: $(head -c 300 "$BODY")"
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "图片上传成功" || fail "图片上传失败"
IMG_URL=$(grep -o '"ossUrl":"[^"]*"' "$BODY" | head -1 | cut -d'"' -f4)

echo "===== T4 图片读取（/files/ 静态路由）===="
if [ -n "$IMG_URL" ]; then
  READ_URL="$BASE$IMG_URL"; case "$IMG_URL" in http*) READ_URL="$IMG_URL";; esac
  code=$(curl -s -o "$TMPDIR_TEST/read.bin" -w '%{http_code}' --max-time 30 "$READ_URL" || echo 000)
  [ "$code" = "200" ] && ok "图片可通过 /files/ 读取" || fail "图片读取失败 HTTP $code"
else
  skip "无图片 URL，跳过读取测试"
fi

echo "===== T5 我的图片列表 ====="
BODY="$TMPDIR_TEST/t5.json"
code=$(code_of "$BODY" -H "Authorization: Bearer $TOKEN" "$BASE/api/file/my-images")
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "查询我的图片成功" || fail "查询我的图片失败"

echo "===== T6 文搜图（当前实现为关键词匹配，不经过 CLIP 文本编码器）===="
BODY="$TMPDIR_TEST/t6.json"
code=$(code_of "$BODY" -X POST -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/x-www-form-urlencoded' --data 'query=a%20blue%20square' "$BASE/api/file/search")
echo "  HTTP $code / resp: $(head -c 200 "$BODY")"
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "文搜图接口连通（未校验检索结果相关性）" || fail "文搜图失败"

echo "===== T7 历史记录 ====="
BODY="$TMPDIR_TEST/t7.json"
code=$(code_of "$BODY" -H "Authorization: Bearer $TOKEN" "$BASE/api/record/my")
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "查询历史记录成功（数据库读写通）" || fail "历史记录查询失败"

echo "===== T8 AI 编辑（需要真实 DASHSCOPE_API_KEY）===="
if [ "${AIWEAR_HAS_REAL_API_KEY:-0}" = "1" ] && [ -n "$IMG_URL" ]; then
  BODY="$TMPDIR_TEST/t8.json"
  code=$(code_of "$BODY" -X POST -H "Authorization: Bearer $TOKEN" \
    -H 'Content-Type: application/json' \
    -d "{\"image\":\"$IMG_URL\",\"instruction\":\"make it brighter\"}" "$BASE/api/file/edit")
  [ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "AI 编辑成功" || fail "AI 编辑失败"
else
  skip "未配置真实 API Key，跳过 AI 生成类接口（不伪造结果）"
fi

echo "===== T9 登出（删除 Redis 会话键；会话比对使旧 JWT 立即失效）===="
BODY="$TMPDIR_TEST/t9.json"
code=$(code_of "$BODY" -X POST -H "Authorization: Bearer $TOKEN" "$BASE/api/user/logout")
[ "$code" = "200" ] && grep -q '"code":200' "$BODY" && ok "登出接口成功（旧 Token 失效由 JwtUtilTest 覆盖，E2E 未实机验证）" || fail "登出失败"

echo ""
echo "===== 汇总: PASS=$PASS FAIL=$FAIL SKIP=$SKIP ====="
echo "说明: 测试数据为独立测试账号 $TEST_EMAIL 与临时图片，脚本退出时自动清理临时文件。"
echo "      数据库/存储中的测试账号与图片为隔离数据，不影响原有用户数据。"
[ "$FAIL" -eq 0 ] && echo "ALL EXECUTED TESTS PASSED" || { echo "SOME TESTS FAILED"; exit 1; }
