# AIWear 真实验证报告（整改后）

记录时间：2026-12-07（本机 Windows 11；JDK 17.0.12 / Maven 3.8.8 / Python 3.13 venv / Docker CLI 29.9.2）。
只记录**实际执行过**的命令与结果；静态语法检查与真实运行测试分开列出，未执行项明确标注原因。

## 1. 已通过（本轮实际执行）

| 项目 | 命令 | 结果 |
|---|---|---|
| Java 编译 | `mvn -B -DskipTests compile` | BUILD SUCCESS，40 个源文件 |
| Java 单元测试 | `mvn -B test` | **26/26 通过**，0 失败 / 0 错误 / 0 跳过 |
| 测试明细 | surefire 报告 | `ApiLogAspectTest` 5、`PythonImageServiceImplTest` 6、`JwtUtilTest` 9、`VerificationCodeServiceTest` 6 |
| Maven 打包 | `mvn -B -DskipTests package` | BUILD SUCCESS，产出 `AIWear-1.0-SNAPSHOT.jar`（约 48MB） |
| 前端生产构建 | `npm run build`（fronted/） | Vite 构建成功，产物在 `fronted/dist/`；仅有 chunk > 500kB 的性能提示 |
| Python 语法检查 | `python -m py_compile AIWearPython/server.py` | 退出码 0（**仅语法检查，不等于运行测试**） |
| Python 安全逻辑运行级测试 | 项目 `.venv` 直接 `import server`，调用 `_validate_image_url()` 与 Flask `test_client` | **12/12 PASS**：内部 `/files/` 白名单、回环 / 私网 / 云元数据 / 危险协议 / URL 内嵌凭据拒绝、DNS 解析到私网拒绝、公网地址放行、令牌无 / 正确 / 错误三种路径 |
| Compose 静态校验 | `docker compose --env-file .env.example -f docker-compose.yml config --quiet` | 退出码 0；确认 Java 与 Python 均注入同一 `PYTHON_INTERNAL_TOKEN` 及内部基址 |
| Shell 语法检查 | `bash -n` × 7 个脚本 | 7/7 通过 |
| Git 差异检查 | `git diff --check` | 退出码 0 |

### 测试覆盖范围（如实说明）

26 个 Java 测试覆盖：日志切面的异常传播 / 脱敏 / 成功返回；JWT 有效期、Bearer 前缀、密钥强度、会话比对与登出失效；验证码位数、TTL、消费与失败锁定；跨服务相对 URL 补全、AI 结果判空、SSRF URL 校验、内部地址白名单。

**没有** Controller / Mapper / HTTP 契约 / 数据库集成 / 端到端自动化测试。Python 侧没有纳入仓库的 pytest 用例，只有本轮临时运行级测试脚本（执行后未写入仓库）。

## 2. 未执行 / 未通过

| 项目 | 状态 | 原因 |
|---|---|---|
| Docker 镜像构建 | 未执行 | 本机 Docker daemon 受安全策略限制，CLI 无法连接；未尝试绕过策略 |
| 容器启动与 Compose 五服务 E2E | 未执行 | 同上 |
| 容器内跨服务取图 | 未实机验证 | 双基址设计有单元测试与 Python 运行级 URL 校验，但无容器运行证据 |
| MySQL / Redis 容器读写与重启持久化 | 未执行 | 同上 |
| DashScope 真实调用（描述 / 审核 / 编辑 / 合并） | 未执行 | 无真实 Key 的成功调用证据 |
| SMTP 邮件发送 | 未执行 | 无真实邮箱授权码 |
| 真实页面截图 | 未生成 | 本机无浏览器自动化环境，且 MySQL / Redis / 完整服务未启动；**不伪造截图** |
| 压力测试 / 生产环境验证 | 未执行 | 本次目标为 GitHub 求职作品集，不采购服务器、不产生费用 |
| Python 单元测试（pytest） | 无 | 项目未包含 pytest 用例；已用运行级脚本替代验证，未谎称有单元测试套件 |

## 3. 结论

可确认的能力边界：**工程可编译 / 打包、26 个单元测试通过、前端可构建、Python 安全逻辑真实运行验证通过、Compose 配置语法与变量注入正确、部署脚本语法正确**。

不可确认的能力：容器内五服务协同、跨服务取图实机链路、DashScope 生成链路、邮件链路、真实页面效果。README 与 docs 已按此边界表述，未把静态检查等同于运行测试。
