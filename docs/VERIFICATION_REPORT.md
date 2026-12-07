# AIWear 真实验证报告

记录时间：2026-12-07（本机 Windows）。只记录**实际执行过**的命令与结果；未执行的项目明确标注。

## 1. 已通过

| 项目 | 命令 | 结果 |
|---|---|---|
| Java 单元测试 | `mvn -f AIWear/pom.xml -q test` | 退出码 0；13 个用例通过，0 失败、0 错误、0 跳过 |
| 测试明细 | 解析 `AIWear/target/surefire-reports/TEST-*.xml` | `ApiLogAspectTest` 5、`JwtUtilTest` 4、`VerificationCodeServiceTest` 4，共 13 |
| 前端生产构建 | `npm --prefix fronted run build` | Vite 7.3.1 构建成功，1550 个模块，产物在 `fronted/dist/`；仅有 chunk > 500kB 的性能提示 |
| Python 服务导入 | `python -c "import server"`（项目 .venv） | 输出 `Agent 已经启用` / `IMPORT_OK` |
| CLIP 模型加载 | `get_clip_model_and_processor()` | `CLIP_LOAD_OK projection_dim=512 seconds=0.63` |
| Shell 语法 | `bash -n` 对 7 个脚本 | 全部 `SYNTAX_OK` |
| Compose 静态校验 | `MYSQL_PASSWORD=placeholder MYSQL_ROOT_PASSWORD=placeholder JWT_SECRET=placeholder docker compose -f deploy/docker-compose.yml config --quiet` | `COMPOSE_CONFIG_OK` |
| Git 历史密钥扫描 | 遍历全部 3 个提交，按多种密钥正则计数 | 0 命中（唯一相似项是单元测试中的测试用密钥字符串） |
| 工作区敏感扫描 | 遍历非忽略目录，按密钥模式计数 | 仅占位符 `.env.example` 命中模板文案；真实 Key 只在被忽略的 `AIWearPython/.env`，未入库 |

### 测试覆盖范围（如实说明）

13 个 Java 测试只覆盖：

- `ApiLogAspectTest`：异常传播、业务异常文案保留、敏感参数脱敏、无重复日志；
- `JwtUtilTest`：JWT 有效期与 Redis TTL 一致、Bearer 前缀、userId 解析（Mock Redis）；
- `VerificationCodeServiceTest`：6 位数字、5 分钟 TTL、仅匹配时消费、null 输入（Mock Redis）。

**没有** Controller、Service、Mapper、文件存储、HTTP 契约或端到端自动化测试。

## 2. 未执行 / 未通过

| 项目 | 状态 | 原因 |
|---|---|---|
| Docker 镜像构建 | 未执行 | 本机 Docker daemon 受安全策略限制，CLI 无法连接 daemon |
| 容器启动与 Compose 全栈 E2E | 未执行 | 同上；且 `LOCAL_STORAGE_BASE_URL=/files/` 存在跨服务下载冲突 |
| MySQL 容器读写 | 未执行 | 同上 |
| 重启后数据持久化验证 | 未执行 | 同上 |
| DashScope 真实调用（描述/审核/编辑/合并） | 未执行 | 无真实 Key 的成功调用证据；data URI 格式等细节待实测 |
| SMTP 邮件发送 | 未执行 | 无真实邮箱授权码 |
| 真实页面截图 | 未生成 | 无可用浏览器自动化工具，且完整服务未启动；不伪造截图 |
| 压力测试 / 生产环境验证 | 未执行 | 本次目标为 GitHub 作品集，不做公网部署 |

## 3. 结论

可确认的能力边界：**工程可构建、核心工具逻辑有测试、AI 服务模块可导入且 CLIP 模型可本地加载、Compose 配置语法正确**。

不可确认的能力：容器内五服务协同、跨服务取图、DashScope 生成链路、邮件链路、真实页面效果。README 与文档已按此边界表述。
