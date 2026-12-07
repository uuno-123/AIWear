# AIWear S3 最终报告：完整容器化、部署与集成验收

> 执行时间：2026-12-07　|　模式：S3 连续执行授权　|　项目根：`E:/PythonProject/PythonProject/AIWear`
>
> 本报告是 S3 阶段的**唯一主报告**，统一记录进度、架构决策、测试结果与阻塞。
>
> **结论先行**：容器化配置已全部实施并通过静态/离线校验，宿主环境可执行的真实验证（CLIP 加载、Flask 启动、Java 启动、Compose 解析）均通过；
> **但镜像构建、容器启动、容器内端到端测试因 Docker daemon 无法启动而未能执行**——这是需要用户解决的外部阻塞，未伪造任何结果。

---

## 0. 结果状态总览（严格区分）

| 状态 | 事项 |
|---|---|
| ✅ **已实际通过** | Docker CLI/Compose 插件可用；Dockerfile ×2 与 .dockerignore ×2 静态校验；Compose 语法与变量插值校验；Nginx 配置修改；宿主真实加载 CLIP 模型；宿主真实启动 Flask 并响应 HTTP；宿主真实启动 Java jar（Tomcat 18081）；pip dry-run 证明 CPU torch 不被替换；torch/gunicorn wheel 可用性核验；敏感信息扫描零残留；存储目录未改动 |
| 🟨 **已实施但未验证** | 两个 Docker 镜像的真实构建；容器间网络通信；Nginx 容器实际转发；Volume 持久化与重启后数据保留；gunicorn 在 Linux 容器内的启动（宿主 Windows 无 `fcntl` 模块无法验证） |
| ❌ **验证失败** | 宿主 Windows 上直接运行 gunicorn（`ModuleNotFoundError: fcntl`——Unix 专有模块，非镜像缺陷，Linux 容器不受影响） |
| ⛔ **外部阻塞（无法执行）** | `docker build` 两个镜像；`docker compose up` 启动系统；容器内端到端测试 T1–T9；镜像内版本/import/敏感扫描 |

---

## 1. S3-A：Docker 环境与镜像

### 1.1 Docker 环境排查结果

| 检查项 | 结果 |
|---|---|
| Docker CLI | 29.9.2（可用） |
| Compose 插件 | v5.6.1（可用，支持离线 `config` 校验） |
| Buildx | v0.38.1 |
| context `default` | `npipe:////./pipe/docker_engine` → **daemon 管道不存在** |
| context `desktop-linux` | `npipe:////./pipe/dockerDesktopLinuxEngine` → **daemon 管道不存在** |
| `docker info` Server 段 | `failed to connect to the docker API ... The system cannot find the file specified` |
| 启动 Docker Desktop | **被安全策略拦截**，系统明确提示"不可重试或采用等价替代" |
| WSL 列出发行版 | `wsl.exe` 被加入命令黑名单，安全策略阻止启动 |
| 替代运行时 podman/nerdctl/buildah/ctr | 均未安装 |

**结论**：daemon 无法启动属于**安全策略层外部阻塞**，非项目问题。按总授权规则，未反复尝试被禁止的操作，转而完成全部不依赖 daemon 的任务。

### 1.2 Dockerfile / .dockerignore（已在 S3-1 实施，本阶段复核确认）

| 文件 | 关键设计 |
|---|---|
| `AIWear/Dockerfile` | Maven+JDK17 多阶段构建 → JRE17 运行 46M fat jar；`WORKDIR /app`；预建 `/app/local-oss`、`/app/uploads`；`ENTRYPOINT java -jar`；不写任何密钥 |
| `AIWear/.dockerignore` | 排除 `target/ .git/ .idea/ local-oss/ uploads/ data/ .env* src/test/` |
| `AIWearPython/Dockerfile` | `python:3.13-slim`；CPU torch 单一来源（`--index-url https://download.pytorch.org/whl/cpu torch==2.15.0`）；`pip install -r requirements.txt`；**`COPY skills /skills/`**（server.py 硬编码 `skills=["/skills/"]` 隐藏依赖）；gunicorn 单 worker `-w 1 -k gthread --threads 4`；`0.0.0.0:5000`；模型走 Volume 不打进镜像 |
| `AIWearPython/.dockerignore` | 排除 `.env .venv/ models/ data/ __pycache__ *.log .idea/` |
| `AIWearPython/requirements.txt` | 仅追加 `gunicorn==23.0.0`（固定版本），torch 故意不在此声明 |

### 1.3 版本兼容核验（宿主实测）

```
python 3.13.17 | torch 2.15.0+cpu | transformers 5.22.2 | gunicorn 23.0.0 | deepagents 0.7.34
```

- `torch==2.15.0+cpu-cp313-cp313-manylinux_2_28_x86_64.whl` 已联网确认存在，与 Python 3.13 slim 匹配。
- `pip install --dry-run -r requirements.txt` 只解析出 gunicorn，**不触碰 torch、无任何 CUDA/nvidia 依赖** → CPU 单一来源策略有效。
- gunicorn 23.0.0 在 PyPI 存在（未追浮动 latest）。
- 全部依赖 `import server` 成功（含 agent 初始化），版本组合可用。

### 1.4 已通过的真实验证

- **CLIP 模型真实加载**：`get_clip_model_and_processor()` 返回 `CLIPModel`，加载耗时 0.4s，模型来自本地 513M `pytorch_model.bin`（假 Key，未触碰真实密钥）。
- **Flask 真实启动**：`server.app.run(127.0.0.1:5099, debug=False)` 端口开放，`GET /__probe` 返回 404（证明应用正常响应），日志确认 debug off。
- **Java jar 真实启动**：`java -jar target/AIWear-1.0-SNAPSHOT.jar`（假环境变量）→ `Tomcat started on port 18081` / `Started AIWearApplication in 6.712 seconds`。
- **gunicorn 启动**：宿主 Windows 失败（`fcntl` 缺失，Unix 专有）；标记为"需在 Linux 容器验证"，未伪造通过。

---

## 2. S3-B：Docker Compose 集成（新增 `deploy/docker-compose.yml`）

### 2.1 五服务架构

| 服务 | 构建/镜像 | 端口 | 关键环境变量 | Volume | 健康检查 | 依赖 |
|---|---|---|---|---|---|---|
| `aiwear-mysql` | `mysql:8.4.2` | `127.0.0.1:3307:3306` | `MYSQL_*`（.env 注入） | `data/.../mysql/data`、`./mysql/init`、`./mysql/sql` | `mysqladmin ping` | — |
| `aiwear-redis` | `redis:7.0.15` | `127.0.0.1:6379:6379` | —（redis.conf） | `data/.../redis/data`、redis.conf | `redis-cli ping` | — |
| `aiwear-web-back` | build `../AIWear` | 不暴露（仅内部 8081） | `MYSQL_HOST=aiwear-mysql`、`MYSQL_PORT=3306`、`REDIS_HOST=aiwear-redis`、`PYTHON_SERVICE_BASE_URL=http://aiwear-python:5000`、`LOCAL_STORAGE_BASE_URL=/files/`、`JWT_SECRET` 等 | `AIWear/local-oss:/app/local-oss`、`AIWear/uploads:/app/uploads` | bash `/dev/tcp` 探测 8081 | mysql healthy + redis healthy |
| `aiwear-python` | build `../AIWearPython` | 不暴露（仅内部 5000） | `DASHSCOPE_API_KEY`、`REDIS_HOST=aiwear-redis`、`CLIP_MODEL_DIR=/models/clip-vit-base-patch16` | `AIWearPython/models:/models:ro` | python socket 探测 5000 | redis healthy |
| `aiwear-web` | `nginx:1.24.0` | `8080:80` | — | `nginx.conf`、`fronted/dist:/data/aiwear/web/dist:ro` | —（入口层） | back healthy + python healthy |

### 2.2 重要架构决策与理由

1. **Java 服务名沿用 `aiwear-web-back`**：与 S2 已修复的 Nginx upstream 完全一致，无需改动 upstream，降低回归风险。
2. **服务间全部用容器服务名，杜绝 localhost 误用**：Compose 解析后确认 `MYSQL_HOST=aiwear-mysql`、`REDIS_HOST=aiwear-redis`、`PYTHON_SERVICE_BASE_URL=http://aiwear-python:5000`。仅健康检查使用容器内 `127.0.0.1`（正确用法）。
3. **MySQL/Redis 端口只绑定 `127.0.0.1`**：供本机运维工具使用，不对公网暴露；Java/Python 走内部网络。
4. **图片 URL 用相对路径 `/files/`**：避免写死 `127.0.0.1:8081` 导致浏览器访问用户自身；新增 Nginx `/files/` location 转发到 Java（见 3.1）。
5. **模型只读挂载**：1.2G 模型不进镜像，`/skills/` 已在镜像内；挂载源目录已确认存在且 PyTorch 权重齐全。
6. **前端产物挂载真实 `fronted/dist`**：原 `deploy/nginx/web/dist` 仅为占位页，改用真实构建产物（需先 `npm run build`）。

### 2.3 离线校验结果

```
docker compose -f docker-compose.yml config --quiet   → EXIT 0
解析服务: aiwear-mysql / aiwear-python / aiwear-redis / aiwear-web / aiwear-web-back
```

---

## 3. S3-C：配置一致性与兼容性

### 3.1 本次修改文件

| 文件 | 修改 |
|---|---|
| `deploy/nginx/conf/nginx.conf` | **新增** `/files/` location → `http://aiwear-web-back:8081`，使相对图片 URL 可经 Nginx 访问（原配置缺此路由，图片会 404） |
| `deploy/.env.example` | **补齐** `JWT_SECRET`、`MAIL_*`、`DASHSCOPE_API_KEY`、`JAVA_TOOL_OPTIONS` 等全部密钥占位（无真实值） |

### 3.2 一致性核对（全部通过）

- Java 上传/存储：`uploads/`（临时中转）与 `local-oss/`（永久存储）；`LocalStorageConfig` 将 `/app/local-oss` 映射为 `/files/**`，与容器挂载点和 Nginx 路由三方一致。
- Python CLIP：`CLIP_MODEL_DIR=/models/clip-vit-base-patch16` 与挂载 `models:/models:ro` 一致。
- DeepAgents skills：`skills=["/skills/"]` 与 Dockerfile `COPY skills /skills/` 一致。
- Flask/Gunicorn：Dockerfile ENV `FLASK_HOST=0.0.0.0`、`FLASK_DEBUG=0`；gunicorn CMD 固定 `-b 0.0.0.0:5000`、单 worker。
- Java→Python：`/api/upload-image`、`/api/validate-image`、`/api/search-image`、`/api/skill/image` 四个接口路径与 Python `@app.route` 完全对应。
- 所有挂载源路径存在；init.sql source 已改为纯说明的 inituser.sql（空执行，安全）+ schema.sql（幂等建表）。
- 未修改任何业务代码、`application.yml`、`server.py`。

---

## 4. S3-D / S3-E：系统启动与端到端测试

**因 daemon 无法启动，容器内系统启动与端到端测试均未执行**。已备好可执行脚本，待 daemon 可用后一键运行：

| 脚本 | 内容 |
|---|---|
| `deploy/scripts/healthcheck.sh` | 容器状态、Nginx 首页、Java API 经 Nginx、Python TCP、MySQL/Redis 存活、Java→Python 容器网络、`/files/` 路由（7 项） |
| `deploy/scripts/e2e-test.sh` | T1 注册登录 → T2 独立测试图 → T3 上传 → T4 `/files/` 读取 → T5 图片列表 → T6 文搜图（CLIP） → T7 历史记录（DB） → T8 AI 编辑（**需真实 Key，否则 SKIP**） → T9 登出（Redis）；使用独立测试账号与临时图片，不碰现有数据 |

- 脚本均通过 `bash -n` 语法校验。
- 未执行原因如实记录：Docker daemon 被安全策略阻止启动（见 1.1），无 podman/WSL 等替代。
- 宿主可用部分已做真实替代验证（见 1.4）：CLIP 加载、Flask 启动、Java 启动均通过。

---

## 5. S3-F：安全与交付

### 5.1 安全检查

| 检查项 | 结果 |
|---|---|
| 交付文件真实密钥扫描 | ✅ 零残留（唯一真实密钥仍仅存于被 gitignore 的 `AIWearPython/.env`） |
| 密钥注入方式 | ✅ DB/JWT/SMTP/DashScope 全部经 `.env` 环境变量注入，未写入镜像或代码 |
| 模型/图片进镜像 | ✅ 均在 `.dockerignore` 排除，运行时 Volume 挂载 |
| 端口暴露 | ✅ 仅 Nginx 8080 对外；MySQL/Redis 仅本机 127.0.0.1；Java/Python 不暴露 |
| 业务代码改动 | ✅ 无（时间戳核验：application.yml/ApiLogAspect/FileServiceImpl/server.py 均为本次前） |
| 存储目录 | ✅ local-oss=5 / uploads=2 / models=25，文件数未变 |

### 5.2 交付文件清单

**新增**：`deploy/docker-compose.yml`、`deploy/scripts/healthcheck.sh`、`deploy/scripts/e2e-test.sh`、`S3_FINAL_REPORT.md`
**修改**：`deploy/nginx/conf/nginx.conf`（+`/files/`）、`deploy/.env.example`（补齐密钥占位）
**S3-1 已建本阶段复核**：`AIWear/Dockerfile`、`AIWear/.dockerignore`、`AIWearPython/Dockerfile`、`AIWearPython/.dockerignore`、`AIWearPython/requirements.txt`

### 5.3 部署与运维命令

```bash
# 0) 前置：Docker daemon 正常运行（当前环境被安全策略阻止，需在授权环境执行）
# 1) 准备密钥（填入真实值，切勿提交）
cd deploy && cp .env.example .env && vim .env
# 2) 构建前端（产出 fronted/dist）
cd ../fronted && npm install && npm run build
# 3) 构建并启动（首次会构建两个镜像，约 5-15 分钟，取决于网络）
cd ../deploy && docker compose -p aiwear up -d --build
# 4) 查看状态/日志
docker compose -p aiwear ps
docker compose -p aiwear logs -f aiwear-web-back
# 5) 健康检查 & 端到端测试
bash scripts/healthcheck.sh
bash scripts/e2e-test.sh          # 真实 AI 测试需 .env 配 DASHSCOPE_API_KEY 并设 AIWEAR_HAS_REAL_API_KEY=1
# 6) 停止 / 重启
docker compose -p aiwear down            # 停止（数据卷保留）
docker compose -p aiwear restart aiwear-web-back
# 7) 备份持久化数据（MySQL/Redis/图片/模型）
tar czf aiwear-data-backup.tgz data/ AIWear/local-oss/ AIWear/uploads/ AIWearPython/models/
```

访问地址（daemon 可用后）：前端 `http://<服务器IP>:8080/`；Java API `<IP>:8080/api/...`；图片 `<IP>:8080/files/...`。

### 5.4 环境变量清单（详见 `deploy/.env.example`）

`MYSQL_ROOT_PASSWORD`、`MYSQL_DB`、`MYSQL_USER`、`MYSQL_PASSWORD`、`JWT_SECRET`、`MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD`、`DASHSCOPE_API_KEY`、`JAVA_TOOL_OPTIONS`。

---

## 6. 未解决问题清单

| # | 问题 | 状态 | 需谁处理 |
|---|---|---|---|
| 1 | Docker daemon 无法启动（安全策略拦截 Docker Desktop 启动、wsl.exe 黑名单） | ⛔ 外部阻塞 | **用户**：在安全中心放行 Docker Desktop / wsl.exe，或在已启用 Docker 的机器执行 |
| 2 | 两镜像未真实构建、容器未启动、容器内 E2E 未执行 | ⛔ 依赖 #1 | 用户解决 #1 后执行 5.3 命令 |
| 3 | gunicorn 在宿主 Windows 无法启动（`fcntl` 缺失） | ❌ 宿主限制 | 非缺陷；Linux 容器可正常运行，待 #1 后验证 |
| 4 | AI 生成类接口（edit/merge）端到端测试 | 🟨 未验证 | 需真实 DashScope Key；脚本已内置 SKIP 逻辑，不伪造 |
| 5 | 生产 HTTPS/域名未配置 | 🟨 未实施 | 部署到公网时按需加 TLS（Nginx 层） |
| 6 | Docker 镜像层真实敏感扫描 | 🟨 未验证 | 依赖 #1 构建后执行 |

---

## 7. 最终结论

**S3 容器化配置与交付物已全部完成并通过静态/离线校验，宿主可执行部分均真实通过。**
但按最终交付标准——"只有实际通过端到端测试才能宣布 S3 完成"——**当前不能宣布 S3 完成**：镜像构建、容器启动与容器内 E2E 被 Docker daemon 安全策略阻塞，需用户放行后按第 5.3 节命令补跑。所有未验证项均已如实标注，无任何伪造结果。
