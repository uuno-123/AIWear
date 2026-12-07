#!/usr/bin/env bash
# ============================================================
# AIWear CLIP 模型准备脚本（在 ECS 上执行）
# 模型约 1.2G，不在 Git 仓库中，需单独准备。
# 方案 A：从本地已有模型 rsync/scp 上传（最快，推荐）
# 方案 B：从 HuggingFace 下载（需网络，可能较慢）
# 用法: sudo bash 03_prepare_model.sh [local|hf]
# ============================================================
set -euo pipefail
MODE="${1:-local}"
MODEL_DIR="/opt/aiwear/AIWearPython/models/clip-vit-base-patch16"
mkdir -p "$MODEL_DIR"

NEED_FILES="config.json pytorch_model.bin preprocessor_config.json tokenizer.json tokenizer_config.json vocab.json merges.txt special_tokens_map.json"

check_model() {
  for f in $NEED_FILES; do [ -f "$MODEL_DIR/$f" ] || return 1; done
  echo "[OK] 模型文件齐全"; du -sh "$MODEL_DIR"; return 0
}

if check_model 2>/dev/null; then
  echo "模型已就绪，无需操作"; exit 0
fi

if [ "$MODE" = "hf" ]; then
  echo "===== 从 HuggingFace 下载 CLIP 模型 ====="
  pip install -q huggingface_hub 2>/dev/null || pip3 install -q huggingface_hub
  python3 - <<'PY'
from huggingface_hub import snapshot_download
snapshot_download(repo_id="openai/clip-vit-base-patch16",
                  local_dir="/opt/aiwear/AIWearPython/models/clip-vit-base-patch16",
                  allow_patterns=["config.json","pytorch_model.bin","preprocessor_config.json",
                                  "tokenizer.json","tokenizer_config.json","vocab.json",
                                  "merges.txt","special_tokens_map.json"])
PY
else
  echo "===== 本地上传模式（请在本地机器执行以下命令，而非 ECS）====="
  echo "在本地 Windows/PowerShell 执行："
  echo "  scp -r E:/PythonProject/PythonProject/AIWear/AIWearPython/models/clip-vit-base-patch16 <user>@<ECS_IP>:$MODEL_DIR/.."
  echo ""
  echo "或用 rsync（需先安装）："
  echo "  rsync -avz E:/PythonProject/PythonProject/AIWear/AIWearPython/models/ <user>@<ECS_IP>:/opt/aiwear/AIWearPython/models/"
  echo ""
  echo "上传完成后重新运行: sudo bash 03_prepare_model.sh local"
  exit 0
fi

check_model || { echo "错误: 模型文件不完整"; exit 1; }
