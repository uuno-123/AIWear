# AIWear 前端（Vue 3 + Vite）

本目录是 AIWear 的 Web 前端：登录/注册、我的图片、文搜图、图搜图、AI 编辑、AI 合并、历史记录。接口由 Java 后端 `/api/**` 提供，Python AI 服务不直接对前端暴露。

> 项目整体说明、架构和演示前提请先看仓库根目录 `README.md` 与 `docs/`。

## 技术栈与代码结构

- Vue 3（组合式 API）、Vue Router 4、Pinia、Axios、Element Plus、Vite。

```
src/
├── main.js                     # 入口：Pinia / Router / Element Plus 注册
├── App.vue                     # 登录页与后台布局切换
├── assets/styles/style.css     # 全局样式
├── router/index.js             # 路由表 + meta.auth 登录守卫
├── store/auth.js               # JWT / 用户信息持久化（localStorage）
├── services/http.js            # Axios 实例：统一带 Bearer Token、统一错误处理
├── services/api.js             # 业务接口封装
├── views/                      # Login / Edit / Merge / Images / Records 五个页面
└── components/                 # AppHeader / AppSidebar / ImageSelectModal
```

建议阅读顺序：`main.js` → `router/index.js` → `store/auth.js` → `services/http.js` → `services/api.js` → `views/*.vue`。

## 真实接口调用

`api.js` 中封装的调用（baseURL 为 `/api`）：

| 前端函数 | 方法 / 路径 | 调用页面 |
|---|---|---|
| `sendCode` | POST `/user/send-code` | 登录页 |
| `auth` | POST `/user/auth` | 登录页 |
| `logout` | POST `/user/logout` | 顶栏 |
| `uploadMyImage` | POST `/file/upload/image` | 我的图片 |
| `myImages` | GET `/file/my-images` | 我的图片 / 编辑 / 合并 |
| `searchImages` | POST `/file/search` | 我的图片（文搜图 / 图搜图） |
| `editImage` | POST `/file/edit` | 编辑页 |
| `mergeImages` | POST `/file/merge` | 合并页 |
| `myRecords` | GET `/record/my` | 历史记录 |

接口统一返回 `{ code, message, data }`；`code !== 200` 由 `http.js` 拦截并提示。近期接口路径为 `/api/file/edit`、`/api/file/merge`、`/api/file/search`，**不存在 `/api/file/python/*` 路由**。

## 本地开发

环境：Node.js 18+，Java 后端已启动在 `http://localhost:8081`，MySQL / Redis 可用，Python AI 服务按需要启动。

```bash
npm install
# 可选：在 fronted/.env.development.local 中设置 PROXY_TARGET=http://localhost:8081
npm run dev
```

默认访问 `http://localhost:5173`。生产构建用 `npm run build`，产物在 `fronted/dist/`，由 Nginx 挂载。

## 已实现与限制

- 已实现：路由守卫与 redirect、登录态持久化、请求头自动带 Token、五类页面交互、图片选择弹框、编辑/合并长超时、文搜图表单编码与图搜图 FormData 的差异处理。
- 限制：Token 存 localStorage 存在 XSS 风险；无 Token 刷新；没有前端自动化测试；退出时后端失败也会清除本地 Token（服务端旧 JWT 在过期前仍有效）。
