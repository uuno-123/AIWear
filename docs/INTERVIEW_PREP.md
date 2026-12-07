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
**边界**：JWT 验签不查 Redis，登出删除键后旧 Token 仍有效；向量没有 TTL 和删除联动。

### 10. Redis 向量索引怎么设计，为什么这么设计？

**项目实现**：每个图片一个 JSON 字符串 key，包含 userId、imageId、ossUrl、description 和 512 维 embedding；另用 Set 按用户维护 imageId 列表，检索时先取本人 ID 再逐条 GET。
**理论优化**：数据量大后可改用向量库（Milvus/pgvector）建 HNSW/IVF 索引，避免 N+1 读取和全量线性扫描。

### 11. JWT 鉴权是怎么做的？和 Spring Security 有什么区别？

**项目实现**：`JwtUtil` 用 HS256 签发，claims 含 userId/username，有效期 2 小时；Controller 手工调用 `getUserId()` 解析 `Bearer ` 前缀。项目没有 `spring-boot-starter-security`，也没有 Filter/Interceptor。
**可补充**：Spring Security 会提供统一过滤器链、异常入口和权限注解；当前是轻量手写方案，适合演示但不适合生产。

### 12. 登出为什么不彻底？如何改进？

**项目实现**：`logout` 只删 Redis `jwt:user:{userId}`；`getUserId()` 只验签和过期校验，不查 Redis，所以旧 Token 在 2 小时内仍可用。
**理论优化**：在统一拦截器中校验 Redis 会话键存在，或引入短效 Access Token + Refresh Token 并维护黑名单。

### 13. 用户注册登录流程是什么？

**项目实现**：邮箱路径校验 6 位验证码（Redis，仅匹配时消费），用户不存在则自动创建；用户名路径用 BCrypt 校验密码，不存在则自动注册。验证码用 `SecureRandom` 生成，日志只输出脱敏邮箱。

### 14. 如何处理图片上传和存储？

**项目实现**：限制 `image/` 类型和 50MB；临时写 `uploads/images/`，审核通过后 `Files.copy()` 到 `local-oss/`，`/files/**` 静态映射读取。类名叫 `OssService` 但实际是本地存储，没有接入阿里云 OSS。
**可补充**：真人面试要主动澄清命名遗留，避免被误认为接了云存储。

### 15. Compose 中相对文件 URL 的冲突是什么？

**项目实现**：`LOCAL_STORAGE_BASE_URL=/files/` 对浏览器可用，但 Python 的 `requests.get()` 和 Java 的 `URI.toURL()` 需要绝对 URL，因此跨服务取图链路不通。
**处理与优化**：文档给出宿主运行的绝对地址方案；工程上可引入独立 `PUBLIC_BASE_URL` 与 `INTERNAL_BASE_URL`，或由服务端代理取图，而不是把浏览器 URL 直接给服务间使用。

### 16. 如何处理跨服务异常？

**项目实现**：四个调用的处理不一致——审核失败返回 false；上传向量化检查状态与 `success` 并抛异常；检索异常返回空列表；编辑/合并未检查 `success`。
**理论优化**：统一封装超时、重试、熔断和错误码，定义跨服务契约（例如 success 与 error 必须一致）。

### 17. 服务超时和并发怎么处理？

**项目现状**：只有上传向量化设了 30 秒超时；`RestTemplate` 默认无超时，Python gunicorn 为单 worker + 4 线程，`--timeout 300`。
**理论优化**：给所有调用设置连接/读取超时，用线程池或异步任务处理长耗时 AI 生成，并加限流与队列。

### 18. Python 返回 `success:true, url:""` 怎么办？

**项目现状**：`skill_image()` 内部失败时可能返回空串，外层仍报成功；Java 未检查 `success`，随后下载空 URL 失败。
**改进**：Python 内部异常必须返回 `success:false` 与错误原因；Java 检查 `success` 和 `url` 非空后再下载，并给用户友好提示。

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

**项目实现**：`mvn test` 13 个用例通过，覆盖日志切面、JWT、验证码工具；前端生产构建通过；Python 可导入且 CLIP 可加载；Compose 配置静态校验通过。
**边界**：没有 Controller/Service/E2E 测试，没有真实 DashScope/SMTP 调用，没有容器运行证据。

### 27. 你认为项目最大的技术债是什么？

**参考回答**：第一是跨服务契约不统一（超时、success 字段、异常语义）；第二是文件 URL 的相对/绝对冲突；第三是认证体系不完整（登出不彻底、无统一拦截）；第四是检索实现与文档宣称的「CLIP 图文检索」有差距。我会在简历和面试中先讲已实现的边界，再讲这些改进方向。

### 28. 面试官质疑「这不算完整 CLIP 图文检索」时怎么回答？

**参考回答**：您说得对。当前版本图搜图确实是 CLIP 向量检索，文搜图是关键词匹配加 LLM 兜底。我把它作为已知边界写进了 README 和架构文档，并把「接入 CLIP 文本编码器」列在后续规划里。这样表述比笼统说「图文检索」更准确，也说明我理解 CLIP 的双塔结构。

---

## 面试前必须真正理解的技术点

1. CLIP 双塔结构、投影维度、归一化与余弦相似度；
2. 本项目「图搜图用 CLIP、文搜图不用」的真实边界；
3. JWT 签发/验签、Redis 会话与登出失效的关系；
4. 跨服务 HTTP 调用的超时、异常与契约设计；
5. Redis 数据结构与向量检索的 N+1 问题；
6. Docker Compose 服务名通信、Volume 持久化与端口暴露；
7. 密钥环境变量化与 Git 历史扫描的必要性；
8. 如何区分「代码存在」「本地验证通过」「端到端验证通过」。
