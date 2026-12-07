# 服务器部署脚本（历史参考，未在本项目验证）

> 本次交付目标是 **GitHub 公开求职作品集**，不包含任何云服务器购买、公网部署或 HTTPS 配置。
> 本目录脚本是此前为 Linux 服务器准备的运维草案，**未执行过完整部署验证**，仅作为工程实践材料保留。
> 不要把它们理解为「一键上线已通过测试」。本地复现请以 `docs/LOCAL_SETUP.md` 为准。

所有脚本默认在 Linux 服务器以 root / sudo 执行，项目根目录可通过 `AIWEAR_DIR` 覆盖（默认 `/opt/aiwear`）。

## 脚本用途

| 脚本 | 作用 | 状态 |
|---|---|---|
| `01_init_server.sh` | 安装 Docker / Compose、交换分区与目录 | 仅编写，未验证 |
| `02_deploy.sh` | 构建前端、构建镜像、启动 Compose | 仅编写，未验证 |
| `03_prepare_model.sh` | 下载 CLIP 模型到本地目录 | 仅编写，未验证 |
| `04_backup.sh` | 备份数据库、缓存、图片与配置 | 仅编写，未验证 |
| `05_rollback.sh` | 回滚到指定 Git 提交 | 仅编写，未验证 |

> 注意：`04_backup.sh` 会把 `.env` 复制为 `env.backup`，备份目录包含真实密钥，必须设置严格权限且不得外传。

## 若将来需要在自有 Linux 机器上使用

```bash
cd /opt/aiwear
cp deploy/.env.example deploy/.env   # 填写真实密码与 Key，绝不提交
bash deploy/scripts/healthcheck.sh   # 健康检查
bash deploy/scripts/e2e-test.sh      # 端到端脚本（AI 生成类默认跳过）
```

Docker Compose 拓扑与已知限制见 `docs/ARCHITECTURE.md`、`docs/LOCAL_SETUP.md`。相对 URL 与跨服务下载已通过 `LOCAL_STORAGE_INTERNAL_BASE_URL` 分离，但完整链路尚未实机验证。

## 安全边界（如实记录）

- 主 `docker-compose.yml` 将 MySQL / Redis 仅绑定 `127.0.0.1`，并要求通过 `.env` 注入密码与 JWT 密钥。
- 仓库中只有 `.env.example` 占位值；真实 `.env`、用户图片、模型权重、数据库数据均被 `.gitignore` 排除。
- 未实现 HTTPS、未配置安全响应头与限流；旧 DashScope Key / 邮箱授权码应由持有人轮换。
- 历史草案 `docker-compose-mid.yml` 只有中间件与占位前端，且 Redis 无认证并监听全网卡，已从公开仓库中移除，不应使用。
