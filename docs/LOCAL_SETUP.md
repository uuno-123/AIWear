# AIWear 本地运行指南

本文给出**尽量贴近真实配置**的复现步骤，并明确哪些链路尚未验证。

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

```bash
cp .env.example .env
```

至少设置：

```bash
MYSQL_PASSWORD=<你的数据库密码>
JWT_SECRET=<随机强密钥，建议 openssl rand -hex 32>
```

按需设置：

```bash
DASHSCOPE_API_KEY=<真实 Key>
MAIL_USERNAME=<邮箱>
MAIL_PASSWORD=<SMTP 授权码>
```

### 关键配置冲突（必须理解）

`deploy/docker-compose.yml` 中 `LOCAL_STORAGE_BASE_URL=/files/` 是**相对 URL**：

- 浏览器可直接访问 `/files/images/xxx.png`；
- 但 Python 的 `requests.get(oss_url)` 和 Java 的 `edit/merge` 下载要求**绝对 URL**，相对路径会失败。

**宿主运行请改为：**

```bash
LOCAL_STORAGE_BASE_URL=http://127.0.0.1:8081/files
```

这是 `application.yml` 的默认值，适合 Java 与 Python 都跑在本机、Java 监听 8081 的场景。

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

默认监听 `0.0.0.0:5000`。无 Key 时服务仍可启动，但图片描述、审核、AI 编辑/合并不可用。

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
java -jar target/*.jar
```

### 5.3 前端

```bash
cd fronted
npm install
npm run dev
```

访问 `http://localhost:5173`。Vite 把 `/api` 代理到 `http://localhost:8081`（默认值已与后端端口对齐）；可用 `fronted/.env.development.local` 中的 `PROXY_TARGET` 覆盖。

## 6. Docker Compose 路径（配置参考，未完整验证）

```bash
cd deploy
cp .env.example .env    # 填写 MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD / JWT_SECRET 等
cd ../fronted && npm run build && cd ../deploy
docker compose -p aiwear up -d --build
bash scripts/healthcheck.sh
bash scripts/e2e-test.sh
```

访问 `http://127.0.0.1:8080/`。Compose 拓扑见 `docs/ARCHITECTURE.md`。

**状态说明**：

- `docker compose config --quiet` 已用占位变量通过静态校验；
- 镜像构建、容器启动、健康检查、E2E 未在本机通过；
- `LOCAL_STORAGE_BASE_URL=/files/` 的跨服务下载冲突尚未解决；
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

- **上传失败，Python 报 MissingSchema**：`LOCAL_STORAGE_BASE_URL` 用了相对路径，改为绝对地址。
- **验证码邮件发不出去**：`MAIL_USERNAME` / `MAIL_PASSWORD` 未配置；发送失败时 Redis 验证码仍会占用 5 分钟。
- **AI 编辑返回空 URL**：DashScope Key 为空或调用失败；Python 可能仍返回 `success:true`，需查看服务日志。
- **登出后旧 Token 仍可用**：当前实现只删 Redis 键，JWT 验签不查 Redis，属于已知限制。
- **Docker 起不来**：本机 daemon 受安全策略限制；这不是代码构建问题，Java/前端/Python 单独构建均已通过。
