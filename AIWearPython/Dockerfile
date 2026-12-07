# ============================================================
# AIWear Python Flask AI 服务镜像
# 基础: Python 3.13 Linux slim
# Torch: 仅从 PyTorch CPU 索引安装，绝不安装 CUDA 版本
# 模型: 不打进镜像，运行时通过 Volume 挂载到 /models
# 密钥: 不打进镜像，运行时通过环境变量注入
# ============================================================
FROM python:3.13-slim

WORKDIR /app

# 1) 单独安装 CPU 版 Torch（唯一、可复现的安装来源）
#    使用官方 CPU 索引，wheel 名带 +cpu，不会引入任何 CUDA 依赖
RUN pip install --no-cache-dir \
      --index-url https://download.pytorch.org/whl/cpu \
      torch==2.15.0

# 2) 安装其余依赖
#    注意: torch 故意不写入 requirements.txt，避免 pip 从默认 PyPI
#    重新解析并替换成 CUDA 版本；此处 pip 不会降级已满足的 torch
COPY requirements.txt /app/requirements.txt
RUN pip install --no-cache-dir -r /app/requirements.txt

# 3) 复制业务代码
#    server.py 内 create_deep_agent(skills=["/skills/"]) 使用绝对路径，
#    因此必须把 skills 目录复制到根目录 /skills/，不能只复制 server.py
COPY server.py /app/server.py
COPY skills /skills/

# 4) 运行时环境
#    模型目录由 Volume 挂载；监听 0.0.0.0:5000；关闭 debug
ENV FLASK_HOST=0.0.0.0 \
    FLASK_PORT=5000 \
    FLASK_DEBUG=0 \
    CLIP_MODEL_DIR=/models/clip-vit-base-patch16 \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

EXPOSE 5000

# 5) 生产启动: gunicorn 单 worker（CLIP 模型为进程内单例，多 worker 会重复加载）
#    --timeout 放宽以适配 AI 图像生成长耗时；本阶段用 TCP 探测，不加 /health 接口
CMD ["gunicorn", "-w", "1", "-k", "gthread", "--threads", "4", \
     "--timeout", "300", "--graceful-timeout", "300", \
     "-b", "0.0.0.0:5000", "server:app"]
