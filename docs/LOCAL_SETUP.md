# AIWear 本地运行指南

本文给出**尽量贴近真实配置**的复现步骤，并明确区分「已实现」「已本地验证」「未实机验证」。

## 1. 环境要求

| 组件 | 版本 / 要求 | 说明 |
|---|---|---|
| JDK | 17 | Java 后端编译与运行 |
| Maven | 3.8+ | `mvn clean package` |
| Node.js | 18+ | 前端构建与开发服务器 |
| Python | 3.13（建议 venv） | AI 服务；本地已验证 3.13.12 |
| MySQL | 8.x | 默认连接端口 **3307**（见 `application.yml`） |
| Redis | 7.x | 验证码、JWT 会话、CLIP 向量 |
| CLIP 模型 | `clip-vit-base-patch16` | 放在 `AIWearPython/models/clip-vit-base-patch16/`，不进 Git |
| DashScope Key | 可选 | 图片审核、描述、文搜图兜底、AI 编辑/合并需要 |
| SMTP 授权码 | 可选 | 邮箱验证码登录需要 |

> 本机当前没有 Redis 服务，也没有可用浏览器自动化环境；Docker daemon 受安全策略限制无法启动容器。因此下文的完整宿主链路未在本机从头到尾跑通，已跑通的部分见 `docs/VERIFICATION_REPORT.md`。

## 2. 配置准备

分别复制两个示例文件（都已被 `.gitignore` 忽略）：

```bash
cp .env.example .env                        # Java 后端
cp AIWearPython/.env.example AIWearPython/.env   # Python AI 服务
cp deploy/.env.example deploy/.env          # Docker Compose（可选）
```

Java 侧至少设置：

```bash
MYSQL_PASSWORD=<你的数据库密码>
JWT_SECRET=<随机强密钥，建议 openssl rand -hex 32>
```

> `application.yml` 不再提供任何默认 JWT 密钥。`JwtUtil.validateSecret()` 会在启动时拒绝空值、长度不足 32 位以及含 `change_me` / `placeholder` / `example` 的占位串，缺失时会直接启动失败。

按需设置：

```bash
DASHSCOPE_API_KEY=<真实 Key>
MAIL_USERNAME=<邮箱>
MAIL_PASSWORD=<SMTP 授权码>
```

### 双基址设计（对外相对 URL + 对内绝对地址）

浏览器需要同源相对路径，服务间下载需要绝对地址，因此两者分开配置：

| 变量 | 作用 | 宿主示例 | Compose 示例 |
|---|---|---|---|
| `LOCAL_STORAGE_BASE_URL` | 返回给浏览器的图片 URL | `http://127.0.0.1:8081/files` | `/files/` |
| `LOCAL_STORAGE_INTERNAL_BASE_URL` | Java 把 `/files/xxx` 补全为服务端可下载地址 | `http://127.0.0.1:8081` | `http://aiwear-web-back:8081` |
| `AIWEAR_INTERNAL_BASE_URL` | Python 侧 SSRF 白名单，仅放行该基址下的 `/files/` 路径 | `http://127.0.0.1:8081` | `http://aiwear-web-back:8081` |

**关键点**：如果宿主运行时 Python 的 `AIWEAR_INTERNAL_BASE_URL` 与 Java 的 `LOCAL_STORAGE_INTERNAL_BASE_URL` 不一致，跨服务取图的内部地址会被 SSRF 防护当作回环 / 私网地址拒绝，上传向量化会失败。

### 服务间鉴权（可选）

`PYTHON_INTERNAL_TOKEN` 由 Java 与 Python **共用同一个值**：Java 在所有 Python 请求上带 `X-Internal-Token`，Flask `before_request` 用常量时间比较校验。

- 留空：不启用鉴权，便于宿主独立开发；
- 非空：Java 与 Python 必须配置一致，否则所有 AI 接口返回 401；
- Compose 由 `deploy/.env` 统一注入，示例值 `CHANGE_ME_INTERNAL_TOKEN` 必须替换。

## 3. 数据库初始化

创建数据库并导入表结构：

```sql
CREATE DATABASE IF NOT EXISTS ai_wear DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
SOURCE deploy/mysql/sql/schema.sql;
```

表：`users`、`files`、`records`。旧库缺 `created_at` 时参考 `deploy/mysql/sql/migration_add_created_at.sql`（该迁移脚本未实际执行过）。

## 4. 模型准备

代码期望目录：`AIWearPython/models/clip-vit-base-patch16/`，至少包含 `config.json`、`preprocessor_config.json`、`tokenizer.json`、`pytorch_model.bin`（约 600MB）。

仓库中的 `AIWearPython/download.py` **不是完整可复现脚本**：它依赖未写入 `requirements.txt` 的 `modelscope`，且 `snapshot_download` 返回的缓存目录不会自动落到代码期望路径。建议手动下载 HuggingFace `openai/clip-vit-base-patch16` 的文件到上述目录，或使用你自己的镜像源。

## 5. 宿主运行（推荐用于面试演示）

### 5.1 Python AI 服务

```bash
cd AIWearPython
python -m venv .venv
# Windows: .venv\Scripts\activate ; macOS/Linux: source .venv/bin/activate
pip install -r requirements.txt
# 按 Dockerfile 的方式单独安装 CPU 版 torch，避免被 CUDA 版本覆盖
python server.py
```

默认监听 `0.0.0.0:5000`。无 Key 时服务仍可启动，但图片描述、审核、AI 编辑/合并不可用。若 `.env` 中设置了 `PYTHON_INTERNAL_TOKEN`，所有请求必须携带一致的 `X-Internal-Token`。

### 5.2 Java 后端

```bash
cd AIWear
mvn clean package
java -jar target/*.jar
```

默认端口 8081。可通过环境变量覆盖：

```bash
MYSQL_HOST=127.0.0.1 MYSQL_PORT=3307 MYSQL_PASSWORD=... \
REDIS_HOST=127.0.0.1 REDIS_PORT=6379 \
JWT_SECRET=... \
PYTHON_SERVICE_BASE_URL=http://127.0.0.1:5000 \
LOCAL_STORAGE_BASE_URL=http://127.0.0.1:8081/files \
LOCAL_STORAGE_INTERNAL_BASE_URL=http://127.0.0.1:8081 \
java -jar target/*.jar
```

### 5.3 前端

```bash
cd fronted
npm install
npm run dev
```

访问 `http://localhost:5173`。Vite 把 `/api` 代理到 `http://localhost:8081`（默认值已与后端端口对齐）；可用 `fronted/.env.development.local` 中的 `PROXY_TARGET` 覆盖。

## 6. Docker Compose 路径（配置参考，未完整实机验证）

```bash
cd deploy
cp .env.example .env    # 填写 MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD / JWT_SECRET / PYTHON_INTERNAL_TOKEN
cd ../fronted && npm run build && cd ../deploy
docker compose -p aiwear up -d --build
bash scripts/healthcheck.sh
bash scripts/e2e-test.sh
```

访问 `http://127.0.0.1:8080/`。Compose 拓扑见 `docs/ARCHITECTURE.md`。

**状态说明**：

- `docker compose config --quiet` 已用占位变量通过静态校验，并确认内部基址与令牌在 Java / Python 两侧一致；
- 镜像构建、容器启动、健康检查、E2E **未在本机通过**（Docker daemon 受安全策略限制）；
- 相对 URL 与跨服务下载已通过双基址在代码层分离，但容器内完整取图链路仍缺实机验证；
- `deploy/docker-compose-mid.yml` 是不完整且不安全的草案，已从公开仓库移除，不要使用；
- `deploy/server/` 下的脚本是历史运维草案，未验证，不属于本次交付的运行路径。

## 7. 功能依赖矩阵

| 功能 | MySQL | Redis | CLIP 模型 | DashScope Key | SMTP |
|---|---|---|---|---|---|
| 用户名密码注册/登录 | 需要 | 需要（JWT 键） | — | — | — |
| 邮箱验证码登录 | 需要 | 需要 | — | — | 需要 |
| 我的图片 / 历史记录 | 需要 | — | — | — | — |
| 图片上传 | 需要 | 需要 | 需要 | 需要（审核/描述） | — |
| 以图搜图 | 需要 | 需要 | 需要 | — | — |
| 文搜图 | 需要 | 需要 | — | 仅兜底打分需要 | — |
| AI 编辑 / 合并 | 需要 | 需要 | — | 需要 | — |

## 8. 常见问题

- **上传向量化失败，Python 报内网地址被拒绝**：`AIWEAR_INTERNAL_BASE_URL` 与 Java 的 `LOCAL_STORAGE_INTERNAL_BASE_URL` 不一致，或宿主运行时未配置该变量。
- **AI 接口全部 401**：`PYTHON_INTERNAL_TOKEN` 在 Java 与 Python 两侧不一致；宿主开发可直接留空关闭鉴权。
- **应用启动即报 JWT_SECRET 未配置 / 占位值**：生成 32 位以上随机密钥，不要使用示例占位串。
- **验证码邮件发不出去**：`MAIL_USERNAME` / `MAIL_PASSWORD` 未配置；发送失败时服务会回滚删除已写入的验证码。
- **AI 编辑返回空 URL**：DashScope Key 为空或调用失败；Java 侧 `requireAiResult()` 现在会直接报「未返回图片地址」，不再把空串交给下载器。
- **验证码连续试错**：5 次失败后验证码作废，需重新获取（防穷举）。
- **Docker 起不来**：本机 daemon 受安全策略限制；这不是代码构建问题，Java / 前端 / Python 单独构建均已通过。
