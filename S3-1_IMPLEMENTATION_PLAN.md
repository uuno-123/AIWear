# AIWear S3-1：Docker 镜像实施前核验与实施计划

生成时间：2026-12-07
模式：**只读核验 + 实施计划**。本次未修改任何现有代码或配置、未创建 Dockerfile、未修改 requirements.txt、未运行数据库迁移、未连接数据库、未上传 GitHub、未部署云服务器、未输出任何真实密钥。唯一新建文件为本计划文档。

---

# 第一部分：核验结果

## 一、Java 文件存储核实

### 1.1 LocalStorageConfig 完整实现（`AIWear/src/main/java/com/bitejiuyeke/config/LocalStorageConfig.java`）
```java
@Configuration
public class LocalStorageConfig implements WebMvcConfigurer {
    @Value("${local.storage.dir:local-oss}")   // 默认 local-oss
    private String storageDir;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(storageDir).toAbsolutePath().normalize().toUri().toString();
        if (!location.endsWith("/")) location = location + "/";
        registry.addResourceHandler("/files/**").addResourceLocations(location);
    }
}
```
作用:把 `local.storage.dir` 目录映射为 Spring Boot 静态资源 `/files/**`。**注意**:这里用的是 `toAbsolutePath()`——相对路径 `local-oss` 会被解析为**进程工作目录**下的路径,因此容器内工作目录(`WORKDIR`)必须与挂载点一致。

### 1.2 两个目录的实际用途与调用链

| 目录 | 配置键 | 默认值 | 用途 | 生命周期 |
|---|---|---|---|---|
| `uploads/` | `file.upload.dir` | `uploads` | 上传**临时中转**:`FileServiceImpl.uploadImage()` 先 `file.transferTo(uploads/images/{uuid}.ext)`,供 Python 审核;审核+OSS 成功后在 `finally` 中 `Files.deleteIfExists()` 删除 | 临时,成功后删除(失败时保留便于排查) |
| `local-oss/` | `local.storage.dir` | `local-oss` | **永久存储**:`OssService.upload()` 把文件从 `uploads` 复制到 `local-oss/images/{uuid}.ext`,并通过 `/files/**` 对外提供访问 | 永久,需持久化 Volume |

补充:`local-oss/image/edited/`、`local-oss/image/merged/` 存放 AI 编辑/合并的最终结果(由 `PythonImageServiceImpl` 写入)。**结论:两个目录都在使用,职责不同,`uploads` 可不持久化(临时),`local-oss` 必须持久化。**

### 1.3 图片 URL 完整生成逻辑
```
FileServiceImpl.uploadImage():
  objectKey = "images/" + uuid + extension
  url = ossService.upload(objectKey, localFile, contentType)

OssService.upload():
  target = Paths.get(storageDir, objectKey).toAbsolutePath().normalize()   // local-oss/images/xxx
  Files.copy(localFile -> target)
  return buildUrl(objectKey)

OssService.buildUrl():
  base = baseUrl 去掉末尾 "/"
  return base + "/" + objectKey        // 例: http://127.0.0.1:8081/files/images/xxx.jpg
```
最终 URL 由**纯字符串拼接**得到,并存入数据库 `files.oss_url` 字段,前端直接拿这个 URL 加载图片。

### 1.4 `LOCAL_STORAGE_BASE_URL` 是否支持相对路径 `/files/` —— **支持**
`buildUrl()` 只是字符串拼接,不校验协议、不强制绝对 URL。设为 `/files` 时会生成 `/files/images/xxx.jpg`,浏览器会按同源相对路径解析,经 Nginx `/files/` 路由访问——**这是容器化推荐的设置**(避免写死 `127.0.0.1:8081` 导致用户浏览器访问自己本机)。

### 1.5 容器内推荐挂载路径与环境变量
| 项 | 推荐值 | 说明 |
|---|---|---|
| 工作目录 | `WORKDIR /app` | 保证 `Paths.get("local-oss").toAbsolutePath()` 解析到 `/app/local-oss` |
| 永久存储挂载 | 宿主机 `./data/aiwear/storage` → 容器 `/app/local-oss` | 持久化用户图片与 AI 结果 |
| 临时目录 | 容器内 `/app/uploads`(可不挂载,或挂载 tmpfs) | 上传中转,成功后删除 |
| `LOCAL_STORAGE_DIR` | `/app/local-oss`(或保持默认 `local-oss` 并依赖 WORKDIR) | 与 `LocalStorageConfig` 映射保持一致 |
| `FILE_UPLOAD_DIR` | `/app/uploads`(或保持默认 `uploads`) | 注意:代码中键名为 `file.upload.dir`,**当前 `application.yml` 未显式声明该键**,走 `@Value` 默认值;Docker 环境变量名需为 `FILE_UPLOAD_DIR` 才能被 Spring 宽松绑定识别 |
| `LOCAL_STORAGE_BASE_URL` | `/files`(推荐)或 `https://<域名>/files` | 相对路径最稳妥,配合 Nginx `/files/` 路由 |

> ⚠️ 注意:`application.yml` 中未显式配置 `file.upload.dir`,若要用环境变量覆盖,需确认 Spring 宽松绑定对 `@Value("${file.upload.dir:uploads}")` 生效(通常 `FILE_UPLOAD_DIR` 可注入);实施时建议实测验证。

---

## 二、Python 容器依赖核实

### 2.1 版本实测
| 项 | 实测值 |
|---|---|
| Python | **3.13.17** |
| Torch | **2.15.0+cpu**,`cuda.is_available()=False`,安装来源 `torch-2.15.0+cpu.dist-info`,体积 549M,无 CUDA 库 |
| Transformers | 5.22.2 |
| 其他 | dashscope 1.25.9 / langchain-community 0.4.2 / langchain-core 1.7.6 / deepagents 0.7.34 / flask 3.1.3 / redis 7.3.0 / pillow 13.0.0 / requests 2.34.2 / sympy 1.14.0 / python-dotenv 1.2.4 / flask-cors 6.0.5 |

### 2.2 requirements.txt 与 import 对比:未声明的运行时依赖
`server.py` 的全部第三方 import:`PIL`(pillow)、`requests`、`redis`、**`torch`**、`transformers`、`dashscope`、`deepagents`、`flask`、`flask.cli`、`langchain_community`、`langchain_core`、`sympy`。

**关键缺口:`torch` 被直接 `import torch`,但 requirements.txt 完全未声明。** transformers 5.22.2 中 torch 是 optional extra(`torch>=2.6; extra=="torch"`),`pip install transformers` **不会**自动安装 torch,容器会在 import 阶段直接崩溃。

传递依赖(会自动安装,无需手写但需确认版本):`langchain 1.4.9`、`langchain-classic 1.0.8`、`langchain-anthropic 1.7.10`、`langchain-google-genai 4.4.3`、`huggingface-hub 2.4.0`、`tokenizers 0.23.3`、`numpy 2.5.4`、`safetensors 0.8.0`。`accelerate` 未安装,但 CLIP CPU 推理不需要。

`download.py` 额外用到 `modelscope`(仅下载模型用,运行时不需要;Dockerfile 不应包含它)。

### 2.3 兼容性核验
- **Python 3.13**:实测所有依赖在 3.13.17 下已安装且 `import server` 成功(输出"Agent 已经启用"),当前组合**可用**。
- **CPU Torch + Transformers 5.22.2**:torch 2.15.0 满足 transformers 的 `torch>=2.6` 约束 ✓
- **DeepAgents 0.7.34**:要求 `langchain-core<2.0,>=1.7.6`,实际 1.7.6 恰好满足下限 ✓;要求 `langchain>=1.4.9`,实际 1.4.9 ✓
- **LangChain 链**:community 0.4.2 要求 core `<2.0,>=1.4.0`,实际 1.7.6 ✓
- **numpy**:community 在 Python≥3.13 要求 `numpy>=2.1.0`,实际 2.5.4 ✓
- **风险提示**:deepagents 的 langchain-core 下限是 1.7.6(正好卡死),pip 在 Linux 上若解析到不同版本可能冲突;**建议实施时保持 requirements 里的精确版本,并在 Dockerfile 中按当前 lock 版本安装**。

### 2.4 CPU 版 Torch 的 Linux 安装命令
```dockerfile
# 推荐:走 PyTorch 官方 CPU 索引,避免拉取 CUDA 依赖(可省约 1-2GB)
RUN pip install --no-cache-dir torch==2.15.0 \
      --index-url https://download.pytorch.org/whl/cpu
```
注意:镜像必须基于 **Linux x86_64** 基础镜像(`python:3.13-slim`),且 `torch==2.15.0` 的 CPU wheel 需确认有 cp313 版本(2.15 系列支持 Python 3.13;若拉取失败,退而求其次用 `torch==2.6.0+cpu` 并同步调整 transformers 或接受版本差异——实施时需实测)。

### 2.5 CLIP 模型加载代码与目录结构
- 加载代码(`server.py` 60-81 行):`CLIPProcessor.from_pretrained(CLIP_MODEL_DIR)` + `CLIPModel.from_pretrained(CLIP_MODEL_DIR)`,延迟单例加载,线程锁保护。
- 默认路径:`os.path.join(os.path.dirname(os.path.abspath(__file__)), "models", "clip-vit-base-patch16")`,可被 `CLIP_MODEL_DIR` 环境变量覆盖。
- 实际目录:`AIWearPython/models/clip-vit-base-patch16/`,含 `pytorch_model.bin`(571M)、`flax_model.msgpack`(571M)、`config.json`、`preprocessor_config.json`、`tokenizer.json`、`vocab.json`、`merges.txt`、`special_tokens_map.json`、`tokenizer_config.json`、`README.md`、`*.gitattributes`。
- **PyTorch 路径只需 `pytorch_model.bin` + 各 json/txt 配置,`flax_model.msgpack` 可排除**(省 571M)。

### 2.6 不把模型和真实 .env 打进镜像的方案
1. **`.dockerignore`(AIWearPython)**:排除 `.env`(含真实 Key)、`.venv`(1.1G)、`models/`(1.2G)、`__pycache__/`、`*.pyc`、`data/`。
2. **模型 Volume**:运行时挂载 `./AIWearPython/models/clip-vit-base-patch16:/models/clip-vit-base-patch16:ro`,并设置 `CLIP_MODEL_DIR=/models/clip-vit-base-patch16`。
3. **Key 注入**:Compose 用 `env_file: deploy/.env`(仅服务器本地,已被 gitignore)或 `environment: DASHSCOPE_API_KEY=${DASHSCOPE_API_KEY}`,**绝不写进 Dockerfile / 镜像层**。

---

## 三、生产启动方式核实

### Java
| 项 | 结论 |
|---|---|
| Jar 路径 | `AIWear/target/AIWear-1.0-SNAPSHOT.jar`(46M,含内嵌 Tomcat) |
| Java 版本 | Java 17(pom `maven.compiler.source/target=17`),Spring Boot 3.2.0 |
| 启动命令 | `java -jar /app/AIWear-1.0-SNAPSHOT.jar`(可加 JVM 内存参数,如 `-Xms512m -Xmx1g`) |
| 容器内 localhost 依赖 | 存在 4 处默认值,均在容器内指向自身,必须环境变量覆盖:①`MYSQL_HOST` 默认 `127.0.0.1:3307`;②`REDIS_HOST` 默认 `127.0.0.1`;③`PYTHON_SERVICE_BASE_URL` 默认 `http://127.0.0.1:5000`;④`LOCAL_STORAGE_BASE_URL` 默认 `http://127.0.0.1:8081/files`。另 `PythonImageServiceImpl` 代码中 `@Value` 也有 `127.0.0.1:5000` 默认。 |
| 环境变量注入 | application.yml 已全部用 `${VAR:default}` 占位;通过 Compose `environment` 注入即可,无需改代码 |

### Python
| 项 | 结论 |
|---|---|
| 监听地址 | `FLASK_HOST` 默认 `0.0.0.0`(代码中 `os.getenv("FLASK_HOST","0.0.0.0")`),**已满足容器要求**;只需不覆盖为 127.0.0.1 |
| 健康检查接口 | **不存在**。仅 4 个业务路由:`/api/validate-image`、`/api/upload-image`、`/api/search-image`、`/api/skill/image`。建议实施阶段新增轻量 `/health`(返回 `{"status":"ok"}`)供 Compose healthcheck;本次不修改 |
| Gunicorn 必要性 | 源码注释已写明"生产环境请使用 gunicorn"。**建议生产用 gunicorn**(如 `gunicorn -w 1 -k gthread --threads 4 -b 0.0.0.0:5000 server:app`);注意 CLIP 模型是进程内单例,多 worker 会重复加载模型(每个约 600MB),**必须限制 `-w 1`** |
| 临时文件目录 | `tempfile.gettempdir()`(容器内通常为 `/tmp`);PythonImageServiceImpl(Java 侧)用 `Files.createTempFile` 同理。AI 编辑/合并在 `/tmp` 生成临时图,需确保容器有可写 `/tmp` |
| 模型目录 | 容器推荐 `/models/clip-vit-base-patch16`,由 `CLIP_MODEL_DIR` 指定,Volume 只读挂载 |

---

# 第二部分：S3-1 实施计划

## 1. Java Dockerfile 设计（`AIWear/Dockerfile`,新增）
```dockerfile
# 阶段1:构建
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

# 阶段2:运行
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/AIWear-1.0-SNAPSHOT.jar /app/app.jar
EXPOSE 8081
ENTRYPOINT ["java","-Xms512m","-Xmx1g","-jar","/app/app.jar"]
```
要点:多阶段减小体积;WORKDIR `/app` 与 `local-oss` 相对路径解析一致;不打包 `target` 旧产物(`.dockerignore` 排除)。

## 2. Python Dockerfile 设计（`AIWearPython/Dockerfile`,新增）
```dockerfile
FROM python:3.13-slim
WORKDIR /app
# CPU torch 单独安装,避免 CUDA 依赖
RUN pip install --no-cache-dir torch==2.15.0 \
      --index-url https://download.pytorch.org/whl/cpu
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY server.py .
EXPOSE 5000
ENV FLASK_HOST=0.0.0.0 FLASK_PORT=5000 FLASK_DEBUG=0 \
    CLIP_MODEL_DIR=/models/clip-vit-base-patch16
CMD ["gunicorn","-w","1","-k","gthread","--threads","4", \
     "--timeout","300","-b","0.0.0.0:5000","server:app"]
```
要点:**不 COPY `.env`/`.venv`/`models/`**;gunicorn 单 worker(避免重复加载模型);超时放宽到 300s(AI 生成耗时)。

## 3. 两个 .dockerignore 设计
- `AIWear/.dockerignore`:`target/`、`.git/`、`.idea/`、`src/test/`、`*.iml`、`local-oss/`、`uploads/`
- `AIWearPython/.dockerignore`:`.env`(最重要,防真实 Key 进镜像)、`.venv/`、`models/`、`__pycache__/`、`*.pyc`、`data/`、`*.log`

## 4. requirements.txt 需要补充的依赖
| 依赖 | 版本 | 原因 |
|---|---|---|
| `torch` | 2.15.0(CPU) | 被直接 import 但未声明;通过 CPU index 安装(见上) |
| `gunicorn` | 最新稳定 | 生产 WSGI 服务器(源码注释建议) |
| 可选 `modelscope` | 最新 | 仅 `download.py` 用;若镜像内需重新下载模型才加,挂载模型时不需要 |

## 5. 模型 Volume 设计
```
宿主机 ./AIWearPython/models/clip-vit-base-patch16  →  容器 /models/clip-vit-base-patch16:ro
环境变量 CLIP_MODEL_DIR=/models/clip-vit-base-patch16
```
建议生产只保留必需文件(排除 `flax_model.msgpack`,省 571M);本次不删除任何文件,仅在部署时通过裁剪副本实现。

## 6. 需要调整的环境变量（通过 Compose 注入,不改代码）
| 服务 | 变量 | 值 |
|---|---|---|
| Java | `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DB` / `MYSQL_USER` / `MYSQL_PASSWORD` | `aiwear-mysql` / `3306` / `ai_wear` / ... |
| Java | `REDIS_HOST` / `REDIS_PORT` | `aiwear-redis` / `6379` |
| Java | `PYTHON_SERVICE_BASE_URL` | `http://aiwear-python:5000` |
| Java | `LOCAL_STORAGE_DIR` / `FILE_UPLOAD_DIR` | `/app/local-oss` / `/app/uploads` |
| Java | `LOCAL_STORAGE_BASE_URL` | `/files`(推荐,配合 Nginx) |
| Java | `JWT_SECRET` / `MAIL_*` | 占位,由 `.env` 注入 |
| Python | `DASHSCOPE_API_KEY` | 由 `deploy/.env` 注入,不进镜像 |
| Python | `REDIS_HOST` / `REDIS_PORT` | `aiwear-redis` / `6379` |
| Python | `CLIP_MODEL_DIR` | `/models/clip-vit-base-patch16` |
| Python | `FLASK_HOST` / `FLASK_PORT` / `FLASK_DEBUG` | `0.0.0.0` / `5000` / `0` |

## 7. 镜像构建命令
```bash
# Java
docker build -t aiwear-back:1.0 -f AIWear/Dockerfile AIWear/
# Python
docker build -t aiwear-python:1.0 -f AIWearPython/Dockerfile AIWearPython/
# 验证
docker images | grep aiwear
```

## 8. 构建成功的验收标准
1. 两个 `docker build` 均成功退出(exit 0),镜像 tag 正确。
2. Java 镜像内 `java -version` 为 17;容器启动后 Tomcat 在 8081 监听(日志出现 `Started AIWearApplication`)。
3. Python 镜像内 `python --version` 为 3.13.x;`import torch`(2.15.0+cpu)、`import server` 均成功(输出"Agent 已经启用")。
4. 镜像层不含真实密钥:对镜像执行 `docker history`/`docker run --rm <img> find / -name .env`,确认无 `DASHSCOPE_API_KEY` 真实值、无 `.venv`/`models`。
5. Python 镜像大小不含模型(约 2-3GB),模型通过 Volume 挂载后 `CLIP_MODEL_DIR` 可访问、CLIP 加载成功。
6. 环境变量注入后容器内无 `localhost` 指向其他服务的连接(用 `docker exec` 检查环境变量值)。
7. 若新增了 `/health`,`curl localhost:5000/health` 返回正常(此项属后续实施,不在本次)。

---

## 三、待用户确认（进入实施前）
1. 是否同意 Python 用 **gunicorn 单 worker** 启动(限制 `-w 1` 避免重复加载模型)?
2. `LOCAL_STORAGE_BASE_URL` 采用**相对路径 `/files`**(需 Nginx 加 `/files/` 路由)还是**绝对域名**?
3. 是否接受在 S3-1 阶段**新增 `/health` 接口**到 `server.py`(属于代码修改,需单独授权)?
4. Torch 版本策略:保持 `2.15.0+cpu`(需确认 cp313 wheel 可拉取)还是降级到已验证可安装的稳定 CPU 版本?
5. 模型裁剪:是否同意部署时只挂载 `pytorch_model.bin`+配置文件(排除 flax 571M)?

本计划严格只读生成,未改动任何现有文件,等待人工验收与实施授权。
