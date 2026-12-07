# AIWear 系统架构与数据流

本文描述**代码中真实存在的组件与调用关系**。未验证部分会明确标注。

## 1. 组件职责

| 组件 | 技术 | 职责 | 代码位置 |
|---|---|---|---|
| Web 前端 | Vue 3 + Vite + Pinia + Axios | 页面交互、登录态、接口调用 | `fronted/src/` |
| 反向代理 | Nginx | 静态站点、`/api/` 与 `/files/` 路由 | `deploy/nginx/conf/nginx.conf` |
| 业务后端 | Spring Boot 3.2 (Java 17) | 鉴权、业务编排、MySQL/Redis 读写、文件落盘 | `AIWear/src/main/java/com/bitejiuyeke/` |
| AI 服务 | Flask (Python 3.13) | 图片审核、CLIP 向量化、检索、DashScope 工具调用 | `AIWearPython/server.py` |
| 关系库 | MySQL 8 | `users` / `files` / `records` 三张表 | `deploy/mysql/sql/schema.sql` |
| 缓存 | Redis 7 | 验证码、JWT 会话、CLIP 向量与图片 ID 索引 | Java `StringRedisTemplate` / Python `redis` 客户端 |
| 文件存储 | 本地目录 `local-oss/` | 原图、编辑图、合并图 | `AIWear/src/main/java/com/bitejiuyeke/util/OssService.java` |
| 本地模型 | CLIP ViT-B/16 | 图像编码为 512 维向量 | `AIWearPython/models/clip-vit-base-patch16/`（不入 Git） |
| 外部模型 | DashScope | 图片描述、审核、语义打分、图像生成 | `AIWearPython/server.py` |

## 2. 总体拓扑

```mermaid
flowchart TB
    subgraph Client["客户端"]
        Browser["浏览器"]
    end
    subgraph Edge["接入层"]
        Nginx["Nginx :8080"]
    end
    subgraph Business["业务层"]
        Java["Java Spring Boot :8081"]
    end
    subgraph AI["AI 层"]
        Python["Python Flask :5000"]
        CLIP["CLIP 本地模型"]
    end
    subgraph Data["数据层"]
        MySQL[("MySQL 8")]
        Redis[("Redis 7")]
        Files[("local-oss 文件目录")]
    end
    Cloud["DashScope API"]

    Browser --> Nginx
    Nginx -->|静态站点| Browser
    Nginx -->|"/api/"| Java
    Nginx -->|"/files/"| Files
    Java --> MySQL
    Java --> Redis
    Java -->|复制文件| Files
    Java -->|"HTTP: multipart / JSON"| Python
    Python --> CLIP
    Python --> Redis
    Python --> Cloud
```

**服务间通信**：Java 通过 `PYTHON_SERVICE_BASE_URL` 调用 Python；容器内使用 `http://aiwear-python:5000`，宿主运行默认 `http://127.0.0.1:5000`。数据库与 Redis 在容器内使用 `aiwear-mysql` / `aiwear-redis` 服务名。MySQL 与 Redis 仅绑定宿主机 `127.0.0.1`，不对外网暴露。

## 3. 关键数据流

### 3.1 图片上传

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant J as Java 后端
    participant P as Python AI
    participant F as local-oss
    participant M as MySQL
    participant R as Redis
    participant D as DashScope

    B->>J: POST /api/file/upload/image (multipart)
    J->>J: 类型/大小校验，写入 uploads/ 临时文件
    J->>P: POST /api/validate-image (图片字节)
    P->>D: qwen3-vl-plus 生成描述
    P->>D: qwen3.7-plus 判定是否合格
    P-->>J: allow=true/false
    J->>F: 复制原图到 local-oss/images/
    J->>P: POST /api/upload-image (JSON: userId + 图片URL)
    P->>P: 下载图片，CLIP 编码 512 维向量
    P->>R: 写 clip:image:{id} 与 clip:user:{userId}:image_ids
    J->>M: files 表插入元数据
    J-->>B: Result{url,fileName,fileSize}
```

> 已知问题：`@Transactional` 只覆盖数据库；Python/Redis/文件的外部副作用无法回滚，失败时可能留下孤儿数据。相对 URL 已通过 `LOCAL_STORAGE_INTERNAL_BASE_URL` 在服务间补全，但容器 E2E 未实机验证。

### 3.2 以图搜图（CLIP）

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant J as Java 后端
    participant P as Python AI
    participant R as Redis
    participant M as MySQL

    B->>J: POST /api/file/search (multipart file)
    J->>M: 查本人 files 列表，建立 URL→文件名映射
    J->>P: POST /api/search-image (userId + file)
    P->>P: CLIP 编码查询图片为 512 维归一化向量
    P->>R: SMEMBERS 本人 image_ids
    loop 每张候选图片
        P->>R: GET clip:image:{id}
        P->>P: 点积（余弦相似度），阈值 >= 0.7
    end
    P-->>J: data[{filePath,similarity}]
    J->>J: filePath 映射为 fileName
    J-->>B: Result<List<SearchImageResponse>>
```

### 3.3 文搜图（非 CLIP）

```mermaid
flowchart LR
    Q["查询文本"] --> K["text_similarity()<br/>完整包含 / 词互含 / 2-gram Jaccard"]
    K --> T{"相似度 >= 0.3?"}
    T -->|是| R["返回结果"]
    T -->|否| L["llm_relevance_scores()<br/>DashScope qwen3.7-plus 打分"]
    L --> S{"分数 >= 0.6?"}
    S -->|是| R
    S -->|否| E["空结果"]
```

**注意**：当前实现没有调用 CLIP text encoder，文本与图片不在同一向量空间。不能把它描述为「CLIP 图文向量检索」。

### 3.4 AI 编辑 / 合并

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant J as Java 后端
    participant P as Python AI
    participant A as DeepAgents
    participant D as DashScope
    participant F as local-oss
    participant M as MySQL

    B->>J: POST /api/file/edit 或 /merge (JSON)
    J->>J: 校验图片属于当前用户
    J->>P: POST /api/skill/image (multipart + instruction)
    P->>A: invoke_agent(system prompt + tools)
    A->>D: qwen-image-2.0 生成图片 URL
    D-->>P: 图片 URL
    P-->>J: success/url
    J->>D: 下载生成图（Java HttpClient / URL.openStream）
    J->>F: 保存到 image/edited 或 image/merged
    J->>M: records 表写入操作记录
    J-->>B: Result{url,saveUrl}
```

> 该链路代码存在但**未用真实 DashScope Key 验证**。Python 内部失败时仍可能返回 `success:true, url:""`，Java 未检查 `success` 字段。`skills/image-edit/SKILL.md` 因格式与 backend 限制实际未加载，能力来自直接注册的 `@tool` 函数。

## 4. Redis 数据结构

| Key | 类型 | 写入方 | 内容 | TTL |
|---|---|---|---|---|
| `verification:code:{email}` | String | Java | 6 位验证码 | 5 分钟 |
| `jwt:user:{userId}` | String | Java | Token 缓存 | 与 JWT 有效期一致（默认 2 小时） |
| `clip:image:{imageId}` | String(JSON) | Python | `userId/imageId/ossUrl/description/embedding512` | 无 |
| `clip:user:{userId}:image_ids` | Set | Python | 用户图片 ID 集合 | 无 |

> 登出删除 `jwt:user:{userId}`；`JwtUtil.getUserId()` 验签后还要比对 Redis 中的当前 token，旧 JWT 在登出后立即失效。

## 5. 容器编排拓扑

`deploy/docker-compose.yml` 定义五个服务：`aiwear-mysql`、`aiwear-redis`、`aiwear-web-back`、`aiwear-python`、`aiwear-web`。Nginx 对外暴露 8080，其他服务不对外映射。数据库、缓存、上传图片与模型通过 Volume 持久化；CLIP 模型只读挂载，不打入镜像。

**状态**：Compose 文件通过 `docker compose config --quiet` 静态校验；镜像构建、容器启动与完整 E2E 未在本机通过。
