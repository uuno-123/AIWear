# 核心技术实现与关键代码说明

本文解释面试中最可能被追问的实现细节，所有内容以当前仓库代码为准。

## 1. Java 后端分层

```
Controller  →  Service(Impl)  →  Mapper(BaseMapper)  →  MySQL
     │              │
     │              └→ PythonImageServiceImpl → HTTP → Python AI
     └→ JwtUtil / ApiLogAspect / GlobalExceptionHandler
```

关键文件：

| 关注点 | 文件 |
|---|---|
| 统一响应 | `AIWear/src/main/java/com/bitejiuyeke/common/Result.java` |
| 用户接口 | `controller/UserController.java` |
| 文件接口 | `controller/FileController.java` |
| 历史接口 | `controller/RecordController.java` |
| 业务编排 | `service/impl/UserServiceImpl.java`、`FileServiceImpl.java`、`RecordServiceImpl.java` |
| 跨服务调用 | `service/impl/PythonImageServiceImpl.java` |
| JWT | `util/JwtUtil.java` |
| 验证码 | `util/VerificationCodeService.java`、`util/EmailService.java` |
| 文件存储 | `util/OssService.java`、`config/LocalStorageConfig.java` |
| 异常与日志 | `exception/GlobalExceptionHandler.java`、`log/ApiLogAspect.java` |

`GlobalExceptionHandler` 把 `RuntimeException` 转成 HTTP 200 + `Result{code:500}`，把参数校验异常转成 `code:400`；兜底 `Exception` 返回 HTTP 500。

`ApiLogAspect` 是 `@Around` 环绕通知，对参数名包含 `password/token/verificationCode/secret/apiKey` 等的字段写 `***`。此前版本会吞掉业务异常，现已修复为 `catch (Throwable e) { throw e; }`，并由 `ApiLogAspectTest` 的 5 个用例保护。

## 2. Python AI 服务设计

`AIWearPython/server.py` 是单文件 Flask 应用，暴露四个路由：

| 路由 | 作用 |
|---|---|
| `POST /api/validate-image` | 图片描述 + 内容审核 |
| `POST /api/upload-image` | 图片描述 + CLIP 向量化 + Redis 写入 |
| `POST /api/search-image` | 以图搜图 / 文搜图 |
| `POST /api/skill/image` | AI 编辑 / 合并（共用） |

### CLIP 延迟加载

```python
_clip_lock = threading.Lock()
_clip_model = None
_clip_processor = None

def get_clip_model_and_processor():
    global _clip_model, _clip_processor
    if _clip_model is None:
        with _clip_lock:
            if _clip_model is None:
                _clip_processor = CLIPProcessor.from_pretrained(CLIP_MODEL_DIR)
                _clip_model = CLIPModel.from_pretrained(CLIP_MODEL_DIR).eval()
    return _clip_model, _clip_processor
```

双检锁避免并发首请求重复加载模型；模型目录来自 `CLIP_MODEL_DIR`，默认 `AIWearPython/models/clip-vit-base-patch16`，通过 Volume 挂载而非打包进镜像。

### 512 维图像向量

```python
out = model.get_image_features(**inputs)
image_features = out.pooler_output or out.image_embeds
image_features = image_features / image_features.norm(dim=-1, keepdim=True)
vec = [round(float(x), 6) for x in image_features[0].detach().cpu().tolist()]
if len(vec) != 512:
    raise ValueError(...)
```

`pooler_output` 在 Transformers 的 CLIP 实现里已经被 `visual_projection` 投影到 512 维，因此这里取的是投影后的图像 embedding，而非 768 维视觉特征。归一化后用点积即等价于余弦相似度。

### 检索实现

- 图搜图：`cosine_similarity_512()`，阈值 `>= 0.7`；
- 文搜图：`text_similarity()`（完整包含 1.0 / 词互含 0.9 / 2-gram Jaccard），阈值 `>= 0.3`；落空后用 `llm_relevance_scores()` 调用 DashScope 打分，阈值 `>= 0.6`；
- **没有 CLIP 文本编码路径**。

### Redis 存储

图片向量以 JSON 字符串写入 `clip:image:{uuid4hex}`，字段包括 `userId`、`imageId`、`ossUrl`、`description`、`embedding512`；同时 `SADD clip:user:{userId}:image_ids {imageId}` 建立用户索引。当前没有 TTL、删除联动或分页。

## 3. Java 与 Python 协作

`PythonImageServiceImpl` 中四个调用的实际情况：

| Java 方法 | Python 路由 | 客户端 | 超时 | 传输 |
|---|---|---|---|---|
| `validateImage` | `/api/validate-image` | `RestTemplate` | 无 | multipart `file` |
| `uploadImage` | `/api/upload-image` | JDK `HttpClient` | 连接/请求 30s | JSON `{userId, ossUrl}` |
| `search` | `/api/search-image` | `RestTemplate` | 无 | multipart `userId/query/file` |
| `edit` / `merge` | `/api/skill/image` | `RestTemplate` | 无 | multipart `file`/`file1`/`file2`/`instruction` |

异常处理差异：

- `validateImage` 捕获所有异常并返回 `false`（fail-closed）；
- `uploadImage` 检查 HTTP 状态与 `success`，失败抛业务异常；
- `search` 捕获异常返回空列表；
- `edit`/`merge` 只读 `url`，未检查 `success`，Python 返回空 URL 时会继续下载并失败。

跨服务调用已统一加入连接/读取超时、服务间令牌、`success/url` 判空与临时文件清理；**尚未实现**重试、熔断与统一错误码，这是面试中可以诚实讨论的技术债。

## 4. 文件存储

`OssService` 名称中的 OSS 是历史遗留，实际实现是：

```java
Path target = Paths.get(storageDir, objectKey).toAbsolutePath().normalize();
Files.createDirectories(target.getParent());
Files.copy(localFile.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
```

- 上传临时目录：`uploads/images/`；
- 最终目录：`local-oss/images/`、`local-oss/image/edited/`、`local-oss/image/merged/`；
- 静态访问：`LocalStorageConfig` 把 `/files/**` 映射到 `local-oss`；
- URL 拼接：`baseUrl + "/" + objectKey`。

`pom.xml` 中的 `aliyun-sdk-oss` 依赖未被任何代码使用。

## 5. AI API 调用

| 功能 | 模型 | 位置 |
|---|---|---|
| 图片描述 | `qwen3-vl-plus` | `server.py#describe_image` |
| 图片审核 | `qwen3.7-plus` | `server.py#validate_image` |
| 文搜图语义兜底 | `qwen3.7-plus` | `server.py#llm_relevance_scores` |
| 单图编辑 | `qwen-image-2.0` | `server.py#edit_image_tool` |
| 双图合并 | `qwen-image-2.0` | `server.py#merge_image_tool` |
| DeepAgents 底座 | `ChatTongyi(model_name="qwen3.7-plus")` | `server.py#invoke_agent` |

编辑/合并工具把本地图片读取为字节并拼成 data URI 传给多模态会话接口。`skills/image-edit/SKILL.md` 因缺少 YAML frontmatter、且 DeepAgents 默认使用内存 backend，**实际没有被加载**；真正生效的是直接传给 `create_deep_agent(tools=[...])` 的两个工具函数。

> 未验证点：data URI 前缀为 `data:png;base64,...` / `data:jpeg;base64,...`，标准格式通常是 `data:image/png;base64,...`；`ChatTongyi.client` 被替换为 `MultiModalConversation` 也属于脆弱适配。没有真实 Key 与成功响应样本，不能宣称链路已跑通。

## 6. Docker 容器化

- Java：`AIWear/Dockerfile` 多阶段构建，Maven + JDK17 编译，JRE17 运行 fat jar；`.dockerignore` 排除 `target/local-oss/uploads/.git`。
- Python：`AIWearPython/Dockerfile` 基于 `python:3.13-slim`，CPU 版 Torch 从官方 CPU 索引单独安装，gunicorn 单 worker + gthread，`-w 1 -k gthread --threads 4 --timeout 300`。
- Compose：五服务、内部网络、健康检查、Volume 持久化；服务间用容器名互访。
- 双基址：`LOCAL_STORAGE_BASE_URL=/files/` 给浏览器，`LOCAL_STORAGE_INTERNAL_BASE_URL` 给服务端；Java `toInternalUrl()` 补全相对路径，Python 用 `AIWEAR_INTERNAL_BASE_URL` 白名单放行。容器 E2E 未实机验证。

## 7. 测试覆盖真相

`mvn test` 当前 26 个用例全部通过：

- `ApiLogAspectTest`：5 个，覆盖异常传播、业务文案保留、脱敏、无重复日志；
- `JwtUtilTest`：4 个，覆盖有效期/TTL 一致、Bearer 前缀、userId 解析；
- `VerificationCodeServiceTest`：4 个，覆盖 6 位验证码、5 分钟 TTL、仅匹配消费、null 输入。

**没有** Controller、Service、Mapper、文件、Python 契约或端到端自动化测试。
