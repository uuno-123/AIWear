# AIWear API 文档

接口以代码为准。Java 后端提供 `/api/**`，Python AI 服务提供内部 `/api/**`（不直接暴露给浏览器）。统一响应结构为 `Result{code, message, data}`；`code=200` 表示成功。

## 1. Java 后端接口

基础路径：`http://<host>:8081/api`。除登录、发码外，均需在请求头携带 `Authorization: Bearer <token>`。

### 1.1 POST `/user/send-code`

- 认证：无
- 请求：`{"email": "user@example.com"}`
- 返回：`{"code":200,"message":"成功","data":{"sendTo":"***","expireTime":300}}`
- 行为：生成 6 位验证码写 Redis（TTL 5 分钟）并通过 SMTP 发送；已有未过期验证码时拒绝重复发送。
- 依赖：真实 SMTP 配置；未配置时发送失败但验证码仍会占用 Redis 键。

### 1.2 POST `/user/auth`

- 认证：无
- 请求：
  ```json
  {"account": "用户名或邮箱", "password": "至少6位", "verificationCode": "邮箱验证码"}
  ```
- 返回：
  ```json
  {"code":200,"data":{"userId":1,"username":"...","email":"...","token":"..."}}
  ```
- 行为：邮箱路径校验验证码，不存在则自动创建用户；用户名路径用 BCrypt 校验密码，不存在则自动注册。签发 JWT（HS256，默认 2 小时）并写 Redis `jwt:user:{userId}`。

### 1.3 POST `/user/logout`

- 认证：Bearer Token
- 返回：`Result<String>`，`data` 为「退出成功」
- 行为：删除 Redis 会话键。`JwtUtil.getUserId()` 会比对会话中的当前 token，登出后旧 Token 立即失效。

### 1.4 POST `/file/upload/image`

- 认证：Bearer Token
- 请求：`multipart/form-data`，字段名 `file`，图片类型，≤ 50MB
- 返回：
  ```json
  {"code":200,"data":{"url":"/files/images/xxx.png","fileName":"xxx.png","fileSize":12345}}
  ```
- 行为：临时落盘 → Python 审核 → 复制到 `local-oss` → Python 向量化 → MySQL 元数据落库。

### 1.5 GET `/file/my-images`

- 认证：Bearer Token
- 返回：`Result<List<ImageFile>>`，字段含 `id/userId/fileName/fileSize/ossUrl`
- 行为：按当前用户过滤，`id DESC`。

### 1.6 POST `/file/search`

- 认证：Bearer Token
- 请求二选一：
  - 文搜图：`application/x-www-form-urlencoded`，`query=关键词`
  - 图搜图：`multipart/form-data`，字段名 `file`
- 返回：`Result<List<SearchImageResponse>>`，元素含 `filePath`、`fileName`
- 行为：Java 查本人图片建立 URL→文件名映射；Python 执行检索。相似度字段未透出到响应。

### 1.7 POST `/file/edit`

- 认证：Bearer Token
- 请求：
  ```json
  {"image": "/files/images/xxx.png", "instruction": "make it brighter"}
  ```
- 返回：`{"code":200,"data":{"url":"...","saveUrl":"/files/image/edited/xxx.png"}}`
- 行为：校验图片归属 → 调 Python AI → 下载结果 → 保存到本地 → 写 `records`。

### 1.8 POST `/file/merge`

- 认证：Bearer Token
- 请求：
  ```json
  {"image1": "...", "image2": "...", "instruction": "把两张图合成一张"}
  ```
- 返回：同编辑接口。
- 行为：两张图都必须属于当前用户；结果写入 `image/merged/`，记录 `action=merge`。

### 1.9 GET `/record/my`

- 认证：Bearer Token
- 查询参数：`action`（可选，`edit` / `merge`）
- 返回：`Result<List<Record>>`，字段含 `id/userId/action/inputOssUrl1/inputOssUrl2/instruction/resultUrl/outputOssUrl`
- 行为：按用户与可选动作过滤，`id DESC`。

### 1.10 GET `/files/**`

- 认证：无
- 行为：静态读取 `local-oss/` 下文件，由 `LocalStorageConfig` 映射。无鉴权，属于演示项目边界。

## 2. Python AI 服务接口（内部）

基础路径：`http://aiwear-python:5000`（容器）或 `http://127.0.0.1:5000`（宿主）。内网隔离；配置 `PYTHON_INTERNAL_TOKEN` 后，请求必须携带一致的 `X-Internal-Token`（留空则不启用）。

### 2.1 POST `/api/validate-image`

- 请求：multipart `file`
- 返回：`{"code":200,"allow":true}`；异常时 `{"code":500,"allow":false}`

### 2.2 POST `/api/upload-image`

- 请求：JSON `{"userId":1,"ossUrl":"..."}`，兼容多种 URL 字段名
- 返回：`{"success":true,"imageId":"...","description":"...","embeddingDim":512}`
- 行为：下载图片 → 描述 → CLIP 向量化 → Redis 写入。

### 2.3 POST `/api/search-image`

- 请求：multipart `userId`，加 `file`（图搜图）或 `query`（文搜图）
- 返回：`{"code":200,"message":"查询成功","data":[{"filePath":"...","similarity":0.82}]}`
- 说明：图搜图用 CLIP；文搜图用关键词/Jaccard + LLM 兜底。

### 2.4 POST `/api/skill/image`

- 请求：multipart `instruction`，加 `file`（编辑）或 `file1` + `file2`（合并）
- 返回：`{"success":true,"url":"..."}`
- 风险：内部失败时可能返回 `success:true, url:""`，调用方必须检查 `url` 是否为空。

## 3. 错误响应

业务异常在当前实现中通常表现为 HTTP 200 + `{"code":500,"message":"具体原因"}`；参数校验为 `code:400`；未捕获异常为 HTTP 500 + 通用文案。前端 `services/http.js` 对 `code !== 200` 统一 reject 并提示。

## 4. 测试脚本注意

`deploy/scripts/e2e-test.sh` 的文搜图用例使用 form-urlencoded，编辑用例字段名为 `image`，与 Controller 实际参数一致。脚本只会验证接口连通与响应结构，不代表检索结果相关性或 AI 生成结果正确；AI 生成用例默认跳过。
