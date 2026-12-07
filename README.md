# AIWear — 多模态图像平台（GitHub 求职展示版）

> AIWear 是一个面向个人图片管理场景的多模态图像平台：用户上传图片后，可以浏览自己的图片库、以图搜图、按文字关键词检索，并用自然语言指令发起 AI 图像编辑或合并。系统由 **Vue 3 前端 + Java Spring Boot 业务后端 + Python Flask AI 服务** 组成，AI 能力包括本地 CLIP 图像向量检索与 DashScope 云端模型调用。

**本项目用于面试展示，不包含公网商业化部署。** 仓库中的部署配置是工程实践材料，完整容器端到端链路尚未在本机验证；真实 AI 模型调用也尚未使用真实 API Key 验证。所有「已实现」「未验证」边界在下文和 `docs/` 中如实标注。

---

## 1. 项目简介

- **项目定位**：一个可本地运行的多语言服务协作型 AI 应用，重点展示「业务后端 + AI 微服务 + 向量检索 + 指令式图像生成」的端到端工程实现。
- **解决的问题**：个人图片数量增长后，基于文件名的管理无法表达视觉语义。AIWear 用 CLIP 把图片映射为向量以支持以图搜图，并允许用户用一句话驱动图像编辑/合并。
- **核心应用场景**：图片上传与管理、以图搜图、关键词检索、指令式图像编辑、多图合并、操作历史追溯。
- **主要特点**：
  - Java 与 Python 双服务通过 HTTP 协作，职责边界清晰；
  - CLIP 本地模型输出 512 维图像向量，存入 Redis 并用余弦相似度检索；
  - 图片元数据与操作记录落 MySQL，图片文件落本地目录并通过 Nginx/Java 静态路由访问；
  - JWT + BCrypt + 验证码 + AOP 日志脱敏 + 全局异常处理；
  - Vue 3 组合式 API 前端与 Docker Compose 编排配置。

---

## 2. 项目演示

**当前仓库没有真实运行截图。** 本机 Docker daemon 受安全策略限制无法启动容器，且环境没有可用的浏览器自动化工具，因此无法生成可信页面截图。以下素材标记为「待补充」，不使用伪造界面或虚构效果：

| 演示素材 | 状态 |
|---|---|
| 登录页 / 图片管理页 / 编辑页 / 合并页 / 历史页截图 | 待补充 |
| 以图搜图结果截图 | 待补充 |
| AI 编辑前后对比（需真实 DashScope Key） | 待补充 |
| 容器运行状态与健康检查输出 | 待补充（仅完成脚本语法校验） |

已有真实验证证据见 `docs/VERIFICATION_REPORT.md`：26 个 Java 单元测试通过、前端生产构建通过、Python 安全逻辑真实运行验证通过、Compose 配置静态校验通过。

---

## 3. 系统架构

```mermaid
flowchart LR
    U["浏览器"] -->|HTTP| N["Nginx :8080"]
    N -->|"/"| FE["Vue 3 静态站点"]
    N -->|"/api/ 与 /files/"| J["Java Spring Boot :8081"]
    J -->|"MyBatis-Plus"| DB[("MySQL 8")]
    J -->|"StringRedisTemplate"| R[("Redis 7")]
    J -->|"本地文件读写"| FS[("本地文件存储 local-oss")]
    J -->|"HTTP + X-Internal-Token"| P["Python Flask AI :5000"]
    P -->|"图像编码 512 维"| C["CLIP 本地模型"]
    P -->|"向量与索引"| R
    P -->|"描述 / 审核 / 打分 / 生图"| D["DashScope API"]
```

**数据流要点**

1. 上传图片：浏览器 → Java（校验与临时落盘）→ Python（图片描述审核）→ 本地文件存储 → Python（CLIP 向量化并写 Redis）→ MySQL（元数据）。
2. 以图搜图：浏览器上传图片 → Java 转发给 Python → CLIP 编码为 512 维向量 → 与 Redis 中本人图片向量做余弦相似度排序 → Java 把 `filePath` 映射回文件名。
3. 文搜图：**当前实现不经过 CLIP 文本编码器**，先做关键词/Jaccard 匹配，低分时调用 DashScope 做语义打分兜底。
4. AI 编辑/合并：Java 校验图片归属并下载图片 → 以 multipart 调用 Python `/api/skill/image` → DeepAgents 工具调用 DashScope 图像模型 → Java 把结果图二次保存到本地存储并记录历史。

更详细的时序与数据流见 `docs/ARCHITECTURE.md`。

---

## 4. 功能介绍

| 功能 | 真实实现位置 | 状态 |
|---|---|---|
| 邮箱验证码注册 / 登录 | `AIWear/src/main/java/com/bitejiuyeke/controller/UserController.java`、`service/impl/UserServiceImpl.java`、`util/VerificationCodeService.java`、`util/EmailService.java` | 代码完整；需真实 SMTP 配置才能验证发信 |
| 用户名密码注册 / 登录 | 同上，BCrypt 密码哈希 | 代码完整 |
| JWT 鉴权与登出 | `util/JwtUtil.java`；各 Controller 手工解析 `Authorization` | 代码完整；无 Spring Security；登出后 Redis 会话比对使旧 JWT 立即失效 |
| 图片上传与审核 | `FileController.java` → `FileServiceImpl.java` → `PythonImageServiceImpl.validateImage()` → Python `/api/validate-image` | 代码完整；审核依赖 DashScope，未用真实 Key 验证 |
| 我的图片列表 | `FileController.java#myImages`、`ImageFileMapper` | 代码完整 |
| 以图搜图（CLIP） | Python `server.py#/api/search-image` 图搜图分支；`clip_image_to_512d()`、`cosine_similarity_512()` | 代码完整；CLIP 本地加载已验证，业务链路未端到端验证 |
| 文搜图 | Python `text_similarity()` + `llm_relevance_scores()` | 代码完整；非 CLIP 文本向量检索 |
| AI 图像编辑 | `FileServiceImpl.edit()` → Python `/api/skill/image` → `edit_image_tool` → DashScope `qwen-image-2.0` | 代码存在；未用真实 Key 验证 |
| AI 图像合并 | `FileServiceImpl.merge()` → 同上 → `merge_image_tool` | 代码存在；未用真实 Key 验证 |
| 操作历史 | `RecordController.java`、`RecordServiceImpl.java` | 代码完整 |
| 日志与异常处理 | `log/ApiLogAspect.java`、`exception/GlobalExceptionHandler.java` | 代码完整；26 个单元测试覆盖切面、JWT、验证码与跨服务 URL 安全逻辑 |

前端对应页面：`fronted/src/views/LoginView.vue`、`ImagesView.vue`、`EditView.vue`、`MergeView.vue`、`RecordsView.vue`；接口封装在 `fronted/src/services/api.js`。

---

## 5. 技术栈

| 层 | 实际使用的技术 | 用途 |
|---|---|---|
| 前端 | Vue 3、Vite 7、Vue Router 4、Pinia、Axios、Element Plus | 页面、路由守卫、登录态、接口请求 |
| Java 后端 | Java 17、Spring Boot 3.2、MyBatis-Plus 3.5、MySQL 驱动、JWT、BCrypt、AOP | 业务编排、鉴权、持久化、日志 |
| Python AI 服务 | Python 3.13、Flask、Gunicorn、PyTorch(CPU)、Transformers、CLIP、DashScope SDK、LangChain Community、DeepAgents | 图像向量化、检索、审核、AI 编辑/合并 |
| 存储 | MySQL 8、Redis 7、本地文件目录 `local-oss/` | 元数据、验证码/JWT/向量、图片文件 |
| 工程化 | Maven、npm、Docker、Docker Compose、Nginx、Shell 脚本 | 构建、编排、反代、运维 |

**准确性说明**：`pom.xml` 中声明了 `aliyun-sdk-oss`，但代码实际使用 `Files.copy()` 写入本地目录，**未接入阿里云 OSS**；`requirements.txt` 中的 `flask-cors` 未在代码中启用。

---

## 6. 核心技术实现

### 6.1 Java 后端分层

`Controller → Service(Impl) → Mapper → Entity/DTO`，统一返回 `Result{code,message,data}`。`GlobalExceptionHandler` 把业务异常转成同结构响应，`ApiLogAspect` 按注解记录调用并对密码、Token、验证码等参数名脱敏。`PythonImageServiceImpl` 专门封装四个跨服务调用：`validate-image`、`upload-image`、`search-image`、`skill/image`，并统一处理连接/读取超时、服务间令牌、AI 结果判空与下载 SSRF 校验。

### 6.2 Python AI 服务设计

单个 Flask 应用暴露四个接口；CLIP 模型采用**延迟加载 + 线程单例锁**，首次请求才加载，避免启动阶段占用显存/内存。`upload-image` 下载图片后生成描述和 512 维向量，写入 Redis 的 `clip:image:{imageId}`（JSON）并将 ID 加入 `clip:user:{userId}:image_ids` 集合。

### 6.3 CLIP 图文检索流程

1. 图片经 `CLIPProcessor` 预处理；
2. `model.get_image_features()` 输出经视觉投影后的 512 维向量（`pooler_output`），做 L2 归一化并保留 6 位小数；
3. 以图搜图时，对查询图片执行同样编码，与候选向量做点积（即余弦相似度），阈值 `>= 0.7`；
4. 文搜图使用关键词/Jaccard 匹配（阈值 `>= 0.3`），落空时调用 DashScope 语义打分兜底（阈值 `>= 0.6`）。

> 面试要点：**本项目只实现了 CLIP 图像编码，没有把文本编码到同一向量空间**，不能把它描述为完整的 CLIP 图文向量检索。

### 6.4 Java 与 Python 协作

Java 侧用 `RestTemplate`（multipart）和 JDK `HttpClient`（JSON）调用 Python。上传向量化使用 30 秒连接/请求超时；其余调用目前没有显式超时，属于已知技术债。Python 内部失败时部分接口仍返回 `success:true, url:""`，Java 侧未检查该字段，也是已知缺陷。

### 6.5 数据存储与文件管理

MySQL 表：`users`、`files`、`records`。文件先写入 `uploads/` 临时目录，审核通过后复制到 `local-oss/` 并按对象键生成访问 URL；`LocalStorageConfig` 把 `/files/**` 映射到该目录。Docker Compose 使用 Volume 持久化数据库、Redis、图片和模型目录。

### 6.6 AI API 调用流程

描述、审核、文本相关性打分和图像生成均通过 DashScope SDK 调用。图像编辑/合并通过 DeepAgents 的 `@tool` 函数把本地图片转为 data URI 后调用 `qwen-image-2.0`。仓库中的 `skills/image-edit/SKILL.md` 因格式与 backend 限制**实际未生效**，能力来自直接注册的工具函数。

### 6.7 容器化设计

`AIWear/Dockerfile` 使用 Maven/JDK17 构建、JRE17 运行的多阶段构建；`AIWearPython/Dockerfile` 使用 Python 3.13 slim，单独从 CPU 索引安装 Torch，gunicorn 单 worker + gthread。`deploy/docker-compose.yml` 编排五个服务，服务间用容器名互访，MySQL/Redis 只绑定 `127.0.0.1`。**双基址设计**：`LOCAL_STORAGE_BASE_URL=/files/` 供浏览器使用；`LOCAL_STORAGE_INTERNAL_BASE_URL=http://aiwear-web-back:8081` 供服务端把相对路径补全为容器内网绝对地址。容器内完整链路尚未实机验证。

---

## 7. 项目目录结构

```
AIWear/                  Java Spring Boot 业务后端、Dockerfile、单元测试
AIWearPython/            Flask AI 服务、CLIP 推理、DashScope 工具、Dockerfile
fronted/                 Vue 3 前端源码与构建配置
deploy/                  Compose、Nginx/MySQL/Redis 配置、健康检查与 E2E 脚本
docs/                    架构、技术细节、API、本地运行、开发笔记、面试素材
```

各模块细分层与关键文件见 `docs/TECHNICAL_DETAILS.md`。

---

## 8. 本地运行

### 8.1 环境要求

- JDK 17、Maven 3.8+
- Node.js 18+
- Python 3.13（建议 venv）；CPU 版 PyTorch 与 Transformers
- MySQL 8（本项目默认端口 3307）、Redis 7
- 可选：DashScope API Key、SMTP 邮箱授权码

### 8.2 配置准备

```bash
cp .env.example .env
cp AIWearPython/.env.example AIWearPython/.env
# 至少需要设置：MYSQL_PASSWORD、JWT_SECRET（32 位以上随机值，占位串会被启动校验拒绝）
# 需要 AI / 邮件功能时再设置 DASHSCOPE_API_KEY、MAIL_USERNAME、MAIL_PASSWORD
# 宿主跨服务取图需 LOCAL_STORAGE_INTERNAL_BASE_URL 与 AIWEAR_INTERNAL_BASE_URL 一致
# 启用服务间鉴权时，Java 与 Python 的 PYTHON_INTERNAL_TOKEN 必须一致
```

**宿主运行**：`LOCAL_STORAGE_BASE_URL` 使用绝对地址 `http://127.0.0.1:8081/files`，并配置 `LOCAL_STORAGE_INTERNAL_BASE_URL=http://127.0.0.1:8081`；Python 侧需设置一致的 `AIWEAR_INTERNAL_BASE_URL`，否则回环地址会被 SSRF 防护拒绝。若启用服务间鉴权，Java 与 Python 必须使用同一个 `PYTHON_INTERNAL_TOKEN`。

### 8.3 数据库初始化

使用 `deploy/mysql/sql/schema.sql` 创建 `ai_wear` 库与 `users`、`files`、`records` 三张表。旧库缺字段时参考 `deploy/mysql/sql/migration_add_created_at.sql`（脚本未执行过）。

### 8.4 启动顺序

```bash
# Python AI 服务
cd AIWearPython
python -m venv .venv && source .venv/bin/activate   # Windows 用 .venv\Scripts\activate
pip install -r requirements.txt
# 另按 Dockerfile 的方式安装 CPU 版 torch，并把 CLIP 模型放到 models/clip-vit-base-patch16
python server.py

# Java 后端（另开终端）
cd AIWear
mvn clean package
java -jar target/*.jar

# 前端（另开终端）
cd fronted
npm install
npm run dev
```

前端默认访问 `http://localhost:5173`，代理目标为 `http://localhost:8081`。

### 8.5 Docker Compose

```bash
cd deploy
cp .env.example .env      # 填入真实密码与 Key
# 先在 fronted/ 执行 npm run build
docker compose -p aiwear up -d --build
bash scripts/healthcheck.sh
bash scripts/e2e-test.sh
```

**注意**：此路径只完成过 `docker compose config --quiet` 静态校验，镜像构建、容器启动与端到端测试未在本机通过；不要把脚本存在等同于已验证。

### 8.6 功能与密钥依赖

| 功能 | 所需外部条件 |
|---|---|
| 登录/注册、图片列表、历史记录 | MySQL + Redis；邮件验证码还需 SMTP 授权码 |
| 图片上传审核、图片描述、向量化 | DashScope Key + 本地 CLIP 模型 + Redis |
| 以图搜图 | 本地 CLIP 模型 + Redis |
| 文搜图 | Redis；DashScope Key 仅用于低分语义兜底 |
| AI 编辑/合并 | DashScope Key；无 Key 时不可用 |

完整步骤与排错见 `docs/LOCAL_SETUP.md`。

---

## 9. 主要 API 接口

| 方法 | 路径 | 用途 | 认证 | 参数 |
|---|---|---|---|---|
| POST | `/api/user/send-code` | 发送邮箱验证码 | 无 | `email` |
| POST | `/api/user/auth` | 注册/登录 | 无 | `account`、`password?`、`verificationCode?` |
| POST | `/api/user/logout` | 登出 | Bearer Token | 无 |
| POST | `/api/file/upload/image` | 上传图片 | Bearer Token | multipart `file` |
| GET | `/api/file/my-images` | 我的图片 | Bearer Token | 无 |
| POST | `/api/file/search` | 文搜图/图搜图 | Bearer Token | `query?` 或 multipart `file?` |
| POST | `/api/file/edit` | AI 编辑 | Bearer Token | `image`、`instruction` |
| POST | `/api/file/merge` | AI 合并 | Bearer Token | `image1`、`image2`、`instruction` |
| GET | `/api/record/my` | 操作历史 | Bearer Token | `action?`（edit/merge） |
| GET | `/files/**` | 读取静态图片 | 无 | 路径 |

以 Controller 代码为准的完整说明见 `docs/API.md`。

---

## 10. 项目难点与技术决策

1. **双语言服务协作**：Java 负责业务与鉴权，Python 负责模型推理；通过 HTTP + 容器服务名解耦，跨服务调用统一加了连接/读取超时、服务间令牌与结果判空。
2. **模型加载与复用**：CLIP 延迟加载 + 线程锁，避免服务启动即加载大模型；模型不打入镜像，通过 Volume 挂载。
3. **图文检索的真实边界**：图搜图走 CLIP 余弦相似度；文搜图采用关键词与 LLM 兜底，这是权衡实现复杂度后的选择，也构成当前能力边界。
4. **文件存储**：本地目录 + 静态路由简化演示；未使用对象存储，`OssService` 名称是历史遗留。
5. **容器编排**：五服务 Compose、健康检查、Volume 持久化；对外相对 URL 与对内绝对基址分离，容器 E2E 未实机验证。
6. **安全与可观测性**：密钥环境变量化 + JWT 启动强度校验、服务间令牌、下载 SSRF 防护、日志脱敏、异常统一封装；无 Spring Security，登录/AI 接口仍无限流。

---

## 11. 当前限制

- 文搜图**不是** CLIP 文本向量检索；`SearchImageResponse` 未向前端返回相似度。
- `/files/**` 静态资源无鉴权，知道路径即可读取图片，尚未实现签名 URL 或用户级访问控制。
- 除上传向量化外，Java 调用 Python 的多数路径没有超时；Python `success` 字段未被严格校验。
- 图片上传失败时，本地文件与 Redis 向量没有补偿清理；Redis 向量无 TTL 与删除联动。
- DeepAgents 的 `SKILL.md` 实际未加载；DashScope 调用未用真实 Key 验证，data URI 格式等细节仍需实测。
- Docker 镜像构建、容器启动、完整 Compose E2E 未通过；无真实运行截图、无压力测试与生产环境验证。
- 无 Spring Security、无 HTTPS；登录/AI 接口无限流（验证码已加失败次数锁定）；Token 存 localStorage 存在 XSS 风险。
- 无 Controller/Mapper 层自动化测试；26 个测试覆盖工具类、日志切面与跨服务 URL 安全逻辑。

---

## 12. 后续规划（均为计划，不是现有能力）

- 为文搜图接入 CLIP 文本编码器，实现真正的图文同空间检索；
- 引入 Spring Security 或统一拦截器，实现 Token 吊销、刷新与最小权限；
- 为跨服务调用补充重试、熔断与失败补偿（超时已实现）；
- 增加基于向量库（如 Milvus/pgvector）的检索与分页；
- 修复 Compose 的文件 URL 可达性并完成容器端到端测试；
- 补充真实页面截图、AI 编辑前后对比与端到端测试报告。

---

## 文档索引

- `docs/ARCHITECTURE.md` — 系统架构与数据流
- `docs/TECHNICAL_DETAILS.md` — 核心技术实现与关键代码
- `docs/API.md` — 接口文档
- `docs/LOCAL_SETUP.md` — 本地运行指南
- `docs/DEVELOPMENT_NOTES.md` — 关键问题与技术决策
- `docs/VERIFICATION_REPORT.md` — 真实测试记录
- `docs/SECURITY_AUDIT.md` — 仓库安全审计结果
- `docs/INTERVIEW_PREP.md` — 20+ 面试问题与参考回答
- `docs/JOB_MATERIALS.md` — 项目亮点与简历项目描述
