# AIWear S3-1：Java 与 Python 独立 Docker 镜像实施报告

生成时间：2026-12-07
模式：镜像文件实施 + 静态验证。**镜像实际构建未能执行**（Docker daemon 不可用，详见第七节），所有未执行项均如实标注，未伪造任何结果。

---

## 一、新增和修改的文件

| # | 文件 | 操作 | 说明 |
|---|---|---|---|
| 1 | `AIWear/Dockerfile` | **新增** | Java 多阶段镜像（Maven+JDK17 构建 → JRE17 运行） |
| 2 | `AIWear/.dockerignore` | **新增** | 排除 target/.git/.idea/local-oss/uploads/data/密钥等 |
| 3 | `AIWearPython/Dockerfile` | **新增** | Python 3.13 slim 镜像，CPU Torch + gunicorn 单 worker |
| 4 | `AIWearPython/.dockerignore` | **新增** | 排除 .env/.venv/models/data/日志/IDE 等 |
| 5 | `AIWearPython/requirements.txt` | **修改** | 仅追加一行 `gunicorn==23.0.0`（固定版本），其余 12 行未动 |

未修改:任何 Java 业务代码、`application.yml`、Nginx 配置、Docker Compose、`server.py`、模型/数据/图片目录。

**存储目录保护声明**（仅只读记录，未移动/删除/修改任何文件）：
- `AIWear/local-oss`：5 个文件，2.3M
- `AIWear/uploads`：2 个文件，356K
- `AIWearPython/models`：25 个文件，1.2G
- `data`：192 个文件，211M

---

## 二、两个 Dockerfile 完整内容

### 2.1 `AIWear/Dockerfile`
```dockerfile
# ============================================================
# AIWear Java 后端镜像（多阶段构建）
# 阶段1: Maven + Java 17 编译打包
# 阶段2: Java 17 JRE 运行 fat jar
# 注意: 不写入任何密钥；密钥全部由容器运行时环境变量注入
# ============================================================
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
# 先只复制 pom.xml，利用 Docker 层缓存加速依赖下载
COPY pom.xml .
RUN mvn -q dependency:go-offline -DskipTests
# 再复制源码并打包（跳过测试，测试在 CI/本地单独执行）
COPY src ./src
RUN mvn -q clean package -DskipTests

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/AIWear-1.0-SNAPSHOT.jar /app/app.jar
# 预创建存储目录，便于运行时挂载 Volume（不放入任何图片数据）
RUN mkdir -p /app/local-oss /app/uploads
EXPOSE 8081
# JVM 内存可按服务器规格通过 JAVA_TOOL_OPTIONS 覆盖
ENTRYPOINT ["java", "-Xms512m", "-Xmx1g", "-jar", "/app/app.jar"]
```

### 2.2 `AIWearPython/Dockerfile`
```dockerfile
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
```

---

## 三、实际镜像构建命令

**未能执行**。计划执行的命令如下（供 daemon 可用时运行）：
```bash
cd E:/PythonProject/PythonProject/AIWear
docker build -t aiwear-back:1.0 -f AIWear/Dockerfile AIWear/
docker build -t aiwear-python:1.0 -f AIWearPython/Dockerfile AIWearPython/
```
未执行原因:Docker daemon 不可用（见第七节）。

---

## 四、镜像大小

**无法获取**（镜像未构建）。基于依赖体积的**估算**（非实测，仅供参考）：
- Java 镜像：约 250–350MB（JRE17 基础 + 46M fat jar）
- Python 镜像：约 2–3GB（python:3.13-slim + CPU torch 约 549M 安装体积 + langchain/deepagents/transformers 等；不含 1.2G 模型）

---

## 五、实际 Python / Torch / Gunicorn 版本

来自本地现有 `.venv` 实测（镜像期望复现同一组合；镜像内版本因未构建无法实测）：

| 组件 | 本地实测版本 | 镜像 Dockerfile 锁定 |
|---|---|---|
| Python | 3.13.17 | `python:3.13-slim`（3.13 系列） |
| Torch | 2.15.0+cpu（`cuda.is_available()=False`） | `torch==2.15.0` 从 CPU 索引安装 |
| Transformers | 5.22.2 | requirements 锁定 5.22.2 |
| DeepAgents | 0.7.34 | requirements 锁定 0.7.34 |
| LangChain-Core | 1.7.6 | requirements 锁定 1.7.6 |
| Gunicorn | 本地未安装（本次新增） | requirements 锁定 **23.0.0** |

---

## 六、测试命令和真实结果

### 已执行（静态验证，均通过）
| # | 检查项 | 命令/方式 | 真实结果 |
|---|---|---|---|
| 1 | Docker CLI 版本 | `docker --version` | ✅ Docker 29.9.2（CLI 可用） |
| 2 | gunicorn 版本存在性 | 查询 PyPI JSON | ✅ 23.0.0 存在（latest 为 27.0.1，本项目固定 23.0.0 不追新） |
| 3 | torch CPU wheel 可用性 | 查询 PyTorch CPU 索引 | ✅ 存在 `torch-2.15.0+cpu-cp313-cp313-manylinux_2_28_x86_64.whl`，与 Python 3.13 匹配 |
| 4 | requirements 不替换 torch | `pip install --dry-run -r requirements.txt` | ✅ 仅 `Would install gunicorn-23.0.0`，无 torch/CUDA/nvidia 条目，证明 CPU torch 单一来源不被破坏 |
| 5 | server.py 本地文件依赖 | grep 检查 | ✅ 发现隐藏依赖：`create_deep_agent(skills=["/skills/"])` 硬编码绝对路径 → Dockerfile 已 `COPY skills /skills/`（未只复制 server.py） |
| 6 | Dockerfile 关键指令 | grep 校验 | ✅ Java/Python 指令符合要求（见第二节） |
| 7 | 配置文件无真实密钥 | grep 扫描 5 个配置文件 | ✅ 无密钥 |
| 8 | 本地版本记录 | Python 脚本 | ✅ 见第五节 |

### 未能执行（Docker daemon 不可用，非伪造）
| Java 镜像验收项 | 状态 |
|---|---|
| 1. Docker 构建成功 | ❌ 未执行（daemon 不可用） |
| 2. 镜像内 Java 版本为 17 | ❌ 未执行 |
| 3. Jar 存在且能启动 | ❌ 未执行（本地此前已验证 fat jar 可启动，但非镜像内） |
| 4. 不包含真实密钥 | ⚠️ 仅静态确认（Dockerfile + .dockerignore 无密钥，未做镜像层扫描） |
| 5. 不包含原始图片数据 | ⚠️ 仅静态确认（.dockerignore 排除 local-oss/uploads，未做镜像内扫描） |

| Python 镜像验收项 | 状态 |
|---|---|
| 1. Docker 构建成功 | ❌ 未执行 |
| 2. Python 版本符合要求 | ⚠️ 仅确认基础镜像标签 python:3.13-slim（未实测镜像内） |
| 3. Torch 能 import | ⚠️ 本地 venv 已验证，镜像内未验证 |
| 4. cuda.is_available() 为 False | ⚠️ 本地 venv 已验证 False，镜像内未验证 |
| 5. Transformers 能 import | ⚠️ 本地 venv 已验证，镜像内未验证 |
| 6. server 模块能 import | ⚠️ 本地 venv 已验证，镜像内未验证 |
| 7. Gunicorn 能启动并监听 5000 | ❌ 未执行 |
| 8. 镜像无 .env/模型/venv | ⚠️ 仅静态确认（.dockerignore 已排除，未做镜像内扫描） |

---

## 七、镜像内容敏感信息扫描

**镜像未构建，无法对镜像层/容器做扫描**。已完成的静态扫描：
- 5 个新增/修改配置文件中无真实密钥 ✅
- `AIWearPython/.dockerignore` 排除 `.env`、`.venv`、`models`、`data`、`*.log` ✅
- `AIWear/.dockerignore` 排除 `local-oss`、`uploads`、`data`、`.env*` ✅
- `requirements.txt` 不含 torch/CUDA/nvidia 包 ✅

待镜像构建成功后需补做的扫描命令（供后续执行）：
```bash
docker run --rm aiwear-back:1.0 sh -c 'find / -name ".env" -o -name "*.jpg" -o -name "*.png" 2>/dev/null'
docker run --rm aiwear-python:1.0 sh -c 'python -c "import torch; print(torch.__version__, torch.cuda.is_available())"'
docker run --rm aiwear-python:1.0 sh -c 'find / -name ".env" -o -name "*.bin" -o -name "*.msgpack" 2>/dev/null'
```

---

## 八、尚未解决的问题

1. **【阻塞】Docker daemon 不可用**：Docker 29.9.2 CLI 已安装，`desktop-linux` 与 `default` 两个上下文的 daemon 管道均不存在；启动 Docker Desktop 的命令被安全策略阻止且不可重试。因此**两个镜像均未实际构建**，第四节镜像大小、第六节 8+8 项镜像内验收全部未能真实执行。需用户在允许的环境（启动 Docker Desktop 或移除安全黑名单）下重新执行构建命令。
2. **镜像内版本未实测**：Python/Torch/Gunicorn 版本仅来自本地 venv，镜像内实际版本需构建后确认。
3. **gunicorn 23.0.0 与依赖链的镜像内兼容性**：本地未装 gunicorn，仅通过 PyPI 确认版本存在 + dry-run 确认可安装；容器内与 langchain/deepagents 共存未实测。
4. **skills 路径依赖**：`server.py` 用 `skills=["/skills/"]` 绝对路径，已通过 `COPY skills /skills/` 满足，但 deepagents 对该目录的读取行为未在容器内验证。
5. **CLIP 模型 Volume 未提供**：镜像按设计不含模型，运行时需挂载模型到 `/models/clip-vit-base-patch16`（留到 S3-2 Compose 阶段）。
6. **`file.upload.dir` 环境变量覆盖**：Java 代码用 `@Value("${file.upload.dir:uploads}")`，但 `application.yml` 未显式声明该键；`FILE_UPLOAD_DIR` 环境变量能否被宽松绑定注入尚未实测（建议后续容器启动验证）。
7. **未做镜像层敏感信息与图片数据扫描**（见第七节，待构建后补做）。
8. **未启动完整 Compose、未连接数据库、未部署**（按本阶段范围）。

---

## 九、结论

S3-1 的**配置文件实施已完成**：两个 Dockerfile 与两个 `.dockerignore` 已按全部技术要求编写，`requirements.txt` 仅补充固定版本 gunicorn 23.0.0；CPU Torch 单一来源策略经 dry-run 验证不会被 requirements 替换；隐藏的 `skills/` 路径依赖已发现并正确处理。**但镜像构建因 Docker daemon 不可用而未能执行**，所有镜像内验收项均如实标注为未执行/仅静态确认，无伪造结果。等待用户在可用 Docker 环境中完成构建与验收。
