# 第二阶段验收后补丁修复报告（PATCH_ACCEPTANCE_REPORT）

生成时间：2026-12-07
修复范围：仅限第二阶段验收发现的两个问题
模式：补丁修复（已按限制执行，未上传 GitHub、未部署、未连接生产数据库、未运行数据库迁移、未删除任何模型/数据/上传文件/本地配置）

---

## 一、修改文件清单

本次共涉及 **3 个文件**（哈希基线对比确认，无其他文件被触及）：

| # | 文件 | 类型 | 对应问题 |
|---|---|---|---|
| 1 | `AIWear/src/main/java/com/bitejiuyeke/log/ApiLogAspect.java` | 修改 | 问题一 |
| 2 | `AIWear/src/test/java/com/bitejiuyeke/log/ApiLogAspectTest.java` | 新增 | 问题一（测试） |
| 3 | `deploy/mysql/sql/inituser.sql` | 修改 | 问题二 |

未修改（检查后确认无需改动）：`docker-compose-mid.yml`、`.env.example`、`.env`、`application.yml`、`GlobalExceptionHandler.java`、`schema.sql`、`nginx.conf`、`pom.xml` 及全部业务代码。

---

## 二、问题一修复：ApiLogAspect 异常传播

### 2.1 修改前行为
`around()` 的 `catch (Throwable e)` 中直接 `return Result.serverError("服务内部错误")`，导致：
- 业务异常被吞掉，`GlobalExceptionHandler` 无法处理；
- 原有业务错误文案（如"只能编辑自己上传的图片"）丢失，前端只能看到固定文案"服务内部错误"。

### 2.2 修复方式
- `catch (Throwable e)` 改为 `throw e;`——异常原样继续抛出，交由 `GlobalExceptionHandler` 统一转换。切点方法签名增加 `throws Throwable`，符合环绕通知规范。
- **保留**请求日志功能：方法名、请求路径、请求方法、请求参数记录逻辑全部保留。
- **保留**脱敏能力：`SENSITIVE_PARAM_NAMES` 集合与 `isSensitive()` 判断未改动，密码/Token/验证码等仍记录为 `***`；响应体仍不打印。
- **避免重复日志**：切面在异常路径**不再打印任何日志**，异常日志统一由 `GlobalExceptionHandler` 记录（业务异常 `warn`、兜底异常 `error`），同一异常只记录一次。
- 正常请求路径完全不变：仍返回 `joinPoint.proceed()` 的原始结果，`Result` 的 code/message/data 结构不变，前后端接口格式不受影响。

### 2.3 修复后效果
- 业务 `RuntimeException` → 传播到 `handleRuntimeException` → HTTP 200 + `Result{code:500, message:"原始业务错误文案"}`。
- 受检异常 → 原样传播 → `handleException` 兜底 → HTTP 500 + `Result{code:500, message:"服务内部错误"}`，不暴露堆栈。
- 前端 `http.js` 拦截器仍按 `code !== 200` 判定业务错误并展示 `message`，契约不变；JWT 失效识别逻辑（`code===500` 且 message 含 `jwt expired`）在新的传播路径下反而能正常工作（此前被固定文案覆盖会失效）。

### 2.4 新增测试（5 个，见 `ApiLogAspectTest.java`）
| 测试方法 | 验证内容 | 结果 |
|---|---|---|
| `businessException_shouldPropagateInsteadOfBeingConvertedToResult` | `@ApiLog` 方法抛业务异常时不被转换成普通 `Result`，且文案经全局处理器后保留 | 通过 |
| `checkedException_shouldPropagateToFallbackHandler` | 受检异常原样传播，由兜底处理器返回固定文案 | 通过 |
| `successResult_shouldPassThroughUnchanged` | 正常返回 `Result` 的 code/message/data 不变 | 通过 |
| `sensitiveParams_shouldBeMaskedInLog` | password/token 在日志中为 `***`，成功日志保留 | 通过 |
| `aspect_shouldNotLogExceptionAgain` | 异常路径切面日志条数为 0，无重复记录 | 通过 |

---

## 三、问题二修复：MySQL 初始化用户名耦合

### 3.1 检查结论
| 文件 | 检查结果 |
|---|---|
| `docker-compose-mid.yml` | `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_DATABASE` / `MYSQL_ROOT_PASSWORD` 已全部通过 Compose 环境变量注入（均可从 `deploy/.env` 读取），符合要求，**无需修改** |
| `.env.example` | 已含 `MYSQL_ROOT_PASSWORD` / `MYSQL_DB` / `MYSQL_USER` / `MYSQL_PASSWORD` 变量及占位值，符合要求，**无需修改** |
| `inituser.sql`（修改前） | 硬编码 `'aiwear'@'%'` 与库名 `ai_wear`，并执行 `CREATE DATABASE` + 两条 `GRANT`。一旦 `.env` 改 `MYSQL_USER`，GRANT 会指向不存在的用户导致初始化失败——耦合问题确认存在 |

### 3.2 修复方式
将 `inituser.sql` 改为**纯注释说明文件**（不执行任何 SQL），理由：
1. MySQL 官方镜像首次初始化时，会先用 `MYSQL_ROOT_PASSWORD` 设置 root、`MYSQL_DATABASE` 建库、`MYSQL_USER`+`MYSQL_PASSWORD` 建用户并**自动 GRANT 该用户对该库的全部权限**——用户名/密码/授权已由环境变量完整覆盖，原脚本中的 `CREATE DATABASE`/`GRANT` 是冗余且引入耦合的操作。
2. 移除冗余 `GRANT REPLICATION SLAVE/CLIENT ON *.*`（项目为单机演示，无复制需求，缩小权限面更安全）。
3. **按用户要求未删除该文件**：`mysql/init/init.sql` 中仍 `source /opt/sql/inituser.sql`，保留空文件可确保 source 不因文件缺失报错。
4. 未引入任何 Shell 字符串替换机制。

### 3.3 初始化顺序（文件内已注释说明，静态确认正确）
```
官方镜像：MYSQL_ROOT_PASSWORD → 建库(MYSQL_DATABASE) → 建用户+授权(MYSQL_USER/PASSWORD)
   ↓
/docker-entrypoint-initdb.d/init.sql
   ├─ source /opt/sql/inituser.sql   （本文件，仅注释，无操作）
   └─ source /opt/sql/schema.sql     （USE ai_wear; 建三张表，IF NOT EXISTS 幂等）
```
修改用户名/密码只需改 `deploy/.env`，无需改动 SQL 文件。

---

## 四、测试结果（均真实执行）

| 检查项 | 命令 / 方式 | 结果 |
|---|---|---|
| Maven 编译 | `mvn clean compile -DskipTests` | ✅ EXIT 0 |
| Maven 测试 | `mvn clean test` | ✅ EXIT 0，**13 个测试全部通过**（ApiLogAspectTest 5 + JwtUtilTest 4 + VerificationCodeServiceTest 4；Failures 0 / Errors 0） |
| Maven 打包 | `mvn package -DskipTests` | ✅ EXIT 0，产物 `AIWear-1.0-SNAPSHOT.jar` 46M |
| 敏感信息泄露 | 全项目密钥关键字扫描（排除备份/venv/target/node_modules/models/data/.git） | ✅ 零残留；真实密钥仅存于被 gitignore 的 `AIWearPython/.env` |
| inituser.sql 硬编码 | `grep IDENTIFIED BY / 'aiwear' / CREATE USER` | ✅ 无硬编码用户名/密码 |
| Git 忽略规则 | `git check-ignore` 逐路径验证 | ✅ `.env`/`.venv`/`node_modules`/`target`/`models`/`data` 全部 IGNORED；`application.yml` 正确 NOT-IGNORED（已脱敏的运行必需配置） |
| 暂存区敏感文件 | `git add -A -n` 模拟（104 文件） | ✅ 无 `.env`/venv/model/data/target 进入暂存区 |
| 修改范围 | 修改前后 MD5 哈希基线对比（62→63 文件） | ✅ 仅 3 个预期文件变动，其余 60 个文件哈希不变 |

---

## 五、仍然存在的限制

1. **未做运行时集成验证**：按限制未启动 MySQL/Redis/Flask、未连接生产数据库、未运行数据库迁移。MySQL 初始化顺序为静态分析结论（依据官方镜像行为），未实际启动容器验证。
2. **schema.sql 仍硬编码库名 `ai_wear`**：`USE ai_wear;` 与 Compose 的 `MYSQL_DB` 默认值一致，正常部署无问题；若改成其他库名需同步修改此文件。本次因不属于两个问题范围未改动。
3. **init.sql 的 `source` 机制依赖 MySQL 客户端**：纯注释文件可被 `source` 正常跳过（无可执行语句），此为静态确认，未实测容器。
4. **未测试真实 AI 能力**：DashScope Key、本地 CLIP 模型、端到端接口联调均未测试（需真实密钥、模型与联网环境）。
5. **git init 空仓库仍在**：第二阶段为验证 `.gitignore` 创建的空仓库（无任何提交）保留，正式建仓时需确认仓库根目录。
6. **旧密钥仍需人工轮换**：DashScope API Key 与 QQ 邮箱授权码曾明文存于本地文件，建议在平台侧吊销并轮换（本次未接触、未输出任何真实密钥）。

---

## 六、结论

两个验收问题均已修复并通过测试：
- **问题一**：异常正确传播至全局异常处理器，业务文案保留、响应格式不变、脱敏保留、无重复日志；5 个新增测试覆盖全部约束。
- **问题二**：`inituser.sql` 不再硬编码用户名/密码，全部交由 Compose 环境变量管理，初始化顺序职责清晰，文件按要求保留未删除。

修改范围经哈希核验仅限 3 个文件，无越界改动。等待人工验收。
