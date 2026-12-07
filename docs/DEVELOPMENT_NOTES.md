# 开发笔记：关键问题、技术决策与解决方案

本文记录工程中真实遇到或真实存在的问题，以及已采取的处理方式。**不要把「设计决策」写成「已验证能力」。**

## 1. 为什么是 Java + Python 双服务

AIWear 把业务编排、鉴权、持久化放在 Java Spring Boot，把模型推理与外部 AI 调用放在 Python Flask。好处是模型依赖（PyTorch / Transformers / DashScope）与业务依赖解耦，Python 服务可以独立扩缩容；代价是跨服务 HTTP 调用带来超时、失败语义与数据一致性问题。

项目中的体现：`PythonImageServiceImpl` 封装四个跨服务调用；`deploy/docker-compose.yml` 用内部网络服务名互访，Python 服务不对公网暴露。

## 2. CLIP 检索边界的诚实记录

最初文档把「文搜图」也描述成 CLIP 图文向量检索。代码审计发现：

- 图搜图：CLIP 图像编码 512 维 + L2 归一化 + 余弦相似度；
- 文搜图：`text_similarity()` 关键词/Jaccard + DashScope 语义打分兜底；
- 没有 `get_text_features()` 调用，文本没有映射到同一向量空间。

处理方式：README、架构文档、API 文档、E2E 脚本描述全部按真实实现修正；后续规划中把「接入 CLIP 文本编码器」列为计划，而不是现有能力。

## 3. 文件存储命名遗留

类名 `OssService`、字段名 `ossUrl`、配置文件注释「暂代 OSS」都暗示对象存储，但真实实现是 `Files.copy()` 写入本地 `local-oss/`。`pom.xml` 中的 `aliyun-sdk-oss` 依赖没有任何代码调用。本次未做大规模重命名，以免破坏正常业务逻辑；文档统一说明「本地文件存储」。

## 4. 对外相对 URL 与对内绝对基址的分离

`LOCAL_STORAGE_BASE_URL=/files/` 的设计初衷是让浏览器能直接访问图片，避免写死 IP；但 Python 的 `requests.get()` 与 Java 的 `edit/merge` 下载都要求绝对 URL。

**本轮修复**：新增 `LOCAL_STORAGE_INTERNAL_BASE_URL`（Compose 下为 `http://aiwear-web-back:8081`）。Java 的 `toInternalUrl()` 把 `/files/xxx` 补全为内网绝对地址后再交给 Python / 下载器；Python 侧用 `AIWEAR_INTERNAL_BASE_URL` 作为 SSRF 白名单，仅放行该基址下的 `/files/` 路径。浏览器拿相对路径、服务间拿绝对地址，互不冲突。

**验证边界**：该链路有单元测试与 Python 真实运行级 URL 校验，但容器内的完整跨服务取图未做实机 E2E（本机 Docker daemon 受限），见 `docs/VERIFICATION_REPORT.md`。

## 5. 日志切面吞异常问题

此前 `ApiLogAspect` 在 `catch` 中把业务异常包装成普通 `Result` 返回，导致 `GlobalExceptionHandler` 失效，前端拿不到真实错误码。修复方式是让异常继续传播：

```java
catch (Throwable e) {
    throw e;
}
```

并新增 5 个测试覆盖异常传播、业务文案保留、脱敏与无重复日志。本轮整改后 `mvn test` 共 26 个用例全部通过（新增跨服务 URL 安全测试）。

## 6. MySQL 初始化用户耦合

早期 `inituser.sql` 硬编码用户名，修改 `.env` 中的 `MYSQL_USER` 会失败。现改为纯说明文件，依赖 MySQL 官方镜像的 `MYSQL_DATABASE/MYSQL_USER/MYSQL_PASSWORD` 自动初始化，避免改名耦合。库名仍硬编码在 `schema.sql` 的 `USE ai_wear;`，改 `MYSQL_DB` 时需注意。

## 7. JWT 会话与登出语义

JWT 有效期与 Redis TTL 统一为 2 小时；`JwtUtil` 校验 `Bearer ` 前缀并做启动期密钥强度校验（无默认密钥，弱密钥/占位值拒绝启动）。

**本轮修复**：每次签发带唯一 `jti`；`getUserId()` 在验签之外必须比对 Redis 中当前会话 token（常量时间比较），登出删除该键后旧 JWT 立即失效。项目仍没有 Spring Security，鉴权是各接口手工解析。对应行为由 `JwtUtilTest` 覆盖。

## 8. DeepAgents Skills 未生效

`skills/image-edit/SKILL.md` 使用 `##` 标题而非 YAML frontmatter；DeepAgents 的 SkillsMiddleware 要求 frontmatter，且默认 `StateBackend()` 是内存后端，不会读取容器 `/skills/` 目录。因此该 Skill 实际未加载。AI 编辑/合并能力来自直接注册的 `edit_image_tool` / `merge_image_tool`。文档按实际代码描述，不把 Skill 文件算作已生效能力。

## 9. 测试脚本校正

发现并修正三处会制造「假通过」的问题：

1. 文搜图用例原本发送 JSON body，但 Controller 用 `@RequestParam`，参数不会绑定；改为 form-urlencoded，并把断言描述改为「接口连通」而非「CLIP 检索链路通」。
2. AI 编辑用例字段名为 `imageUrl`，与 `EditImageRequest.image` 不符；改为 `image`。
3. 登出用例原描述为「Token 失效验证」，当时实现只删 Redis 键；本轮已实现会话比对，E2E 脚本仍不验证旧 Token 失效（未做容器 E2E）。

## 10. 仓库清理决策

- 阶段性报告（验收、审计、S3 交付等）保留在本地，但从公开仓库索引移除，避免内部授权清单、价格表与过时结论干扰面试官阅读。
- `deploy/docker-compose-mid.yml` 只有中间件与占位前端，且 Redis 无认证并监听全网卡，已从公开仓库移除。
- `deploy/server/` 脚本保留为历史参考，README 明确标注未验证、不属于本次运行路径。
- README、前端 README、部署 README 中过时的接口路径（`/api/file/python/*`）、端口（8080 vs 8081）、价格表与「已上线」式表述均已修正。

## 11. 安全处理

- 所有密钥环境变量化，仓库只提交 `.env.example` 占位值；
- Git 全历史扫描未发现真实密钥或私钥；
- 磁盘上 `AIWearPython/.env` 含真实 DashScope Key，但该文件被 `.gitignore` 排除、未进入 Git 历史；**持有人应轮换该 Key**；
- 用户图片、模型权重、数据库数据、日志与虚拟环境均不进入仓库。
