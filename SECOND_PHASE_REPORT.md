# AIWear 第二阶段报告：安全整改与代码质量修复

> 执行时间：2026-12-07
> 范围：仅安全整改、Bug 修复、配置规范化；未上传 GitHub、未连接服务器、未删除模型/数据/图片、未大规模重构。

---

## 一、执行前准备

| 项目 | 结果 |
|---|---|
| 完整备份 | 已备份至 `E:/PythonProject/PythonProject/AIWear_backup_20261207`（项目目录之外） |
| 备份完整性 | 源文件 61595 个 = 备份 61595 个；6 个关键文件 MD5 抽查全部一致；备份 2.6G |
| Git 状态 | 原项目**不是 Git 仓库**，无历史提交、无未提交代码，不存在历史密钥泄露风险，也无覆盖风险 |
| 数据保护 | 未删除任何原始数据、模型权重、用户图片 |
| 临时 git init | 为验证 `.gitignore` 规则做了本地 `git init`（空仓库，无任何提交），供后续阶段使用 |

---

## 二、修改文件列表（共 21 个）

**安全与配置**
1. `.gitignore`（新建，根目录）
2. `.env.example`（新建，根目录，后端环境变量示例）
3. `AIWearPython/.env.example`（新建）
4. `deploy/.env.example`（新建）
5. `AIWear/src/main/resources/application.yml`（密钥改为环境变量占位）
6. `deploy/docker-compose-mid.yml`（明文密码改环境变量）
7. `deploy/mysql/sql/inituser.sql`（去掉硬编码密码）
8. `deploy/mysql/sql/schema.sql`（清理注释中的密码）

**Bug 修复**
9. `AIWear/src/main/java/.../util/VerificationCodeService.java`
10. `AIWear/src/main/java/.../log/ApiLogAspect.java`
11. `AIWear/src/main/java/.../service/impl/UserServiceImpl.java`
12. `AIWear/src/main/java/.../util/JwtUtil.java`
13. `AIWear/src/main/java/.../service/impl/PythonImageServiceImpl.java`
14. `AIWearPython/server.py`
15. `AIWear/src/main/java/.../exception/GlobalExceptionHandler.java`（新建）

**数据库**
16. `AIWear/init.sql`（去掉 DROP TABLE，改为安全建表）
17. `deploy/mysql/sql/migration_add_created_at.sql`（新建，旧库迁移）

**配置/架构**
18. `deploy/nginx/conf/nginx.conf`（API 路由修正）

**测试**
19. `AIWear/pom.xml`（增加 spring-boot-starter-test，test scope）
20. `AIWear/src/test/java/.../util/JwtUtilTest.java`（新建）
21. `AIWear/src/test/java/.../util/VerificationCodeServiceTest.java`（新建）

---

## 三、安全整改结果

| 敏感项 | 原状态 | 整改后 |
|---|---|---|
| 邮箱 SMTP 授权码 | application.yml 明文 | `${MAIL_PASSWORD:}`，示例文件仅占位 |
| JWT Secret | application.yml 明文 | `${JWT_SECRET:...开发占位值}`，生产必须覆盖 |
| MySQL 密码 | application.yml + compose + SQL 注释明文 | 全部改环境变量 `${MYSQL_PASSWORD}` |
| DashScope API Key | 仅存于 `AIWearPython/.env` | 该文件保持本地、已被 `.gitignore` 忽略；新增 `.env.example` 仅占位 |
| Redis 密码 | 未设置（无密码） | 保持；如需密码可由部署阶段补充 |

- **`.gitignore` 生效验证**：`.env`、`.venv`、`node_modules`、`target`、`dist`、`models`、`data`、`uploads`、`local-oss`、日志、IDE、`__pycache__` 全部被忽略；三个 `.env.example` 可见可提交。
- **暂存区模拟**：`git add -A -n` 共 100 个文件，无任何真实 `.env`/大文件/图片进入。
- **全项目密钥扫描**：排除备份与依赖目录后，真实密钥**零残留**（唯一持有者是被忽略的 `AIWearPython/.env`）。
- **测试过程安全**：Python 导入测试使用假 Key 覆盖环境变量，未读取、未使用、未上传真实密钥。
- 未在任何终端输出、本报告或日志中显示真实密钥值。

> ⚠️ **仍需你手动处理**：旧的 DashScope API Key 与邮箱授权码曾以明文存于本地文件，建议尽快在对应平台吊销/轮换。

---

## 四、Bug 修复说明（9 项全部完成）

1. **验证码日志泄露** — `VerificationCodeService` 删除明文验证码输出，邮箱改为脱敏显示（如 `t***@example.com`）。
2. **ApiLogAspect 记录密码/Token** — 请求参数按字段名（password、authorization、token、verificationCode 等）脱敏为 `***`；不再打印响应体（含 JWT）；异常只记录类型不记录堆栈内容。
3. **验证码位数错误** — `100000 + Random.nextInt(999999)` 会生成 7 位数；改为 `SecureRandom` + `nextInt(900000)`，严格 6 位（100000~999999），同时提升不可预测性。
4. **字符串 `==` 比较** — `getPassword() == ""` 改为 `getPassword().isEmpty()`。
5. **JWT 与 Redis TTL 不一致** — JWT 有效期原为 `expiration*2` 小时（4h）而 Redis 仅 `expiration` 小时（2h），导致用户提前掉线；统一为 `expiration` 小时。
6. **Token 前缀不规范** — `parseToken` 原盲目 `substring(7)`；改为显式校验 `Bearer ` 前缀与空值，格式错误抛异常。token 仍为 `Bearer + JWT`，**前后端兼容不变**。
7. **临时文件空指针** — `edit`/`merge` 的 `finally` 中 `editTemp`/`mergeTemp` 可能为 null 导致 NPE，且清理异常会覆盖业务异常；改为安全删除辅助方法（容忍 null、失败只记日志），并关闭了未释放的 InputStream。
8. **Flask debug=True** — 改为 `FLASK_DEBUG=1` 才开启，默认关闭；host/port 可由环境变量配置。
9. **全局异常处理缺失** — 新增 `GlobalExceptionHandler`（`@RestControllerAdvice`），统一处理业务异常、参数校验异常与兜底异常；对外部不暴露堆栈，返回规范 `Result`。

**兼容性验证**：JWT 修改后 token 格式未变（前端 `http.js` 拦截器仍附加 `Bearer <token>`）；验证码仍为 6 位字符串；前端无需改动。

---

## 五、数据库调整结果

- 对比了两份脚本：根目录 `init.sql` 用 `DROP TABLE`（危险），`deploy/mysql/sql/schema.sql` 用 `CREATE TABLE IF NOT EXISTS`（安全、字段更全）。
- **选定权威脚本**：`deploy/mysql/sql/schema.sql`；根目录 `init.sql` 已改写为与之一致的安全版本。
- 核对实体类/Mapper 字段：`users`、`files`、`records` 三表字段与 `User`/`ImageFile`/`Record` 实体及 BaseMapper 一致（`created_at` 为数据库侧审计字段，实体未映射，不影响 CRUD）。
- 新增 `deploy/mysql/sql/migration_add_created_at.sql`：为旧库幂等补充 `created_at` 列与 `idx_action` 索引，不删改任何数据。
- 未连接、未清空任何数据库。

---

## 六、测试验收结果

| 测试项 | 结果 |
|---|---|
| Maven clean compile | ✅ 通过（EXIT 0） |
| Maven test（8 个新单元测试） | ✅ 通过（EXIT 0），验证码 1 万次生成均为 6 位、随机性达标；JWT 有效期=Redis TTL；前缀校验通过 |
| Maven package | ✅ 通过，产物 46M |
| 前端 npm run build | ✅ 通过（仅 chunk 体积警告，非错误） |
| Python 依赖检查 | ✅ 12 个依赖全部导入成功，缺失 0 |
| Python 核心模块导入 | ✅ `server.py` 导入成功，4 个 AI 路由齐全，模型目录可定位（使用假 Key） |
| Flask debug 逻辑 | ✅ 默认 False，`FLASK_DEBUG=1` 才开启 |
| 配置文件检查 | ✅ application.yml 敏感项全部环境变量化 |
| Git 敏感信息扫描 | ✅ 真实密钥零残留、暂存区无敏感/大文件 |
| Spring Boot 启动 | ✅ 注入假环境变量后正常启动（端口 18081 生效，证明环境变量注入可用） |

**无法在本阶段完成、需如实说明的测试**：
- **端到端业务接口联调**（登录/上传/搜索/编辑/合并）：本机 MySQL(3307)、Redis(6379)、Python(5000) 均未启动，无法实测。Maven 单元测试已用 Mockito 覆盖核心逻辑。
- **AI 能力实测**（图片描述/审核/向量检索/图像编辑）：需要真实模型加载与 DashScope Key 联网调用，按你的要求未使用旧 Key，故未测试。
- **数据库迁移脚本实测**：未连接任何数据库，脚本仅做静态审查，需在部署阶段于测试库验证。

以上项目**均标记为未验证**，未伪造通过结果。

---

## 七、尚未解决的问题 / 需你决策

1. **旧密钥轮换**（需你操作）：DashScope API Key、QQ 邮箱授权码建议尽快吊销。
2. **演示图片取舍**：`uploads/`、`local-oss/` 中的用户图片已按规则忽略，未删除。若 GitHub 展示需要配图，建议另建 `docs/screenshots/` 放少量脱敏截图（需你确认哪些可公开）。
3. **本地 git 状态**：已 `git init` 空仓库但未提交任何内容；正式建仓库时建议确认仓库根目录与 `.gitignore` 是否符合预期。
4. **前端 chunk 过大**：主包 1MB+，属优化项，非阻塞，本阶段按要求未处理。
5. **`local.storage.base-url` 默认值**：当前为 `http://127.0.0.1:8081/files`，浏览器直连会有问题，部署阶段须设为对外域名（已在 .env.example 注明）。

---

## 八、下一阶段（Docker 容器化）建议

1. **编写 Dockerfile**：
   - Java：多阶段构建，`maven:3.8-jdk17` 编译 → `eclipse-temurin:17-jre` 运行，非 root 用户。
   - Python：基于 `python:3.13-slim`，`requirements.txt` 安装依赖，承载 CLIP 模型目录，用 gunicorn 启动（关闭 debug）。
   - 前端：`node:22` 构建 → `nginx:1.24` 托管 `dist`。
2. **重写 `docker-compose.yml`（全栈）**：MySQL、Redis、Java 后端、Python AI、Nginx 五个服务，统一 `aiwear_network`；所有密码走 `.env`；数据卷持久化 `data/`。
3. **修正服务发现**：Nginx `proxy_pass http://aiwear-web-back:8081`（本阶段已按此改好 nginx.conf，需保证 compose 中服务名一致）；Java `PYTHON_SERVICE_BASE_URL=http://aiwear-python:5000`、`REDIS_HOST=aiwear-redis`、`MYSQL_HOST=aiwear-mysql`。
4. **数据库初始化**：用 `deploy/mysql/init/init.sql` 自动加载 inituser + schema；旧库用本阶段新增的迁移脚本。
5. **健康探针**：为 Java/Python 增加 healthcheck，避免依赖未就绪时启动失败。
6. **冒烟测试**：本地起全栈容器，验证登录→上传→搜索→编辑→合并链路，以及 Nginx 静态页面。
7. 容器化通过后，再进入 GitHub 发布与阿里云部署阶段。

---

**本阶段结束，等待你验收。**
