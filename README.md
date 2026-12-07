# AIWear — AI 智能穿搭与多模态图像平台

> 一个基于 Spring Boot + Vue 3 + Flask 的多模态图像平台：支持邮箱验证码 / 密码登录、图片上传与内容审核、CLIP 向量检索（文搜图 / 以图搜图）、AI 图像编辑与合并、历史记录管理。后端采用微服务式分层，AI 能力由独立的 Python 服务承载，全栈通过 Docker Compose 编排部署。

---

## 一、系统架构

```
浏览器
  │
  ▼
Nginx (aiwear-web :80 → 宿主机 :8080)
  ├── /            → Vue 3 静态站点
  ├── /api/        → Java Spring Boot (aiwear-web-back :8081)
  └── /files/      → Java 静态资源（local-oss 图片）
                        │
        ┌───────────────┼────────────────┐
        ▼               ▼                ▼
     MySQL 8.4       Redis 7        Python Flask AI (:5000)
   (users/files/   (验证码/JWT/    (CLIP 向量 / 内容审核 /
     records)       会话缓存)       DashScope 文生图 / 图像编辑)
```

- **Java 后端**负责业务编排、鉴权、持久化；通过容器服务名调用 Python AI 服务（不对外暴露）。
- **Python AI 服务**负责 CLIP 512 维向量检索、内容安全审核、基于 deepagents 的图像编辑 / 合并编排。
- **MySQL** 存储用户、图片元数据、操作记录；**Redis** 存储验证码与 JWT 会话。
- 所有服务在 Docker 内部网络 `aiwear_network` 中通信，数据库与缓存不对公网暴露。

## 二、技术栈

| 层 | 技术 |
|---|---|
| 前端 | Vue 3.5 + Vite 7 + Element Plus + Pinia + Vue Router + Axios |
| 后端 | Java 17 + Spring Boot 3.2 + MyBatis-Plus 3.5 + JWT + BCrypt + AOP |
| AI 服务 | Python 3.13 + Flask 3.1 + Gunicorn + Transformers + PyTorch(CPU) + CLIP + DashScope + LangChain + DeepAgents |
| 存储 | MySQL 8.4 + Redis 7 + 本地文件存储（暂代 OSS） |
| 运维 | Docker + Docker Compose + Nginx + 多阶段构建 |

## 三、核心功能

- **用户**：邮箱验证码注册 / 登录、用户名密码注册 / 登录、JWT 鉴权、登出
- **图片**：上传（本地审核 → 向量入库 → 落盘 → 元数据落库）、我的图片、文搜图、以图搜图
- **AI**：图像编辑、图像合并（基于指令调用 DashScope 图像模型）
- **记录**：编辑 / 合并历史查询
- **工程**：统一响应结构、AOP 请求日志（敏感字段脱敏）、全局异常处理、13 个单元测试

## 四、目录结构

```
AIWear/            Java Spring Boot 后端（含 Dockerfile、单元测试）
AIWearPython/      Flask AI 服务（含 Dockerfile、skills、依赖清单）
fronted/           Vue 3 前端（Vite 构建）
deploy/            Docker Compose、Nginx/MySQL/Redis 配置、部署与测试脚本
```

## 五、快速开始（Docker Compose）

前置条件：已安装 Docker Engine 与 Docker Compose 插件；宿主机内存建议 ≥ 4GB。

```bash
# 1) 配置环境变量（填入真实密钥，.env 已被 .gitignore 排除，切勿提交）
cd deploy && cp .env.example .env && vim .env

# 2) 构建前端产物
cd ../fronted && npm install && npm run build

# 3) 构建并启动全栈
cd ../deploy && docker compose -p aiwear up -d --build

# 4) 健康检查 / 端到端测试
bash scripts/healthcheck.sh
bash scripts/e2e-test.sh
```

访问：`http://<服务器IP>:8080/`

> 说明：CLIP 模型通过 Volume 只读挂载（`AIWearPython/models`），不打入镜像；上传图片持久化在 `AIWear/local-oss`；数据库与 Redis 数据在 `data/`。完整运维命令见 `S3_FINAL_REPORT.md` 第 5.3 节。

## 六、环境变量

所有敏感配置通过 `deploy/.env` 注入，模板见 `deploy/.env.example`：

`MYSQL_ROOT_PASSWORD`、`MYSQL_DB`、`MYSQL_USER`、`MYSQL_PASSWORD`、`JWT_SECRET`、`MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD`、`DASHSCOPE_API_KEY`、`JAVA_TOOL_OPTIONS`。

> 安全约定：仓库中只提交 `.env.example`（占位值），真实密钥仅存在于部署环境的 `.env`，不得提交、不得写入镜像。

## 七、主要 HTTP 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/user/send-code` | 发送邮箱验证码 |
| POST | `/api/user/auth` | 注册 / 登录（密码或验证码） |
| POST | `/api/user/logout` | 登出（需 Authorization 头） |
| POST | `/api/file/upload/image` | 上传图片（需鉴权） |
| GET | `/api/file/my-images` | 我的图片列表 |
| POST | `/api/file/search` | 文搜图 / 以图搜图 |
| POST | `/api/file/edit` | AI 图像编辑 |
| POST | `/api/file/merge` | AI 图像合并 |
| GET | `/api/record/my` | 操作历史 |
| GET | `/files/{name}` | 读取存储的图片 |

## 八、本地开发

后端 `mvn clean test && mvn spring-boot:run`（需在 `application.yml` 或通过环境变量提供 MySQL / Redis / 邮件 / JWT 配置）；前端 `npm run dev`；AI 服务在 `AIWearPython` 中 `pip install -r requirements.txt` 后运行（需本地 CLIP 模型与 DashScope Key）。

## 九、安全说明

- 所有密钥已环境变量化，代码中无硬编码真实凭据；提交历史无密钥（仓库为首次提交）。
- 日志切面会对密码、Token、验证码脱敏；验证码明文不落日志。
- 生产部署必须替换 `JWT_SECRET` 为随机强密钥，并通过 `.env` 提供各服务密码。
- 用户图片、模型权重、数据库数据均不进入 Git 仓库。
