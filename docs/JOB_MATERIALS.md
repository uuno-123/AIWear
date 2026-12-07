# AIWear 求职展示素材

本文内容均可在代码中找到依据。涉及个人参与程度的描述保留「待本人确认」，不擅自写成独立完成。

## 1. 项目技术亮点（7 条）

### 亮点 1：Java + Python 双服务协作的业务/AI 分层

- **依据**：`AIWear/src/main/java/com/bitejiuyeke/service/impl/PythonImageServiceImpl.java` 封装四个跨服务调用；`AIWearPython/server.py` 提供对应四个 Flask 路由；`deploy/docker-compose.yml` 用内部服务名 `aiwear-python:5000` 互访。
- **可讲点**：业务编排与模型推理解耦；multipart 与 JSON 两种传输按场景选择；容器网络隔离。

### 亮点 2：CLIP 图像向量化与以图搜图

- **依据**：`server.py#clip_image_to_512d()` 使用 `CLIPModel.get_image_features()` 取 512 维投影向量并 L2 归一化；`cosine_similarity_512()` 做余弦匹配；向量写入 Redis `clip:image:{imageId}` 与用户索引集合。
- **可讲点**：延迟加载 + 双检锁复用模型；向量归一化后点积即余弦；按用户隔离检索范围。
- **边界**：文搜图未走 CLIP 文本编码器。

### 亮点 3：Spring Boot 分层架构与统一横切处理

- **依据**：`controller/`、`service/impl/`、`mapper/` 分层；`common/Result.java`；`exception/GlobalExceptionHandler.java`；`log/ApiLogAspect.java`。
- **可讲点**：`@Around` 日志切面按参数名脱敏；异常继续传播交给全局处理器；26 个单元测试保护异常传播、脱敏、JWT 会话、验证码与跨服务 URL 安全逻辑。

### 亮点 4：完整的图片上传与本地持久化链路

- **依据**：`FileServiceImpl.uploadImage()` 编排临时落盘 → Python 审核 → `OssService` 复制到 `local-oss/` → Python 向量化 → `files` 表落库；`LocalStorageConfig` 映射 `/files/**`。
- **可讲点**：跨服务外部副作用与 `@Transactional` 的边界；文件命名与静态资源映射。
- **边界**：失败时没有补偿清理，已在文档中如实记录。

### 亮点 5：DeepAgents 工具化 AI 编辑/合并

- **依据**：`server.py` 中 `edit_image_tool` / `merge_image_tool` 两个 `@tool`，通过 `MultiModalConversation.call(model="qwen-image-2.0")` 生成图片；`invoke_agent()` 用 system prompt + 工具列表编排。
- **可讲点**：工具函数把本地图片转成 data URI；Agent 负责根据指令选择工具；生成结果由 Java 二次保存到本地并记录历史。
- **边界**：`SKILL.md` 实际未加载；未用真实 Key 验证。

### 亮点 6：容器化与五服务编排

- **依据**：`AIWear/Dockerfile` 多阶段 Maven/JDK17→JRE17；`AIWearPython/Dockerfile` CPU Torch + gunicorn 单 worker；`deploy/docker-compose.yml` 五服务、健康检查、Volume 持久化。
- **可讲点**：模型不进镜像、通过只读 Volume 挂载；容器服务名互访；最小端口暴露。
- **边界**：镜像构建与容器 E2E 未在本机通过；相对/绝对地址已分离，但未做容器实机验证。

### 亮点 7：安全整改与工程诚实性

- **依据**：密钥全部环境变量化且 JWT 启动期校验强度；`.gitignore` 排除 `.env`/模型/数据/产物；Git 全历史扫描 0 命中；服务间令牌、下载 SSRF 防护、JWT 会话吊销、验证码失败锁定均有单元测试；`docs/DEVELOPMENT_NOTES.md` 记录文档与代码对齐过程。
- **可讲点**：为何「删当前文件」不足以修复密钥泄露，必须扫历史；如何把设计文档与真实实现对齐，避免简历夸大。

## 2. 简历项目描述（AI 应用 / Agent 开发方向）

> **AIWear｜多模态图像平台（个人项目，2026）**
> 设计并实现 Java Spring Boot 业务后端与 Python Flask AI 服务协作的多模态图像平台。后端基于 Spring Boot 3.2 + MyBatis-Plus 完成用户认证、图片元数据管理、操作记录与统一响应/异常处理；AI 服务基于 Transformers + CLIP 实现图像 512 维向量化与归一化，结合 Redis 向量索引完成以图搜图，并接入 DashScope 模型实现图片描述、内容审核与指令式图像编辑/合并。前端使用 Vue 3 + Pinia + Axios 实现登录、图片管理、检索与历史页面；通过 Docker Compose 编排 Nginx、Java、Python、MySQL、Redis 五服务。项目完成 Maven 单元测试 26 例、前端生产构建、Maven 打包与 Python 安全逻辑运行级验证，并在文档中明确标注未验证链路。
>
> **技术栈**：Java 17 / Spring Boot 3.2 / MyBatis-Plus / MySQL / Redis / JWT / Vue 3 / Python 3.13 / Flask / Transformers / CLIP / DashScope / DeepAgents / Docker Compose
>
> **个人参与程度**：架构设计、后端与 AI 服务的具体分工与独立完成范围 **待本人确认**。

### 面向 Java 后端岗位的精简版（可选）

> 负责 AIWear 业务后端（Spring Boot 3.2 + MyBatis-Plus）的用户认证、JWT 鉴权（含会话吊销与密钥强度校验）、图片上传编排、操作记录与 AOP 日志脱敏；通过 RestTemplate / HttpClient 与 Python AI 服务协作（统一超时、服务间令牌、SSRF 校验与结果判空），完成图片审核、向量化、检索与 AI 编辑的调用链路；使用 MySQL + Redis 完成元数据与会话/向量存储，并参与 Docker Compose 多服务编排。具体独立完成模块 **待本人确认**。

## 3. 使用前提醒

- 不要把「文搜图」描述成 CLIP 图文向量检索；
- 不要把 Compose 配置描述成已通过容器部署；
- 不要把 DeepAgents Skill 文件描述成已生效能力；
- 不要虚构 QPS、用户量、团队规模或商业成果；
- 面试时主动说明已知限制，反而更容易建立技术可信度。
