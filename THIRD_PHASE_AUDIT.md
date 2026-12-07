# AIWear 第三阶段：Docker 容器化专项审计报告

生成时间：2026-12-07
审计模式：**只读审计**。本次未修改任何现有文件、未创建 Dockerfile、未修改 Compose、未删除或移动模型/数据/上传文件、未连接数据库、未运行迁移、未上传 GitHub、未部署、未输出任何真实密钥或密码。

---

## 〇、直接回答用户六类核心问题（速览）

| # | 问题 | 结论 |
|---|---|---|
| 1 | Java 服务 | ❌ 无 Dockerfile；产物 `AIWear/target/AIWear-1.0-SNAPSHOT.jar`（46M）；需 8+ 环境变量；`LocalStorageConfig` 依赖相对目录；`application.yml` 与 `@Value` 中多处 `127.0.0.1` 在容器内不可达 |
| 2 | Python 服务 | ❌ 无 Dockerfile；依赖基本可在 Linux 安装，但 **torch 未在 requirements.txt 声明**；CPU 版 torch 2.15.0+cpu；模型 1.2G **可 Volume 挂载**；`.env` 含 Windows 绝对路径 `E:\...`；Key 通过 `DASHSCOPE_API_KEY` 注入 |
| 3 | Vue+Nginx | 真实构建目录 `fronted/dist`（4.4M），但 Nginx 挂载的 `deploy/nginx/web/dist` 是**占位页**；`/api/` 已指向 Java（服务名写错）；Python 接口不经 Nginx；同域代理无跨域问题；**缺 `/files/` 图片路由** |
| 4 | MySQL+Redis | Compose 结构基本合理、初始化顺序正确；数据卷能持久化；Redis 已开 AOF；但 Java 未引用容器服务名 |
| 5 | Compose 架构 | 现有仅 3 个中间件服务，缺 Java/Python；服务名与 Nginx 上游不匹配；需重新设计为 5 服务 |
| 6 | 资源需求 | 镜像合计约 4-6GB（Python 最大）；数据/模型卷约 1.4GB；最低 3GB 内存、推荐 6-8GB；CPU 可跑 CLIP（较慢），AI 生成走云端 API 无需 GPU；普通 2核4G 勉强、推荐 4核8G |

---

## 一、当前项目 Docker 化现状

### 1.1 已存在的部署资产
| 文件 | 状态 | 说明 |
|---|---|---|
| `deploy/docker-compose-mid.yml` | 存在 | 仅定义 `aiwear-mysql`、`aiwear-redis`、`aiwear-web`(nginx) 三个服务，**无 Java/Python 服务** |
| `deploy/nginx/conf/nginx.conf` | 存在 | `/api/` → Java；`/` → 静态目录；缺 `/files/` |
| `deploy/mysql/init/init.sql` | 存在 | `source` 两个 SQL（已在前阶段审计） |
| `deploy/mysql/sql/{schema,inituser,migration_add_created_at}.sql` | 存在 | 建表/初始化/迁移脚本 |
| `deploy/redis/conf/redis.conf` | 存在 | AOF 持久化已开启 |
| `deploy/.env.example` | 存在 | 仅 MySQL 变量 |
| `deploy/nginx/web/dist/index.html` | 存在但为**占位页** | 内容："请将前端构建产物 dist 覆盖到此目录" |

### 1.2 完全缺失的资产
- ❌ **没有任何 Dockerfile**（全项目 `find` 确认：`Dockerfile*`、`.dockerfile` 均为 0 个）
- ❌ 没有 Java 服务定义、没有 Python 服务定义
- ❌ 没有多阶段前端构建
- ❌ 没有生产环境 `.env.production`（前端）
- ❌ 没有 gunicorn 等生产 WSGI 配置

### 1.3 各服务现状明细

#### Java 服务
- **Dockerfile**：无
- **打包产物**：`AIWear/target/AIWear-1.0-SNAPSHOT.jar`，46M（Spring Boot fat jar，内嵌 Tomcat）
- **启动命令**（推荐）：`java -jar /app/AIWear-1.0-SNAPSHOT.jar`，可加 `--spring.profiles.active=prod`
- **必需环境变量**（来自 `application.yml`）：`SERVER_PORT`、`MYSQL_HOST/PORT/DB/USER/PASSWORD`、`REDIS_HOST/PORT/DB/TIMEOUT`、`MAIL_HOST/PORT/USERNAME/PASSWORD`、`JWT_SECRET/EXPIRATION_HOURS`、`LOCAL_STORAGE_DIR/BASE_URL/MAX_SIZE`、`PYTHON_SERVICE_BASE_URL`、`MYBATIS_LOG_IMPL`、`MAX_FILE_SIZE/MAX_REQUEST_SIZE`
- **本地路径依赖**：`LocalStorageConfig` 用 `Paths.get(storageDir).toAbsolutePath()` 把 `local-oss` 映射为 `/files/**`；上传目录需 Volume 持久化
- **容器内不可达的 localhost**（关键）：默认值 `MYSQL_HOST=127.0.0.1`、`REDIS_HOST=127.0.0.1`、`PYTHON_SERVICE_BASE_URL=http://127.0.0.1:5000`、`LOCAL_STORAGE_BASE_URL=http://127.0.0.1:8081/files` 全部指向"容器自己"，在容器网络中必然连接失败

#### Python AI 服务
- **Dockerfile**：无
- **Python 版本**：本地 `.venv` 为 3.13；`requirements.txt` 12 个依赖
- **已安装版本实测**：`torch 2.15.0+cpu`（CPU 版，`cuda.is_available()=False`）、`transformers 5.22.2`
- **Linux 兼容性**：依赖均为纯 Python 或有 Linux wheel 的包，**可安装**；但 **torch 未在 requirements.txt 中声明**——`pip install -r requirements.txt` 不会自动装 torch（transformers 不依赖 torch），容器启动会在 `import torch` 处失败。必须显式添加 CPU 版 torch（推荐 `pip install torch --index-url https://download.pytorch.org/whl/cpu`）
- **版本兼容风险**（需实测，不虚构结论）：
  - `langchain-community==0.4.2` 与 `langchain-core==1.7.6` 版本跨度较大，社区包通常配套 core 0.3.x，存在 API 不匹配风险
  - `deepagents==0.7.34` 对 langchain 版本有约束，可能与上述 core 冲突
  - `transformers==5.22.2` 较新，`CLIPModel/CLIPProcessor` 在 5.x 仍保留，但需实测加载本地模型
  - `dashscope==1.25.9` 与代码中 `MultiModalConversation`、`qwen3-vl-plus`/`qwen-image-2.0` 模型名需确认服务端支持
- **模型实际路径**：`AIWearPython/models/clip-vit-base-patch16/`，1.2G；其中 `pytorch_model.bin` 571M、`flax_model.msgpack` 571M。代码用 `CLIPModel.from_pretrained()`（PyTorch），**只需 `pytorch_model.bin`，flax 文件可不带**（可省 571M）
- **Volume 挂载可行性**：✅ 完全可行。代码已支持 `CLIP_MODEL_DIR` 环境变量（第二阶段改为基于 `__file__` 的默认相对路径），挂载模型目录并设 `CLIP_MODEL_DIR=/models/clip-vit-base-patch16` 即可，**无需把 1.2G 打进镜像**
- **Windows 特有依赖**：`server.py` 本身已跨平台（用 `tempfile.gettempdir()`、相对路径）；但本地 `AIWearPython/.env` 中 `CLIP_MODEL_DIR=E:\PythonProject\...` 是 Windows 绝对路径，容器化必须用环境变量覆盖（该文件已被 gitignore，不进仓库）
- **DashScope Key 注入**：代码 `API_KEY = os.getenv("DASHSCOPE_API_KEY")`，通过 Compose `environment` 或 `env_file` 注入即可；**本地 `.env` 含真实 Key，禁止打进镜像**（Dockerfile 需 `.dockerignore` 排除 `.env`/`.venv`/`models`）

#### Vue 前端 + Nginx
- **真实构建目录**：`fronted/dist`（4.4M，`index.html` 引用 `/assets/index-*.js` 绝对路径，适配根路径部署）
- **Nginx 实际挂载**：`deploy/nginx/web/dist`（占位页）——需在执行阶段用 `fronted/dist` 覆盖，或用多阶段构建
- **API 路由**：`/api/` → `http://aiwear-web-back:8081`，前端只调用 Java 接口（`/api/user`、`/api/file`、`/api/record`），Python 接口由 Java 内部调用，**不经 Nginx**——分流逻辑本身正确
- **服务名错误**：Nginx 上游写 `aiwear-web-back`，但 Compose 无此服务（只有 `aiwear-web` 即 nginx 自己）；上线后 `/api/` 必然 502
- **跨域**：前端 `baseURL=/api` 相对路径 + Nginx 同源反向代理，**生产无跨域问题**；开发用 Vite 代理（`PROXY_TARGET`，默认 `localhost:8080`，实际应为 8081）
- **静态资源**：`location /` → `/data/aiwear/web/dist`，与 Compose 挂载 `./nginx/web/dist` 一致；**缺 `/files/` 路由**，Java 返回的图片 URL（`/files/...`）会被当静态资源查找，导致 404

#### MySQL + Redis
- **Compose 合理性**：结构基本合理，MySQL 映射 3307（避开本机 3306）、Redis 6379
- **初始化顺序**：✅ 正确。官方镜像首次启动先建库/建用户/授权，再执行 `/docker-entrypoint-initdb.d/init.sql`（source `inituser.sql` + `schema.sql`）
- **数据卷**：MySQL → `../data/aiwear/mysql/data`（211M），Redis → `../data/aiwear/redis/data`，均能持久化
- **Redis 持久化**：✅ `appendonly yes` + `appendfsync everysec`，AOF 已开启
- **Java 服务名引用**：❌ 未引用。Java 默认用 `127.0.0.1`，容器化必须改为 `aiwear-mysql`、`aiwear-redis`、`aiwear-python`

---

## 二、现有配置的问题（按严重程度）

### 🔴 致命（阻塞容器化运行）
1. **零 Dockerfile**：5 个服务中 4 个（Java/Python/前端/除非官方镜像外）无法构建镜像。
2. **Nginx 上游服务名不存在**：`aiwear-web-back` vs Compose 无此服务 → `/api/` 全量 502。
3. **Java 容器内 localhost 地址**：MySQL/Redis/Python/文件 base-url 默认全是 `127.0.0.1`，容器内指向自身 → 全部连接失败。
4. **Python 缺 torch 依赖声明**：`requirements.txt` 无 torch，容器启动 `import torch` 直接失败。
5. **`LOCAL_STORAGE_BASE_URL` 默认 `http://127.0.0.1:8081/files`**：前端浏览器会访问用户本机 8081，图片必然加载失败；生产必须设为对外域名或改走 Nginx 相对路径。
6. **Nginx 缺 `/files/` 路由**：图片静态资源无法访问。

### 🟠 严重
7. **Nginx 挂载的是占位页**：`deploy/nginx/web/dist` 只有占位 `index.html`，需替换为真实 `fronted/dist`。
8. **Python `.env` Windows 绝对路径**：容器必须用环境变量覆盖 `CLIP_MODEL_DIR`。
9. **上传目录未持久化**：`AIWear/local-oss`、`AIWear/uploads` 未挂载 Volume，容器重建后用户图片丢失。
10. **Flask 内置服务器**：注释已建议生产用 gunicorn，但当前无 gunicorn 依赖与启动命令。
11. **模型 flax 文件冗余**：1.2G 中一半（571M）是 PyTorch 不用的 flax 权重。

### 🟡 一般
12. **前端 `.env.production` 缺失**、Vite 默认 proxy target 写 `localhost:8080`（应为 8081，仅开发影响）。
13. **MySQL healthcheck 命令**用 `${MYSQL_PASSWORD}` 直接展开，密码含特殊字符时需引号处理（已用单引号包裹，基本可用）。
14. **Redis `protected-mode no` + `bind 0.0.0.0`**：容器内可接受，但不要映射端口到公网时暴露（当前 `6379:6379` 对外发布，有风险）。
15. **无统一健康检查**：Java/Python 服务无 healthcheck，`depends_on condition: service_healthy` 无法生效。

---

## 三、推荐的 Docker Compose 架构

### 3.1 服务总览
```
浏览器 ──80/8080──> aiwear-web (Nginx)
                       ├─ /api/*  ──> aiwear-back:8081 (Java) ──┬─> aiwear-mysql:3306
                       ├─ /files/* ──> aiwear-back:8081         ├─> aiwear-redis:6379
                       └─ /       ──> 静态 dist                  └─> aiwear-python:5000
```

### 3.2 各服务设计（执行阶段实施，本次仅设计）

| 服务 | 构建方式 | 端口 | 关键环境变量 | Volume | 健康检查 | 启动依赖 |
|---|---|---|---|---|---|---|
| **aiwear-mysql** | `image: mysql:8.4.2` | `3307:3306` | `MYSQL_ROOT_PASSWORD`、`MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD`（来自 `deploy/.env`） | `mysql-data:/var/lib/mysql`、`./mysql/init:/docker-entrypoint-initdb.d`、`./mysql/sql:/opt/sql` | `mysqladmin ping` | 无 |
| **aiwear-redis** | `image: redis:7.0.15` | 建议**不对外发布**（仅内网），如需调试 `6379:6379` | 无（用 `redis.conf`） | `redis-data:/data`、`./redis/conf/redis.conf:/usr/local/etc/redis/redis.conf` | `redis-cli ping` | 无 |
| **aiwear-back** | `build: ./AIWear`（多阶段：maven 构建 → JRE 运行） | `8081`（仅内网，不映射宿主） | `MYSQL_HOST=aiwear-mysql`、`REDIS_HOST=aiwear-redis`、`PYTHON_SERVICE_BASE_URL=http://aiwear-python:5000`、`LOCAL_STORAGE_BASE_URL=https://<域名>/files`、`JWT_SECRET`、`MAIL_*` 等 | `../data/aiwear/mysql/...` 不用；`./storage:/app/local-oss`（上传持久化） | `curl localhost:8081/actuator/health` 或 TCP 探测 | mysql healthy、redis healthy |
| **aiwear-python** | `build: ./AIWearPython`（python:3.13-slim + CPU torch） | `5000`（仅内网） | `DASHSCOPE_API_KEY`（env_file）、`REDIS_HOST=aiwear-redis`、`CLIP_MODEL_DIR=/models/clip-vit-base-patch16`、`FLASK_HOST=0.0.0.0` | `../AIWearPython/models/clip-vit-base-patch16:/models/clip-vit-base-patch16:ro`、`torch-cache` | `curl localhost:5000/health`（需新增健康接口）或 TCP 探测 | redis healthy |
| **aiwear-web** | `build: ./fronted` 多阶段构建产物，或 `image: nginx:1.24.0` + 挂载 dist | `8080:80`（如服务器 80 空闲可 `80:80`） | 无 | `./nginx/conf/nginx.conf:/etc/nginx/nginx.conf` | Nginx 自带 | 无强依赖（上游不可达返回 502） |

### 3.3 网络与 localhost 原则
- 所有服务加入同一自定义网络 `aiwear_network`，**容器间通信一律用服务名**（`aiwear-mysql`、`aiwear-redis`、`aiwear-python`、`aiwear-back`）。
- **任何容器配置中都不得出现把别的容器地址写成 `127.0.0.1`/`localhost`**；`localhost` 仅指容器自身。
- 只有 `aiwear-web` 和 `aiwear-mysql` 需要映射宿主端口；Java/Python/Redis 建议仅内网可见，减小攻击面。

### 3.4 需要修正的接口契约
- Nginx `/api/` 上游改为 `aiwear-back:8081`（与 Compose 服务名统一）。
- Nginx 新增 `location ^~ /files/ { proxy_pass http://aiwear-back:8081; }`。
- `LOCAL_STORAGE_BASE_URL` 设为对外域名 `https://<域名>/files`（或若能保证同源，改为相对路径方案需改 Java 拼接逻辑——本次不展开）。

---

## 四、需要新增的 Dockerfile 和配置文件清单

| # | 文件 | 用途 | 关键点 |
|---|---|---|---|
| 1 | `AIWear/Dockerfile` | Java 镜像（多阶段） | 阶段1 `maven:3.9-eclipse-temurin-17` 执行 `mvn package -DskipTests`；阶段2 `eclipse-temurin:17-jre` 仅拷贝 jar |
| 2 | `AIWear/.dockerignore` | 排除 `target`、`.git`、`src/test` 等 | 减小构建上下文 |
| 3 | `AIWearPython/Dockerfile` | Python 镜像 | `python:3.13-slim`；**显式安装 CPU torch**；`pip install -r requirements.txt`；`.dockerignore` 排除 `.env`/`.venv`/`models` |
| 4 | `AIWearPython/.dockerignore` | 排除密钥/大模型/venv | 防止 1.2G 模型和真实 Key 进镜像 |
| 5 | `AIWearPython/requirements.txt`（修改） | 补 `torch`、`gunicorn` | torch 用 CPU 索引安装 |
| 6 | `fronted/Dockerfile`（可选） | 前端多阶段构建 | `node:22-alpine` build → `nginx:1.24-alpine` 托管 dist |
| 7 | `deploy/nginx/conf/nginx.conf`（修改） | 修正上游服务名 + 增加 `/files/` | 见 3.4 |
| 8 | `deploy/.env.example`（扩充） | 补齐 Java/Python 变量占位 | 只放占位值，不放真实密钥 |
| 9 | `docker-compose.yml`（根或 deploy，新建） | 5 服务完整编排 | 替代/扩展 `docker-compose-mid.yml` |

---

## 五、预计需要修改的现有文件清单

| 文件 | 修改内容 | 是否业务代码 |
|---|---|---|
| `deploy/nginx/conf/nginx.conf` | 上游 `aiwear-web-back` → `aiwear-back`；新增 `/files/` location | 否（配置） |
| `AIWear/src/main/resources/application.yml` | 各 `127.0.0.1` 默认值改为环境变量（Docker 下由 env 覆盖即可，代码可不动） | 否（配置） |
| `AIWearPython/requirements.txt` | 增加 `torch`（CPU）、`gunicorn` | 否（依赖清单） |
| `deploy/.env.example` | 增加 `DASHSCOPE_API_KEY`、`JWT_SECRET`、`MAIL_*`、`LOCAL_STORAGE_BASE_URL`、`PYTHON_SERVICE_BASE_URL` 等占位 | 否（示例配置） |
| `deploy/docker-compose-mid.yml` 或新建 `docker-compose.yml` | 增加 aiwear-back/aiwear-python 服务、卷、healthcheck、depends_on | 否（编排） |
| 前端 `vite.config.js`（可选，仅开发体验） | 默认 proxy target `8080` → `8081` | 否（开发配置） |

**业务代码（Controller/Service/Mapper/Entity）预计无需修改**；`application.yml` 若坚持"默认值也用服务名"可微调，但通过环境变量覆盖即可避免改动。

---

## 六、资源需求与部署风险

### 6.1 镜像大小估算
| 镜像 | 估算 | 依据 |
|---|---|---|
| Java（JRE + 46M jar） | 约 250-350MB | eclipse-temurin:17-jre 基础镜像 + fat jar |
| Python（slim + CPU torch + 全部依赖） | 约 2-3GB | torch CPU wheel 安装后约 700MB-1GB，加 transformers/langchain/deepagents/dashscope 等 |
| Nginx（alpine） | 约 50-150MB | 官方镜像 |
| MySQL 8.4.2 | 约 500-600MB | 官方镜像 |
| Redis 7 | 约 30-50MB | 官方镜像 |
| **合计** | **约 3-4.5GB**（不含模型；若 Python 用非 slim 基础可达 5-6GB） | — |

### 6.2 模型与数据卷大小
| 项目 | 大小 | 说明 |
|---|---|---|
| CLIP 模型目录 | 1.2G | 含 flax 571M（可裁剪）+ pytorch 571M |
| 精简后模型（仅 pytorch + 配置） | 约 575M | 推荐只挂载必需文件 |
| MySQL 数据目录 | 211M | 会随业务增长 |
| Redis AOF | 很小（KB 级） | 持久化开启 |
| 上传文件 local-oss + uploads | 约 2.7M | 会随业务增长 |
| **数据卷合计** | **约 0.8-1.4GB** | — |

### 6.3 内存需求
| 服务 | 最低 | 推荐 | 依据 |
|---|---|---|---|
| Java | 512MB | 1GB | Spring Boot + MyBatis-Plus |
| Python（CLIP 加载后） | 1.2GB | 2-3GB | torch 运行时 + CLIP base 模型约 600MB + 依赖 |
| MySQL | 512MB | 1GB | innodb-buffer-pool 80M（已限制） |
| Redis | 100MB | 200MB | 小数据量 |
| Nginx | 50MB | 100MB | — |
| **合计** | **约 2.4-3GB** | **约 5-6.3GB** | — |

### 6.4 CPU / GPU 可行性
- **CPU 推理可行**：CLIP 是 base 模型（约 86M 参数），CPU 上做单图 embedding 可行，耗时约数百毫秒到数秒；搜索是"一次库内向量比对"，量小可接受。
- **无需 GPU**：真正的图像生成/描述走 DashScope 云端 API（`qwen-image-2.0`、`qwen3-vl-plus`），本地 GPU 不参与；`torch.cuda.is_available()=False` 也印证当前就是 CPU 路线。
- **瓶颈**：Python 服务内存和首次模型加载时间（约 10-30 秒），非算力。

### 6.5 普通阿里云 Linux 服务器部署可行性
- **2核4G**：**勉强可行但风险高**。Python 加载 CLIP 后接近内存上限，与 Java/MySQL 同时运行易 OOM；镜像拉取 3-4.5GB 耗时较长。
- **4核8G（推荐）**：可稳定运行，留有缓冲；CLIP CPU 推理体验可接受。
- **建议配置**：4核8G、系统盘 60G+（镜像 4GB + 模型 1.2G + 数据增长）、带宽按图片上传量选择；如需 HTTPS 配域名 + Let's Encrypt。

### 6.6 主要部署风险
1. 依赖版本兼容（langchain/deepagents/transformers 跨度）未在 Linux 实测，可能需锁版本微调。
2. DashScope 云端模型名与 Key 有效性需在服务器环境验证（本次未触碰真实 Key）。
3. 公网暴露 MySQL 3307 / Redis 6379 的风险（建议安全组仅放行 80/8080）。
4. 前端图片 URL 依赖 `LOCAL_STORAGE_BASE_URL`，配置错误会导致图片全裂。
5. 旧 API Key / 邮箱授权码仍需人工吊销轮换。

---

## 七、分阶段实施顺序

| 阶段 | 内容 | 验证方式 |
|---|---|---|
| **S3-1 镜像构建** | 新增 Java/Python/前端 Dockerfile 与 .dockerignore；修正 requirements（torch/gunicorn） | `docker build` 三个镜像成功 |
| **S3-2 编排补全** | 新建完整 `docker-compose.yml`（5 服务）+ 修正 Nginx 上游与 `/files/` + 扩充 `.env.example` | `docker compose config` 校验通过 |
| **S3-3 单机冒烟** | 本地 `docker compose up -d`，验证 MySQL 初始化、Redis AOF、Java/Python 启动、healthcheck | 容器全部 healthy；`curl` 各健康接口 |
| **S3-4 接口联调** | 前端登录/上传/AI 编辑/搜索端到端测试（用测试 Key，不碰真实密钥） | 核心流程通、图片可显示 |
| **S3-5 交付配置** | 编写部署文档、环境变量清单、备份策略 | 文档齐备 |
| **S3-6 阿里云部署**（另需授权） | 上传镜像/代码、配置域名与 HTTPS、安全组收敛 | 在线可访问 |

---

## 八、需要用户确认的事项

1. **服务器规格**：实际阿里云服务器的 CPU/内存/系统盘/带宽？是否为 4核8G？
2. **域名与 HTTPS**：是否有可解析域名？是否需要配置 HTTPS（影响 `LOCAL_STORAGE_BASE_URL` 与 Nginx）？
3. **对外端口**：用 80 还是 8080？是否有端口保留限制？
4. **DashScope Key 与邮箱授权码**：是否已在平台侧吊销旧值、准备好新值？新值以何种方式提供（建议部署时写入服务器 `deploy/.env`，不经对话传输）？
5. **模型裁剪**：是否同意只挂载 `pytorch_model.bin`（省 571M），删除镜像侧对 flax 文件的依赖？（本次未删除任何文件，仅询问）
6. **Python 生产服务器**：是否同意引入 `gunicorn` 替代 Flask 内置服务器（推荐）？
7. **Redis 端口是否对公网暴露**：建议仅内网，是否接受？
8. **Compose 文件策略**：扩展现有 `docker-compose-mid.yml`，还是新建 `docker-compose.yml` 保留旧文件作参考？
9. **前端构建方式**：是否在 Docker 内多阶段构建，还是沿用本地 `fronted/dist` 复制？
10. **是否进入 S3-1 实施**：本审计通过后，是否授权开始新增 Dockerfile 等实施工作？

---

## 九、审计结论

项目**具备容器化的业务基础**（服务边界清晰、配置已环境变量化、初始化脚本幂等、Redis 已持久化），但**当前不具备直接 `docker compose up` 运行的能力**：缺 4 个 Dockerfile、Nginx 上游服务名错误、Java 容器内 localhost 地址、Python 缺 torch 声明、图片路由与存储 URL 配置缺失。

按本报告第七节顺序实施后，可在 4核8G 的普通阿里云 Linux 服务器上稳定运行完整前后端（CPU 推理，AI 生成走云端 API，无需 GPU）。本次严格只读，未改动任何现有文件，等待人工验收与授权。
