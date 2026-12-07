# AIWear 项目面试问题与参考回答

回答原则：先讲**项目里实际怎么做的**，再讲**理论上可以怎么优化**，明确区分二者。

---

### 1. 为什么采用 Java + Python 双服务架构？

**项目实现**：Java Spring Boot 负责用户认证、业务编排、MySQL/Redis 读写和文件落盘；Python Flask 负责 CLIP 推理、DashScope 调用和图像编辑/合并。两者通过 HTTP 通信，Compose 中 Python 服务不对外暴露。
**可补充**：这样可以把重量级模型依赖（PyTorch/Transformers/DashScope）与业务依赖隔离，Python 服务可独立替换或扩容；代价是引入跨服务超时、失败语义和数据一致性问题。

### 2. Java 如何调用 Python 服务？

**项目实现**：`PythonImageServiceImpl` 封装四个调用：`/api/validate-image` 和 `/api/search-image`、`/api/skill/image` 用 `RestTemplate` 发 multipart；`/api/upload-image` 用 JDK `HttpClient` 发 JSON，设了 30 秒连接与请求超时。容器里通过服务名 `http://aiwear-python:5000` 访问。
**可补充**：选 multipart 是因为要传图片字节；上传向量化只传 URL，所以走 JSON。

### 3. 图片上传的完整链路是什么？

**项目实现**：Java 校验类型/大小并写 `uploads/` 临时文件 → 调 Python 审核 → 复制原图到 `local-oss/images/` → 调 Python 生成描述与 CLIP 向量 → Redis 写向量与用户索引 → MySQL `files` 表落库 → 删除临时文件（仅成功路径）。
**边界**：`@Transactional` 只覆盖数据库；外部副作用失败时没有补偿清理。

### 4. CLIP 的工作原理是什么？

**理论**：CLIP 用图像编码器和文本编码器分别把图片、文本映射到同一向量空间，训练目标是让匹配的图文对余弦相似度高、不匹配对低。
**项目实现**：只用了图像编码器 `CLIPModel.get_image_features()`，输出经视觉投影后为 512 维；没有调用文本编码器。

### 5. 文本和图片如何映射到同一个向量空间？

**项目现状**：没有实现。`text_similarity()` 做的是字符串包含与 2-gram Jaccard，低分时调用 DashScope 做语义打分；文本没有变成向量。
**理论优化**：用同一个 CLIP 模型的 `get_text_features()` 把 query 编码成 512 维并归一化，与图片向量做点积，才是真正的图文同空间检索。

### 6. 图文相似度如何计算？

**项目实现**：图搜图对归一化后的 512 维向量做点积（等价于余弦），阈值 `>= 0.7`；文搜图第一轮阈值 `>= 0.3` 的关键词/Jaccard，兜底是 LLM 打分 `>= 0.6`。
**可补充**：向量归一化让点积直接等价于余弦，省去开方运算。

### 7. 模型如何加载和复用？

**项目实现**：`get_clip_model_and_processor()` 用全局变量 + `threading.Lock()` 双检锁，首次请求才 `from_pretrained` 并 `eval()`；本地实测加载约 0.63 秒，投影维度 512。模型通过 Volume 只读挂载，不打进镜像。
**可补充**：这样避免启动即加载大模型；单 worker gunicorn + 线程也减少了多份模型副本。

### 8. 为什么取 `pooler_output`，它是 512 维还是 768 维？

**项目实现**：Transformers 的 CLIP 实现中 `get_image_features()` 返回的 `pooler_output` 已被 `visual_projection` 投影到 512 维，代码还校验 `len(vec) == 512`。所以取到的是投影后的图像 embedding，不是 768 维视觉特征。

### 9. Redis 在项目中发挥什么作用？

**项目实现**：Java 侧存验证码（`verification:code:{email}`，5 分钟）和 JWT 会话（`jwt:user:{userId}`，2 小时）；Python 侧存 CLIP 向量 JSON（`clip:image:{imageId}`）和用户图片 ID 集合（`clip:user:{userId}:image_ids`）。
**边界**：JWT 验签后会比对 Redis 会话 token（登出即失效）；向量没有 TTL 和删除联动。

### 10. Redis 向量索引怎么设计，为什么这么设计？

**项目实现**：每个图片一个 JSON 字符串 key，包含 userId、imageId、ossUrl、description 和 512 维 embedding；另用 Set 按用户维护 imageId 列表，检索时先取本人 ID 再逐条 GET。
**理论优化**：数据量大后可改用向量库（Milvus/pgvector）建 HNSW/IVF 索引，避免 N+1 读取和全量线性扫描。

### 11. JWT 鉴权是怎么做的？和 Spring Security 有什么区别？

**项目实现**：`JwtUtil` 用 HS256 签发，claims 含 userId/username，有效期 2 小时；Controller 手工调用 `getUserId()` 解析 `Bearer ` 前缀。项目没有 `spring-boot-starter-security`，也没有 Filter/Interceptor。
**可补充**：Spring Security 会提供统一过滤器链、异常入口和权限注解；当前是轻量手写方案，适合演示但不适合生产。

### 12. 登出后如何让旧 Token 失效？

**项目实现**：`logout` 删除 Redis `jwt:user:{userId}`；`getUserId()` 验签后用 `MessageDigest.isEqual` 常量时间比对 Redis 中当前 token，不一致即抛「登录状态已失效」，旧 Token 立即失效。每次签发带唯一 `jti`，避免同秒重签复用旧 token。该行为由 `JwtUtilTest` 覆盖。
**理论优化**：引入统一拦截器做会话校验，或短效 Access Token + Refresh Token；当前仍是各 Controller 手工解析。

### 13. 用户注册登录流程是什么？

**项目实现**：邮箱路径校验 6 位验证码（Redis，仅匹配时消费），用户不存在则自动创建；用户名路径用 BCrypt 校验密码，不存在则自动注册。验证码用 `SecureRandom` 生成，日志只输出脱敏邮箱。

### 14. 如何处理图片上传和存储？

**项目实现**：限制 `image/` 类型和 50MB；临时写 `uploads/images/`，审核通过后 `Files.copy()` 到 `local-oss/`，`/files/**` 静态映射读取。类名叫 `OssService` 但实际是本地存储，没有接入阿里云 OSS。
**可补充**：真人面试要主动澄清命名遗留，避免被误认为接了云存储。

### 15. 对外相对 URL 与对内绝对地址如何共存？

**项目实现**：`LOCAL_STORAGE_BASE_URL=/files/` 给浏览器；新增 `LOCAL_STORAGE_INTERNAL_BASE_URL`（Compose 下 `http://aiwear-web-back:8081`），Java `toInternalUrl()` 把 `/files/xxx` 补全后再交给 Python / 下载器。Python 侧 `AIWEAR_INTERNAL_BASE_URL` 作为 SSRF 白名单，只放行该基址下的 `/files/` 路径。
**边界与优化**：该设计有单元测试与 Python 运行级 URL 校验，但容器 E2E 未实机跑通；后续可改为服务端代理取图，彻底消除服务间 URL 传递。

### 16. 如何处理跨服务异常？

**项目实现**：本轮统一了部分语义——所有调用有连接/读取超时；上传向量化检查状态与 `success`；编辑/合并用 `requireAiResult()` 校验 `success` 与 `url` 非空；下载失败清理临时文件。审核失败仍返回 false、检索异常仍返回空列表（fail-closed），属于有意的差异化处理。
**理论优化**：统一错误码与重试/熔断策略，把差异收敛到显式的跨服务契约。

### 17. 服务超时和并发怎么处理？

**项目实现**：`RestTemplate` 统一设置 5 秒连接 / 120 秒读取超时，JDK `HttpClient` 请求超时 30 秒，下载读取 30 秒；Python gunicorn 单 worker + 4 线程 `--timeout 300`。
**理论优化**：用线程池或异步任务处理长耗时 AI 生成，并加队列与限流；重试、熔断尚未实现。

### 18. Python 返回 `success:true, url:""` 怎么办？

**本轮修复**：Java 侧新增 `requireAiResult()`，`success` 为 false 或 `url` 为空直接抛出可读错误，不再把空串交给下载器；`PythonImageServiceImplTest` 覆盖该行为。
**剩余改进**：Python 内部异常仍应统一返回 `success:false` 与错误原因，避免语义分叉。

### 19. Docker Compose 如何编排五服务？

**项目实现**：`deploy/docker-compose.yml` 定义 MySQL、Redis、Java、Python、Nginx；服务间用内部网络与容器名互访，MySQL/Redis 只绑定 `127.0.0.1`；数据库、缓存、图片、模型用 Volume 持久化；Nginx 对外 8080。
**边界**：Compose 配置通过静态校验，但镜像构建和容器 E2E 未在本机通过。

### 20. 如何保护 API Key？

**项目实现**：所有密钥通过环境变量注入，仓库只提交 `.env.example` 占位值；`.gitignore` 排除 `.env`；Git 全历史扫描无真实密钥；日志切面按参数名脱敏。
**注意**：磁盘上被忽略的 `AIWearPython/.env` 有真实 Key，虽未入库，仍建议轮换。生产还要配合密钥管理服务和最小权限。

### 21. 日志脱敏怎么做的？有什么局限？

**项目实现**：`ApiLogAspect` 对参数名含 password/token/verificationCode/secret/apiKey 的值写 `***`，验证码日志只输出脱敏邮箱。
**局限**：按参数名匹配，DTO 内部字段（如编辑指令、图片 URL）仍会打印；`GlobalExceptionHandler` 会把业务异常原文返回客户端。

### 22. 如果图片数量增加，如何优化检索性能？

**项目现状**：Redis 线性扫描 + 逐条 GET，无分页。
**理论优化**：用向量数据库和 ANN 索引；批量取向量；按用户分库/分片；给向量加维度和索引缓存；异步重建索引。

### 23. 如何设计 AI 编辑任务的状态管理？

**项目现状**：同步请求，前端 300 秒超时，Java 等待 Python 返回后落库；无任务表、无状态机。
**理论优化**：引入 `ai_task` 表（pending/running/success/failed）、任务 ID 与轮询/WebSocket 回调；用消息队列削峰；失败可重试并记录错误原因。

### 24. DeepAgents 的 Skill 为什么没生效？

**项目实现**：`skills/image-edit/SKILL.md` 用 `##` 标题而非 YAML frontmatter；DeepAgents 要求 `name`/`description` frontmatter，且默认 `StateBackend()` 不会读容器 `/skills/`。真正生效的是直接注册的 `edit_image_tool` / `merge_image_tool`。

### 25. DashScope 调用流程是什么？有哪些风险？

**项目实现**：描述用 `qwen3-vl-plus`，审核/语义打分用 `qwen3.7-plus`，图像生成用 `qwen-image-2.0`；工具把图片转 data URI 后调 `MultiModalConversation.call()`。
**风险**：未用真实 Key 验证；data URI 前缀格式与标准写法不同；`ChatTongyi.client` 被替换成多模态客户端属于脆弱适配。

### 26. 项目测试做到什么程度？

**项目实现**：`mvn test` 26 个用例通过，覆盖日志切面、JWT、验证码与跨服务 URL 安全；Python SSRF/令牌逻辑有 12 项真实运行级测试；前端生产构建、Maven 打包、Compose 静态校验通过。
**边界**：没有 Controller/Service/E2E 测试，没有真实 DashScope/SMTP 调用，没有容器运行证据。

### 27. 你认为项目最大的技术债是什么？

**参考回答**：第一是跨服务契约仍有差异（审核返回 false、检索返回空列表，且无重试/熔断）；第二是认证体系不完整（无 Spring Security、无统一拦截、`/files/**` 无鉴权、登录/AI 无限流）；第三是检索实现与文档宣称的「CLIP 图文检索」有差距；第四是容器 E2E 与真实 Key 链路未验证。相对 URL 冲突与登出不彻底已在本轮修复，不再算技术债。

### 28. 面试官质疑「这不算完整 CLIP 图文检索」时怎么回答？

**参考回答**：您说得对。当前版本图搜图确实是 CLIP 向量检索，文搜图是关键词匹配加 LLM 兜底。我把它作为已知边界写进了 README 和架构文档，并把「接入 CLIP 文本编码器」列在后续规划里。这样表述比笼统说「图文检索」更准确，也说明我理解 CLIP 的双塔结构。

### 29. 服务间鉴权与 SSRF 是怎么做的？

**项目实现**：Nginx 只把 `/api/` 与 `/files/` 转发给 Java，Python 5000 端口不映射公网。配置 `PYTHON_INTERNAL_TOKEN` 后，Java 的所有 Python 请求带 `X-Internal-Token`，Flask `before_request` 用 `hmac.compare_digest` 校验；留空则不启用，兼容宿主开发。图片下载前校验协议、DNS 解析后的全部 IP（拒绝回环/私网/链路本地/元数据）、禁止 userinfo 与重定向，并限制 Content-Type 与 20MB 大小；内部 `/files/` 地址走 `AIWEAR_INTERNAL_BASE_URL` 白名单。
**验证**：Python 12 项真实运行级测试 + Java 6 项 `PythonImageServiceImplTest`，覆盖 URL 白名单、私网/元数据拒绝、令牌 401/放行。
**理论优化**：令牌轮换与 mTLS；把图片改为服务端直接读本地文件，彻底去掉 URL 下载面。

### 30. JWT 密钥管理做了哪些加固？

**项目实现**：`application.yml` 不再提供任何默认密钥，`JwtUtil.validateSecret()` 在启动时拒绝空值、长度不足 32 位以及含 `change_me`/`placeholder`/`example` 等占位串的值；`JwtUtilTest` 覆盖弱密钥与占位值拒绝。
**边界**：仍是单密钥 HS256，没有密钥轮换、多租户隔离与 Spring Security 过滤器链。

---

## 面试前必须真正理解的技术点

1. CLIP 双塔结构、投影维度、归一化与余弦相似度；
2. 本项目「图搜图用 CLIP、文搜图不用」的真实边界；
3. JWT 签发/验签、Redis 会话比对与登出失效的实现；
4. 跨服务 HTTP 调用的超时、服务间令牌、SSRF 校验与契约设计；
5. Redis 数据结构与向量检索的 N+1 问题；
6. Docker Compose 服务名通信、Volume 持久化与端口暴露；
7. 密钥环境变量化与 Git 历史扫描的必要性；
8. 如何区分「代码存在」「本地验证通过」「端到端验证通过」。
