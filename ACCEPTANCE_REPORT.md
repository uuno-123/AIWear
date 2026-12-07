# AIWear 第二阶段验收材料与检查报告

> 生成时间：2026-12-07
> 执行模式：**只读验收** —— 本次未修改任何原项目文件、未删除文件、未运行数据库迁移、未连接任何服务。
> 本报告是本次唯一新建的文件；除它之外，对项目目录的所有操作均为读取与检查。
> 脱敏声明：本报告不含任何真实密钥（API Key、授权码、密码、JWT Secret）。

---

## 材料 1：完整的 `SECOND_PHASE_REPORT.md`

以下为 `SECOND_PHASE_REPORT.md` 的完整内容（逐字读取，共 150 行）：

````markdown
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
````

---

## 材料 2：指定文件的修改后完整内容

### 2.1 `deploy/docker-compose-mid.yml`

```yaml
version: '3.8'
# 启动命令: docker compose -p aiwear -f docker-compose-mid.yml up -d
# 安全提示: 请先复制 deploy/.env.example 为 deploy/.env 并填入真实密码，
#           .env 已被 .gitignore 忽略，绝不要提交到仓库。
services:
  aiwear-mysql:
    container_name: aiwear-mysql
    image: mysql:8.4.2
    ports:
      # 本机已有原生 mysqld 占用 3306，容器映射到 3307 避免冲突
      - "3307:3306"
    volumes:
      # 数据挂载
      - ../data/aiwear/mysql/data:/var/lib/mysql
      # 初始化 SQL（仅首次启动、数据目录为空时执行）
      - ./mysql/init:/docker-entrypoint-initdb.d
      - ./mysql/sql:/opt/sql
    command: [
      'mysqld',
      '--innodb-buffer-pool-size=80M',
      '--character-set-server=utf8mb4',
      '--collation-server=utf8mb4_unicode_ci',
      '--default-time-zone=+8:00',
      '--lower-case-table-names=1',
      '--explicit_defaults_for_timestamp=true',
      '--server-id=1',
      '--log-bin=mysql-bin',
      '--binlog-ignore-db=mysql',
      '--binlog-cache-size=256M',
      '--binlog-format=ROW',
      '--max_connections=2000'
    ]
    restart: always
    networks:
      - aiwear_network
    healthcheck:
      # 账号密码通过环境变量注入，与下方 environment 保持一致
      test: mysql --user=${MYSQL_USER:-aiwear} -h127.0.0.1 --password='${MYSQL_PASSWORD}' -e "SELECT 1;"
      start_period: 30s
      interval: 10s
      timeout: 5s
      retries: 10
    environment:
      TZ: Asia/Shanghai
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:?请在 deploy/.env 中设置 MYSQL_ROOT_PASSWORD}
      MYSQL_DATABASE: ${MYSQL_DB:-ai_wear}             # 数据库名 ai_wear
      MYSQL_USER: ${MYSQL_USER:-aiwear}                # 账号 aiwear
      MYSQL_PASSWORD: ${MYSQL_PASSWORD:?请在 deploy/.env 中设置 MYSQL_PASSWORD}
    ulimits:
      nproc: 65535
      nofile:
        soft: 20000
        hard: 40000

  aiwear-redis:
    container_name: aiwear-redis
    image: redis:7.0.15
    ports:
      - "6379:6379"
    volumes:
      - ./redis/conf/redis.conf:/usr/local/etc/redis/redis.conf
      - ../data/aiwear/redis/data:/data
    command: redis-server /usr/local/etc/redis/redis.conf
    restart: always
    networks:
      - aiwear_network
    healthcheck:
      test: [ "CMD", "redis-cli", "ping" ]
      interval: 10s
      timeout: 5s
      retries: 10

  aiwear-web:
    image: nginx:1.24.0
    container_name: aiwear-web
    restart: always
    networks:
      - aiwear_network
    ports:
      # Windows 系统保留了 80 端口（netsh excludedportrange），改用 8080 对外映射
      - "8080:80"
    volumes:
      - ./nginx/conf/nginx.conf:/etc/nginx/nginx.conf
      - ./nginx/web/dist:/data/aiwear/web/dist
    ulimits:
      nproc: 65535
      nofile:
        soft: 20000
        hard: 40000

networks:
  aiwear_network:
```

### 2.2 `deploy/mysql/sql/inituser.sql`

```sql
-- ============================================================
-- 数据库初始化（幂等，可重复执行）
-- 安全说明：
--   1. 用户 aiwear 及其密码由 docker-compose 的 MYSQL_USER / MYSQL_PASSWORD
--      环境变量在容器首次启动时自动创建，本脚本不再硬编码任何密码。
--   2. 本脚本只负责建库与授权，不会对已有业务表做任何 DROP 操作。
-- ============================================================

CREATE DATABASE IF NOT EXISTS `ai_wear`
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- 若用户已由官方镜像环境变量创建，下面的 GRANT 会直接生效；
-- 若环境中尚未创建（例如手工导入本脚本），请先自行创建用户后再执行授权。
GRANT ALL PRIVILEGES ON `ai_wear`.* TO 'aiwear'@'%';
GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'aiwear'@'%';

FLUSH PRIVILEGES;
```

### 2.3 `AIWear/src/main/java/com/bitejiuyeke/exception/GlobalExceptionHandler.java`

```java
package com.bitejiuyeke.exception;

import com.bitejiuyeke.common.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

// 全局异常处理：统一返回 Result 结构，避免异常堆栈直接暴露给前端
// 安全修复：不再把异常原始信息（可能含敏感数据）返回给调用方
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    // 业务运行时异常（如"只能编辑自己上传的图片"），保留可读信息给前端
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleRuntimeException(RuntimeException e) {
        log.warn("业务异常: {}", e.getMessage());
        return Result.serverError(e.getMessage() == null ? "操作失败" : e.getMessage());
    }

    // @RequestBody @Valid 参数校验失败
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleValidException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败: {}", message);
        return Result.clientError(message.isEmpty() ? "参数错误" : message);
    }

    // @RequestParam / @PathVariable 上的校验失败
    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleConstraintViolation(ConstraintViolationException e) {
        log.warn("参数校验失败: {}", e.getMessage());
        return Result.clientError("参数错误");
    }

    // 兜底：其他所有未预期异常，不对外暴露堆栈细节
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        // 只记录异常类型，不打印可能含敏感数据的堆栈内容
        log.error("系统异常: type={}", e.getClass().getSimpleName());
        return Result.serverError("服务内部错误");
    }

}
```

### 2.4 `AIWear/src/main/java/com/bitejiuyeke/util/JwtUtil.java`

```java
package com.bitejiuyeke.util;

import com.bitejiuyeke.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

// jwt工具类
@Component
@Slf4j
public class JwtUtil {

    // 请求头中 Bearer 前缀（含空格），长度 7
    private static final String BEARER_PREFIX = "Bearer ";

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Value("${jwt.secret}")
    private String secret;

    // 单位：小时
    @Value("${jwt.expiration}")
    private Long expiration;

    // 缓存前缀key
    private static final String USER_TOKEN_KEY_PREFIX = "jwt:user:";

    public String generateToken(User user) {

        String userKey = USER_TOKEN_KEY_PREFIX + user.getId();
        if (redisTemplate.hasKey(userKey)) {
            return redisTemplate.opsForValue().get(userKey);
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", user.getId());
        claims.put("username", user.getUsername());

        Date now = new Date();
        // 修复：JWT 有效期 = expiration 小时，与下方 Redis TTL 保持一致
        // 原代码多乘了 2，导致令牌本身 4 小时有效但 Redis 缓存 2 小时就过期，用户会莫名掉线
        Date expireDate = new Date(now.getTime() + expiration * 60 * 60 * 1000);

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));

        // 生成的令牌
        String token = Jwts.builder()
                .setClaims(claims)
                .setIssuedAt(now)
                .setExpiration(expireDate)
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
        redisTemplate.opsForValue().set(userKey, token, expiration, TimeUnit.HOURS);

        return token;
    }

    // 先来获取token（修复：规范校验 Bearer 前缀，不再盲目 substring(7)）
    public String parseToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new RuntimeException("缺少请求头令牌！");
        }
        if (!authorization.startsWith(BEARER_PREFIX)) {
            throw new RuntimeException("令牌格式错误，应以 Bearer 开头");
        }
        String token = authorization.substring(BEARER_PREFIX.length());
        if (token.isBlank()) {
            throw new RuntimeException("请求头令牌为空！");
        }
        return token;
    }

    // 从token中解析userId
    private Claims getClaims(String token) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    // 根据token获取userId
    public Long getUserId(String token) {
        Claims claims = getClaims(token);
        return Long.valueOf(claims.get("userId").toString());
    }

    // 删除令牌
    public boolean removeToken(String token) {
        if (token == null || token.isBlank()) {
            return true;
        }
        Claims claims = getClaims(token);
        Long userId = Long.valueOf(claims.get("userId").toString());
        String tokenKey = USER_TOKEN_KEY_PREFIX + userId;
        if (redisTemplate.hasKey(tokenKey)) {
            return redisTemplate.delete(tokenKey);
        }
        return false;
    }

}
```

### 2.5 `.gitignore`

```
# ============================================================
# AIWear 根目录 .gitignore
# 目标：敏感信息 / 依赖缓存 / 数据产物 一律不进入 Git 仓库
# 注意：本文件只阻止文件被跟踪，不会删除磁盘上的任何文件
# ============================================================

# ---------- 敏感信息：环境变量文件 ----------
.env
.env.*
!.env.example
!*.env.example
*.env
# 允许提交示例文件（占位值，不含真实密钥）

# ---------- Java 构建产物 ----------
target/
*.class
*.jar
*.war
!.mvn/wrapper/maven-wrapper.jar

# ---------- Python ----------
.venv/
venv/
__pycache__/
*.py[cod]
*.egg-info/
.pytest_cache/

# ---------- 前端 ----------
node_modules/
dist/
dist-ssr/
*.local

# ---------- 大体积资产（模型 / 数据 / 用户图片，不进仓库） ----------
models/
AIWearPython/models/
data/
uploads/
AIWear/uploads/
local-oss/
AIWear/local-oss/

# ---------- 日志与临时文件 ----------
*.log
logs/
*.tmp
*.temp
*.bak
*.swp
~$*

# ---------- IDE / 系统 ----------
.idea/
*.iml
.vscode/
.DS_Store
Thumbs.db

# ---------- 备份目录（如误建在项目内则忽略） ----------
AIWear_backup_*/
*.zip
*.tar.gz
```

---

## 材料 3：数据库迁移脚本完整内容

`deploy/mysql/sql/migration_add_created_at.sql`：

```sql
-- ============================================================
-- AIWear 旧库迁移脚本：为旧版表结构补充 created_at 列与 idx_action 索引
--
-- 适用场景：数据库已经用旧版 init.sql 建过表（无 created_at / action 索引）
-- 该脚本全部使用 IF NOT EXISTS / 列存在性判断，可安全重复执行，
-- 不会删除或修改任何已有业务数据。
--
-- 使用方式：
--   mysql -u<user> -p ai_wear < migration_add_created_at.sql
-- ============================================================

USE ai_wear;

-- MySQL 不支持 ADD COLUMN IF NOT EXISTS，用存储过程做列存在性判断
DROP PROCEDURE IF EXISTS aiwear_add_column;
DELIMITER //
CREATE PROCEDURE aiwear_add_column(IN tbl VARCHAR(64), IN col VARCHAR(64), IN ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN ', ddl);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //
DELIMITER ;

CALL aiwear_add_column('users',   'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");
CALL aiwear_add_column('files',   'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");
CALL aiwear_add_column('records', 'created_at', "created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'");

-- 索引（MySQL 用 information_schema.STATISTICS 判断）
DROP PROCEDURE IF EXISTS aiwear_add_index;
DELIMITER //
CREATE PROCEDURE aiwear_add_index(IN tbl VARCHAR(64), IN idx VARCHAR(64), IN ddl TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND INDEX_NAME = idx
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD INDEX ', ddl);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //
DELIMITER ;

CALL aiwear_add_index('records', 'idx_action', "`idx_action` (`action`)");

DROP PROCEDURE IF EXISTS aiwear_add_column;
DROP PROCEDURE IF EXISTS aiwear_add_index;
```

> 本次**未执行**该脚本（验收模式禁止运行迁移）。

---

## 材料 4：`application.yml` 环境变量配置部分（真实值已脱敏）

以下只列出涉及环境变量的配置行。经检查，该文件中**不含任何真实值**：敏感项均为 `${变量名:默认值}` 形式，默认值要么是空串、要么是标注为开发占位的字符串、要么是非敏感端口/地址。

```yaml
server:
  port: ${SERVER_PORT:8081}

spring:
  servlet:
    multipart:
      max-file-size: ${MAX_FILE_SIZE:50MB}
      max-request-size: ${MAX_REQUEST_SIZE:50MB}
  datasource:
    url: jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3307}/${MYSQL_DB:ai_wear}?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&characterEncoding=utf8
    username: ${MYSQL_USER:aiwear}
    password: ${MYSQL_PASSWORD:}                      # 脱敏：空默认，真实值来自环境变量
  data:
    redis:
      host: ${REDIS_HOST:127.0.0.1}
      port: ${REDIS_PORT:6379}
      database: ${REDIS_DB:0}
      timeout: ${REDIS_TIMEOUT:2000ms}
  mail:
    host: ${MAIL_HOST:smtp.qq.com}
    port: ${MAIL_PORT:587}
    username: ${MAIL_USERNAME:}                       # 脱敏：空默认
    password: ${MAIL_PASSWORD:}                       # 脱敏：空默认，授权码来自环境变量

mybatis-plus:
  configuration:
    log-impl: ${MYBATIS_LOG_IMPL:org.apache.ibatis.logging.nologging.NoLoggingImpl}

jwt:
  secret: ${JWT_SECRET:<开发占位串，非真实密钥>}      # 脱敏展示：实际为 32+ 位开发占位值
  expiration: ${JWT_EXPIRATION_HOURS:2}

local:
  storage:
    dir: ${LOCAL_STORAGE_DIR:local-oss}
    base-url: ${LOCAL_STORAGE_BASE_URL:http://127.0.0.1:8081/files}
    max-size: ${LOCAL_STORAGE_MAX_SIZE:52428800}

python:
  service:
    base-url: ${PYTHON_SERVICE_BASE_URL:http://127.0.0.1:5000}
```

**脱敏核验结论**：`application.yml` 中无真实密码/授权码/JWT 密钥；唯一的"看似值"是 JWT 的本地开发占位串（不含真实语义），生产须通过 `JWT_SECRET` 覆盖。

---

## 材料 5：Nginx 完整配置 + Docker Compose 中 Java 服务名称与端口

### 5.1 `deploy/nginx/conf/nginx.conf` 完整内容

```nginx
worker_processes auto;
worker_cpu_affinity auto;
# 最大打开文件数，可设置为系统优化后的ulimit -HSn的结果，调整系统文件描述和这个问题有相同之处
# 需要调整系统打开文件数量
worker_rlimit_nofile 65535;

events {
    use epoll;
    worker_connections  10000;
    multi_accept on;
}

http {
    include       mime.types;
    default_type  application/octet-stream;
    sendfile        on;
    keepalive_timeout  65;
    client_max_body_size 10m;

    # WebSocket连接升级映射
    map $http_upgrade $connection_upgrade {
        default upgrade;
        '' close;
    }

    # 服务端
    server {
        listen       80;
        server_name  "";
        client_max_body_size 100M;

        # 前端所有 /api/ 请求统一走 Java 后端（8081）
        # 说明：前端只调用 Java 接口（/api/user、/api/file、/api/record）；
        #      Python AI 服务（5000）由 Java 后端在容器网络内部调用，不对公网暴露，
        #      因此这里不再把 /api/ 指向 Flask。
        # Docker 部署时用服务名 aiwear-web-back；本地直连可用 127.0.0.1:8081。
        location ^~ /api/ {
            proxy_pass http://aiwear-web-back:8081;
            proxy_http_version 1.1;
            proxy_set_header Host $host;
            proxy_set_header X-Real-IP $remote_addr;
            proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
            proxy_set_header X-Forwarded-Proto $scheme;
            # 图片上传/AI 处理耗时较长，放宽超时
            proxy_read_timeout 300s;
            proxy_send_timeout 300s;
        }

        # 静态文件服务 - 前端应用
        location / {
            root   /data/aiwear/web/dist;
            try_files $uri $uri/ /index.html;
            index  index.html index.htm;
        }
    }
}
```

### 5.2 Docker Compose 中 Java 服务的名称和端口配置 —— 检查结果

**重要发现：当前 `docker-compose-mid.yml` 中并没有 Java 后端服务。**

该 compose 文件目前只定义了 3 个中间件服务：

| 服务名 | 镜像 | 端口映射 |
|---|---|---|
| `aiwear-mysql` | mysql:8.4.2 | `3307:3306` |
| `aiwear-redis` | redis:7.0.15 | `6379:6379` |
| `aiwear-web` | nginx:1.24.0 | `8080:80` |

而 Nginx 中 `proxy_pass http://aiwear-web-back:8081;` 指向的服务名 **`aiwear-web-back` 在当前 compose 中不存在**。也就是说：

- Nginx 已按"Java 服务名为 `aiwear-web-back`、监听 8081"的约定配置好；
- 但承载该服务的 Java 容器尚未加入 compose（这是第三阶段容器化的任务，第二阶段报告第八节已明确列为待办）；
- 因此当前 compose 若单独启动，前端 `/api/` 请求会因上游服务名无法解析而返回 502。

**结论**：Nginx 侧配置正确且自洽；Compose 侧 Java 服务缺失属于预期内的阶段边界（第二阶段不含容器化），需在第三阶段补齐一个名为 `aiwear-web-back`、容器内监听 `8081` 的 Java 服务，二者才能对接。

---

## 材料 6：8 个单元测试的名称、内容与执行结果

测试框架：JUnit 5 + Mockito（通过 `spring-boot-starter-test`，test scope）。测试不依赖真实 Redis/数据库。

**执行结果汇总**（读取自 `target/surefire-reports/*.txt`）：
- `JwtUtilTest`：Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
- `VerificationCodeServiceTest`：Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
- 合计 8 个测试，**全部通过**。

| # | 测试方法 | 测试内容 | 结果 |
|---|---|---|---|
| 1 | `JwtUtilTest.generateToken_shouldExpireAtSameTimeAsRedisTtl` | 生成 token 后解析 JWT 的 `exp - iat`，断言等于 `expiration` 小时（2h），并验证 Redis `set(key, token, 2, HOURS)`，确保 JWT 有效期与 Redis TTL 一致 | PASS |
| 2 | `JwtUtilTest.parseToken_shouldAcceptValidBearerPrefix` | 传入 `Bearer abc.def.ghi`，断言返回裸 token `abc.def.ghi`，验证前后端 Bearer 约定兼容 | PASS |
| 3 | `JwtUtilTest.parseToken_shouldRejectMissingOrWrongPrefix` | 对 null、空串、无前缀、仅 `Bearer `、小写 `bearer abc` 五种输入，断言均抛出 RuntimeException | PASS |
| 4 | `JwtUtilTest.getUserId_shouldParseCorrectUserId` | 生成 token 后调用 `getUserId`，断言解析出的 userId 为 10000001 | PASS |
| 5 | `VerificationCodeServiceTest.generateCode_shouldAlwaysBeSixDigits` | 循环 1 万次生成验证码，断言每次均为 6 位纯数字且在 100000~999999 范围，并断言随机性（不同值 > 1000 个） | PASS |
| 6 | `VerificationCodeServiceTest.saveCode_shouldStoreWithFiveMinuteExpiry` | 调用 `saveCode`，验证 Redis `set(key, code, 5L, MINUTES)`，确认 5 分钟过期 | PASS |
| 7 | `VerificationCodeServiceTest.verifyCode_shouldConsumeOnlyOnMatch` | 错误验证码校验失败且不删除；正确验证码校验通过并删除一次，验证"仅通过才消费"逻辑 | PASS |
| 8 | `VerificationCodeServiceTest.verifyCode_shouldHandleNullInput` | 传入 null 验证码，断言返回 false 且不抛空指针（修复 NPE） | PASS |

> 备注：首次运行时测试 #6 曾因断言参数类型写成 `5`（Integer）而与实际 `5L`（Long）不匹配失败一次，已修正断言为 `5L` 后全部通过；此为测试代码断言问题，非业务缺陷。

---

## 材料 7：Git 忽略规则验证结果

使用 `git check-ignore` 对指定路径逐一验证（只读）：

| 路径 | 是否被忽略 | 说明 |
|---|---|---|
| `AIWearPython/.env` | ✅ IGNORED | 真实密钥文件，正确忽略 |
| `AIWearPython/.venv/` | ✅ IGNORED | Python 虚拟环境，正确忽略 |
| `AIWearPython/models/` | ✅ IGNORED | CLIP 模型权重（1.2G），正确忽略（运行必需但不进仓库，部署时单独处理） |
| `AIWearPython/data/` | ✅ IGNORED | 由根目录规则 `data/` 覆盖；该目录当前实际不存在（数据卷在项目根 `data/`），规则仍生效 |
| `AIWear/src/main/resources/application.yml` | ❌ NOT-IGNORED | **符合预期**：这是已脱敏的运行必需配置，必须可提交，不应被忽略 |
| `fronted/node_modules/` | ✅ IGNORED | 前端依赖，正确忽略 |
| `AIWear/target/` | ✅ IGNORED | 构建产物，正确忽略 |

补充验证：`.env.example`、`AIWearPython/.env.example`、`deploy/.env.example` 三个示例文件均 **NOT-IGNORED**（可见、可提交），符合设计。

---

## 材料 8：是否存在未纳入 21 个文件变更清单的修改

方法：将完整备份目录 `AIWear_backup_20261207` 与当前项目目录做逐文件对比（`diff -rq`，排除大目录/构建产物/.git）。

**结果：21 个业务文件清单之外的差异项共 6 类，均非业务代码修改：**

| 差异项 | 性质 | 是否属于业务修改 |
|---|---|---|
| `SECOND_PHASE_REPORT.md` | 第二阶段生成的报告文件 | 否（交付物） |
| `ACCEPTANCE_REPORT.md` | 本报告（本次新建） | 否（交付物） |
| `.workbuddy/memory/2026-12-07.md` | 工作日志（记忆系统要求） | 否（非项目代码） |
| `.git/`（空仓库，无任何 commit） | 仅为验证 `.gitignore` 而 `git init` | 否（版本控制元数据） |
| `AIWear/target/*.jar`、`target/classes/` | 编译/打包重新生成的构建产物 | 否（已被 gitignore） |
| `fronted/dist/` | 前端 `npm run build` 重新生成的构建产物 | 否（已被 gitignore） |

**结论**：除上述交付物、工作日志、空 git 仓库与构建产物外，**没有发现任何游离于 21 个文件清单之外的业务代码或配置修改**。原项目的数据、模型权重、用户图片均未被改动或删除（备份与当前在大目录层面一致）。

---

## 额外检查

### 额外检查 1：MySQL 官方镜像 `MYSQL_USER`/`MYSQL_PASSWORD` 初始化机制与 SQL/Compose 的兼容性

**机制梳理**（基于 mysql:8.4.2 官方镜像行为，静态推断，未实机运行）：

1. 首次启动时，若 `/var/lib/mysql` 为空，入口脚本按以下顺序执行：先设置 root 密码 → 创建 `MYSQL_DATABASE` 指定的库 → 创建 `MYSQL_USER`/`MYSQL_PASSWORD` 用户并授予该库权限 → 执行 `/docker-entrypoint-initdb.d/` 下的脚本。
2. 当前 compose 挂载：`./mysql/init:/docker-entrypoint-initdb.d`，其中 `init.sql` 内容为 `source /opt/sql/inituser.sql; source /opt/sql/schema.sql;`（`./mysql/sql` 挂载到 `/opt/sql`）。
3. `inituser.sql` 使用 `CREATE DATABASE IF NOT EXISTS ai_wear`（与 `MYSQL_DATABASE: ai_wear` 幂等一致）+ `GRANT ... TO 'aiwear'@'%'`。

**兼容性结论：基本兼容**，理由：
- 用户 `aiwear` 由官方镜像的 `MYSQL_USER/MYSQL_PASSWORD` 在创建库之后、执行 initdb 脚本之前建立，因此 `inituser.sql` 中的 `GRANT ... TO 'aiwear'@'%'` 能找到该用户，不会报 "user does not exist"。
- `CREATE DATABASE IF NOT EXISTS` 与 `MYSQL_DATABASE` 重复但幂等，无冲突。
- `schema.sql` 用 `CREATE TABLE IF NOT EXISTS`，不会破坏官方镜像可能的初始化。

**需留意的两个点（建议第三阶段处理，本次不改）**：
1. **用户名耦合**：`inituser.sql` 中硬编码了 `'aiwear'@'%'`。若将来在 `.env` 中把 `MYSQL_USER` 改成其他名字，GRANT 会授予一个不存在的用户而报错。建议第三阶段把用户名也参数化，或在文档中明确"用户固定为 aiwear"。
2. **healthcheck 密码中的特殊字符**：`test: mysql ... --password='${MYSQL_PASSWORD}'` 使用单引号包裹，常规密码（含 `@`）安全；若密码本身含单引号则需额外转义。当前 `.env.example` 的占位密码不含该情况。

> 本次未连接数据库、未启动容器，以上为静态配置审查结论，需在第三阶段实机验证。

### 额外检查 2：JWT 生成、解析、Redis 存储与过期时间是否一致

逐环节核对（代码静态分析 + 单元测试）：

| 环节 | 实现 | 一致性 |
|---|---|---|
| 生成 `generateToken` | claims 写入 `userId`、`username`；`iat=now`；`exp=now + expiration*60*60*1000`（默认 2 小时）；HS256 签名，密钥来自 `jwt.secret` | ✅ |
| Redis 存储 | `set("jwt:user:{userId}", token, expiration, TimeUnit.HOURS)` —— TTL 同为 2 小时 | ✅ 与 JWT exp 一致 |
| 解析 `parseToken` | 校验非空、校验 `Bearer ` 前缀、`substring("Bearer ".length())` 取裸 token | ✅ 与前端 `Authorization: Bearer <token>` 一致 |
| 解析 `getClaims/getUserId` | 用同一 `jwt.secret` 验签并解析 `userId` | ✅ 与生成端对称 |
| 删除 `removeToken` | 从 token 解析 `userId` → 删除 `jwt:user:{userId}` | ✅ key 与存储端一致 |

**结论：JWT 生成/解析/存储/过期四者一致。** 单元测试 #1 已断言 `exp-iat == Redis TTL`，#2/#3 已断言前缀解析兼容，均通过。

**两个非本次引入的既有行为（仅提示，非缺陷）**：
- 同一用户重复登录时，`generateToken` 发现 Redis 已有 key 会直接返回旧 token（不刷新有效期），这是原有逻辑，第二阶段未改动。
- 令牌本身不存储于 Redis 之外的持久化介质，服务重启后 Redis 无数据则旧 token 的 `getUserId` 仍可解析（验签通过），但登出/缓存语义以 Redis 为准。

### 额外检查 3：`GlobalExceptionHandler` 是否保留原有业务错误码与响应格式

**响应格式核对**：全项目统一使用 `Result`（字段 `code`/`message`/`data`）：`success=200`、`clientError=400`、`serverError=500`。`GlobalExceptionHandler` 的四个方法分别返回 `Result.serverError(...)`、`Result.clientError(...)`、`Result.clientError(...)`、`Result.serverError(...)`，**格式与原有一致**，业务异常码仍为 500、参数校验为 400。

**⚠️ 发现一个需要注意的交互问题（本次只读，未修复）**：

`ApiLogAspect` 的环绕通知中，`joinPoint.proceed()` 抛出异常后执行的是：

```java
} catch (Throwable e) {
    log.error(...);
    return Result.serverError("服务内部错误");   // 捕获后直接返回，不重新抛出
}
```

由于所有 Controller 方法（User/File/Record）都标注了 `@ApiLog`，当业务方法抛出 `RuntimeException`（如"只能编辑自己上传的图片"、"验证码不存在或者已经过期"）时：

1. 异常会先被 `ApiLogAspect` 捕获并转换成固定文案 `Result.serverError("服务内部错误")`（code=500）；
2. 异常不再向外抛出，因此 `GlobalExceptionHandler` 对这些接口**实际上不会被触发**；
3. 结果是：前端收到的 message 变为笼统的"服务内部错误"，**原有可读的业务错误信息会丢失**，用户体验下降；同时全局异常处理的价值被削弱。

**影响评估**：不影响 HTTP 状态与 code（仍为 500），前端 `http.js` 的错误处理逻辑仍可工作；但业务错误文案退化，且 `GlobalExceptionHandler` 形同虚设。

**建议（留待你决策，本次未改）**：将 `ApiLogAspect` 的 catch 块改为 `throw e;`（让异常继续抛给 `GlobalExceptionHandler` 统一处理），或改为只记录日志、不接管返回值。这样既保留日志脱敏，又能让全局异常处理真正生效并保留业务错误文案。

### 额外检查 4：`.gitignore` 是否会错误忽略项目运行必需的源文件

逐条审查忽略规则与项目文件类型的交集：

| 规则 | 影响范围 | 是否误伤运行必需源文件 |
|---|---|---|
| `*.jar` | 所有 jar | 否 —— 项目无运行必需的自定义 jar；`!.mvn/wrapper/maven-wrapper.jar` 还额外放行 Maven wrapper；`target/` 本就是构建产物 |
| `*.class` / `target/` | 编译产物 | 否 |
| `models/`、`AIWearPython/models/` | CLIP 权重 | 否（业务上必需，但属大体积资产，设计上不进仓库；部署时单独提供，非"错误忽略源文件"） |
| `data/` | 数据卷 | 否（持久化数据，不应进仓库） |
| `dist/` | 前端构建产物 | 否（由 `npm run build` 生成，部署时构建） |
| `node_modules/`、`.venv/` | 依赖 | 否 |
| `*.env` / `.env` / `.env.*` | 环境变量 | 否；且 `!.env.example`、`!*.env.example` 已放行示例文件 |
| `.idea/`、`*.iml`、`.vscode/` | IDE 配置 | 否 |

**结论：`.gitignore` 没有错误忽略任何 Java/Python/Vue 源文件、构建配置（pom.xml、package.json、vite.config.js）、SQL 脚本、Nginx/Redis 配置或应用配置（application.yml 已验证可见）。** 唯一"运行必需但不进仓库"的是模型权重与数据卷，属刻意设计，需在容器化阶段通过挂载/COPY 解决，而非 gitignore 缺陷。

---

## 总体验收结论

1. 第二阶段承诺的 21 个业务文件变更**均已落地**，未发现清单外的游离业务修改。
2. 敏感信息整改到位，`application.yml` 与所有配置文件无真实值，`.env` 被正确忽略。
3. 9 项 Bug 修复中，8 项经代码静态检查确认无误；8 个单元测试全部通过。
4. JWT 一致性、MySQL 初始化机制、`.gitignore` 源文件放行——三项额外检查均通过（MySQL 有 1 个用户名耦合提示）。
5. **需你决策的遗留项（本次禁止修改，未处理）**：
   - `ApiLogAspect` 吞异常导致 `GlobalExceptionHandler` 对带 `@ApiLog` 接口不生效、业务错误文案丢失（建议改为重新抛出异常）。
   - Compose 中缺少名为 `aiwear-web-back:8081` 的 Java 服务（属第三阶段容器化任务）。
   - `inituser.sql` 用户名硬编码 `'aiwear'`，与 `.env` 的 `MYSQL_USER` 存在耦合。
   - 旧 API Key / 邮箱授权码仍建议你手动吊销轮换。

**本次为只读验收，未修改任何原项目文件。等待你验收决策。**
