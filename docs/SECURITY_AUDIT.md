# AIWear 公开仓库安全审计（整改后复审）

审计时间：2026-12-07
审计对象：本地工作区 `E:/PythonProject/PythonProject/AIWear`、全部 Git 提交历史、公开仓库 `https://github.com/uuno-123/AIWear`
提交数量：复审时 4 个历史提交（`f7337a6`、`0a56d3c`、`bdf2366`、`a418f46`）；本轮整改提交后为 5 个。
**本文不输出任何密钥值。**

## 1. 发布结论

- 4 个历史提交逐一扫描：真实 DashScope Key、邮箱 SMTP 授权码、JWT 密钥、数据库密码、SSH 私钥、GitHub Token 均 **0 命中**。唯一相似项是 `JwtUtilTest` 中用于单元测试的测试用字符串，不构成凭据。
- 本轮工作区改动另行扫描：`server.py`、`application.yml`、`docker-compose.yml`、4 个 `.env.example`、README 与 docs 中均无真实密钥；新增的 `PYTHON_INTERNAL_TOKEN` 只以占位符和环境变量引用形式出现。
- 被忽略的 `AIWearPython/.env` 含一个真实格式的 DashScope Key（`sk-ws-` 前缀），**未进入 Git 历史、未提交、不会随公开仓库泄露**。由于它曾以本地真实凭据形式存在，**建议持有人轮换 / 吊销该 Key 及旧邮箱授权码**。
- 用户图片、模型权重、数据库数据、日志、`.venv`、`target/`、`dist/`、`node_modules/` 均被 `.gitignore` 排除且未被跟踪。

结论：**公开仓库无真实密钥与用户数据**。剩余风险属于运行时安全边界和未验证链路，见第 4 节。

## 2. 检查范围与结果

| 检查项 | 结果 |
|---|---|
| `.gitignore` 覆盖 `.env` / `.env.*` / `*.env`，保留 `.env.example` | 通过 |
| `target/`、`dist/`、`node_modules/`、`.venv/`、`__pycache__/` | 通过，均未跟踪 |
| `models/`、`data/`、`uploads/`、`local-oss/` | 通过，均未跟踪 |
| 图片 / 模型 / 数据库 / 私钥 / 证书扩展名 | 通过；仅跟踪前端 UI 静态素材与 SQL 表结构脚本 |
| 4 个历史提交全量密钥扫描 | 通过，0 命中 |
| 本轮工作区改动密钥扫描 | 通过，0 命中 |
| `git diff --check` | 通过 |
| Java `application.yml` 密钥 | 通过：`MYSQL_PASSWORD`、`JWT_SECRET` 无默认值；`MAIL_PASSWORD`、`REDIS_PASSWORD` 默认空 |
| Python 服务令牌 | 通过：`PYTHON_INTERNAL_TOKEN` 仅从环境变量读取，代码无硬编码 |
| Compose 令牌注入 | 通过：Java 与 Python 从同一个 `${PYTHON_INTERNAL_TOKEN:-}` 注入；静态 `config` 校验通过 |

## 3. 本轮修复的安全问题（均有代码与测试依据）

| 问题 | 修复方式 | 验证依据 |
|---|---|---|
| JWT 存在可用弱默认密钥 | `application.yml` 移除默认值；`JwtUtil.validateSecret()` 启动期拒绝空值、长度 <32 位及占位串 | `JwtUtilTest`；`mvn test` 26/26 |
| 登出后旧 JWT 仍有效 | 签发带唯一 `jti`；`getUserId()` 验签后以 `MessageDigest.isEqual` 常量时间比对 Redis 会话 token | `JwtUtilTest` 登出 / 不匹配 / 复用用例 |
| 6 位验证码可被穷举 | `VerificationCodeService` 累计失败次数，达 5 次作废验证码并要求重新获取 | `VerificationCodeServiceTest` 锁定用例 |
| Python AI 服务无鉴权 | Nginx 只把 `/api/` 转发给 Java，Python 5000 不映射公网；`before_request` 用 `hmac.compare_digest` 校验 `X-Internal-Token`（配置后启用） | Python 真实运行测试：无令牌 401 / 正确令牌放行 / 错误令牌 401 |
| 任意 URL 下载（SSRF） | Java 与 Python 双侧校验协议、DNS 解析后的全部 IP、userinfo、重定向、Content-Type 与大小上限；内部 `/files/` 走 `AIWEAR_INTERNAL_BASE_URL` 白名单 | Python 12 项运行级测试 + `PythonImageServiceImplTest` 6 项 |
| 跨服务调用无超时 | `RestTemplate` 连接 5s / 读取 120s、JDK `HttpClient` 请求 30s、下载读取 30s | 代码审查 + `mvn package` 通过 |
| AI 返回 `success:true, url:""` | `requireAiResult()` 校验 `success` 与 `url` 非空后抛可读错误 | `PythonImageServiceImplTest` |
| 密码 / Token 进入日志 | `ApiLog` 注解 + DTO 字段脱敏，切面按参数名替换 `***` | `ApiLogAspectTest` |

## 4. 仍然存在的风险（明确披露，不假装已解决）

1. `/files/**` 静态资源无鉴权：知道路径即可读取图片，未实现签名 URL 或用户级访问控制。
2. 无 Spring Security / 统一拦截器：鉴权仍在各 Controller 手工解析 `Authorization`。
3. 登录、注册、AI 生成、图片上传接口无用户级 / IP 级限流；验证码侧已有失败次数锁定。
4. 无 HTTPS 与安全响应头；Token 存 localStorage，存在 XSS 窃取风险。
5. `@Transactional` 只覆盖数据库；Python / Redis / 文件的外部副作用失败时可能留下孤儿数据。
6. 服务间令牌是静态共享密钥，无轮换、无 mTLS；留空时鉴权关闭（宿主开发兼容）。
7. 容器镜像构建、五服务 E2E、真实 DashScope / SMTP 链路均未实机验证（本机 Docker daemon 受安全策略限制）。
8. 磁盘上 `AIWearPython/.env` 的旧 DashScope Key 与旧邮箱授权码建议轮换。

## 5. 建议（后续规划，非本轮交付）

- 轮换旧 DashScope Key 与 SMTP 授权码；
- 引入 Spring Security 或统一拦截器 + 方法级权限；
- 为 `/files/**` 增加签名 URL 或鉴权代理；
- 登录 / AI 接口接入限流（如 Redis 计数器）；
- 生产启用 HTTPS、安全响应头与密钥管理服务；
- 放行 Docker daemon 后补跑镜像构建与容器 E2E。
