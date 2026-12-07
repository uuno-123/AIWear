# AIWear 仓库安全审计结果

审计对象：`E:/PythonProject/PythonProject/AIWear` 工作区与当前 Git 历史（3 个提交）。审计时间：2026-12-07。**本文不输出任何密钥值。**

## 1. 发布结论

- Git 全历史扫描：未发现真实 API Key、云账号 AK、GitHub Token 或私钥。唯一相似命中是 `JwtUtilTest.java` 中用于单元测试的测试字符串，不构成真实凭据。
- 工作区非忽略文件：未发现真实密钥；`.env.example` 中的命中均为 `CHANGE_ME_*` 占位值。
- 被忽略文件 `AIWearPython/.env` 中含一个真实格式的 DashScope Key（前缀 `sk-ws-`），**未进入 Git 历史、不会随本次推送公开**。建议持有人轮换该 Key。
- 未跟踪的用户数据、模型权重、上传图片、数据库文件、日志与虚拟环境均被 `.gitignore` 排除。

因此，**当前待推送内容不存在不可排除的公开泄露风险**。

## 2. 检查项与结果

| 检查项 | 结果 |
|---|---|
| `.gitignore` 覆盖 `.env` / `.env.*` / `*.env`，保留 `.env.example` | 通过 |
| `target/`、`dist/`、`node_modules/`、`.venv/`、`__pycache__/` | 通过，均未跟踪 |
| `models/`、`data/`、`uploads/`、`local-oss/` | 通过，均未跟踪 |
| 图片、模型、数据库、私钥、证书扩展名 | 通过；仅跟踪前端 UI 静态素材（png/svg/gif）与 SQL 表结构脚本 |
| Git 历史密钥扫描 | 通过，0 命中 |
| 日志脱敏 | 部分通过：AOP 按参数名脱敏 password/token/verificationCode/secret/apiKey；DTO 内部字段仍会进入日志 |
| 全局异常信息 | 部分通过：`RuntimeException.getMessage()` 会原样返回客户端，可能暴露内部细节 |
| 密钥环境变量化 | 通过：Java `application.yml` 与 Compose 使用占位符；真实值由 `.env` 注入 |
| 默认 JWT 密钥 | 风险：`application.yml` 默认值是可用弱密钥；脱离 Compose 直接 `java -jar` 且未设 `JWT_SECRET` 时存在令牌伪造风险 |

## 3. 运行时安全边界（非仓库泄露，但面试应知道）

1. **没有 Spring Security**：鉴权靠各 Controller 手工解析 `Authorization`，没有统一拦截与权限体系。
2. **登出不彻底**：只删 Redis 会话键，JWT 验签不查该键，旧 Token 在 2 小时有效期内仍可用。
3. **Python AI 服务无鉴权**：四个 Flask 路由仅靠内网隔离；`/api/upload-image` 接受任意 URL 下载，存在 SSRF 面且无大小限制。
4. **`/files/**` 静态路由无鉴权**：任何知道路径的人都能读取 `local-oss/` 中图片。
5. **无接口限流**：验证码发送、登录、AI 生成接口都没有频率限制；无账号锁定。
6. **Token 存 localStorage**：存在 XSS 窃取风险；无 HttpOnly Cookie、无刷新机制。
7. **历史运维草案风险**：已从公开仓库移除的 `docker-compose-mid.yml` 会把 MySQL/Redis 绑到全网卡且 Redis 无密码；不要使用。

## 4. 已采取的处理

- 从公开索引移除阶段性内部报告与不完整 Compose 草案（本地文件仍保留）；
- 修正 `README.md`、前端 README、部署 README 中的过时接口/端口/安全表述；
- 在 Compose 和文档中标注相对 URL 冲突；
- 真实 Key 所在 `.env` 保持忽略状态，未写入镜像、未提交、未在文档中复述。

## 5. 建议（属于后续规划）

- 轮换磁盘上 `AIWearPython/.env` 中的 DashScope Key；
- 用统一拦截器或 Spring Security 校验 Redis 会话状态，实现真正的 Token 吊销；
- 为 Python 内部接口增加鉴权与 URL 白名单，限制下载大小；
- 为验证码/登录/AI 接口增加限流；
- 生产环境必须设置强 `JWT_SECRET`，并补充 HTTPS 与安全响应头。
