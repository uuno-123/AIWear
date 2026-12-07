# AIWear 阿里云 ECS 部署与运维手册

> 本目录脚本在 **阿里云 Linux ECS** 上执行，绕过本地 Windows Docker daemon 被安全策略阻止的限制。
> 所有脚本均需 `sudo` 或 root 执行，项目根目录默认 `/opt/aiwear`（可用 `AIWEAR_DIR` 覆盖）。

## 一、首次部署顺序

```bash
# 0) 在阿里云控制台购买 ECS（配置建议见下），系统选 Alibaba Cloud Linux 3 / Ubuntu 22.04+
#    安全组开放：22(SSH)、8080(网站)；不要开放 3306/6379/5000/8081

# 1) 初始化服务器（安装 Docker + Compose + swap + 目录）
sudo bash 01_init_server.sh

# 2) 克隆私有仓库（需 GitHub 授权；仓库地址由用户提供）
sudo git clone <PRIVATE_REPO_URL> /opt/aiwear
cd /opt/aiwear

# 3) 配置真实密钥（服务器本地，绝不提交）
cd deploy && cp .env.example .env && vim .env
#    必须填写: MYSQL_ROOT_PASSWORD / MYSQL_PASSWORD / JWT_SECRET / 邮件 / DASHSCOPE_API_KEY

# 4) 准备 CLIP 模型（1.2G，不在 Git 中）—— 二选一
sudo bash deploy/server/03_prepare_model.sh local   # 显示本地 scp 命令，在 Windows 执行上传
sudo bash deploy/server/03_prepare_model.sh hf      # 或直接在 ECS 从 HuggingFace 下载

# 5) 一键部署（构建前端 + 镜像 + 启动 + 健康检查）
cd /opt/aiwear && sudo bash deploy/server/02_deploy.sh
```

部署完成后访问 `http://<ECS公网IP>:8080/`。

## 二、日常运维

```bash
cd /opt/aiwear

# 查看服务状态
docker compose -p aiwear ps

# 查看日志
docker compose -p aiwear logs -f aiwear-web-back     # Java
docker compose -p aiwear logs -f aiwear-python       # AI
docker compose -p aiwear logs -f aiwear-web          # Nginx

# 重启单个服务（数据不丢）
docker compose -p aiwear restart aiwear-web-back

# 更新到最新版本
sudo bash deploy/server/02_deploy.sh

# 回滚到指定版本（不改数据）
sudo bash deploy/server/05_rollback.sh <commit-hash>

# 健康检查
bash deploy/scripts/healthcheck.sh

# 端到端功能测试
bash deploy/scripts/e2e-test.sh
```

## 三、备份与恢复

```bash
# 手动备份
sudo bash deploy/server/04_backup.sh
# 备份目录: /opt/aiwear-backups/<时间戳>/（含 mysql.sql.gz / redis-dump.rdb /
#          storage.tar.gz / model-config.tar.gz / env.backup / git-commit.txt / COMPLETE）

# 定时备份（每天凌晨 3 点）
sudo crontab -e
# 添加: 0 3 * * * /opt/aiwear/deploy/server/04_backup.sh >> /var/log/aiwear-backup.log 2>&1

# 恢复示例
cd /opt/aiwear
gunzip < /opt/aiwear-backups/<时间戳>/mysql.sql.gz | \
  docker compose -p aiwear exec -T aiwear-mysql mysql -uaiwear -p<密码> ai_wear
tar xzf /opt/aiwear-backups/<时间戳>/storage.tar.gz -C /opt/aiwear
```

## 四、ECS 规格建议（基于 2026-12 阿里云公开报价，实际以控制台为准）

| 方案 | 规格 | 参考价 | 适用 |
|---|---|---|---|
| **推荐** | ECS 计算型 c7 `ecs.c7.xlarge` 4核8G + 100G ESSD + 5M带宽 | 活动约 ¥798/年(~¥67/月)；目录价约 ¥391/月 | 正式运行，5-6G 内存满足全栈 |
| 经济 | ECS 通用算力 u1 4核8G + 100G ESSD | 约 ¥89/月 | 预算敏感，长期续费同价活动 |
| 入门(验证) | ECS u1 2核4G 5M + 80G | 约 ¥199/年活动价 | 仅功能验证，内存紧张需 swap |
| 轻量(备选) | 轻量 4核8G 200M峰值不限流量 70G | 约 ¥1159/年(~¥97/月) | 单站点可用，但不支持独立数据盘/升降配/VPC 受限 |

- **不选 GPU**：CLIP 用 CPU 推理，AI 生图走 DashScope 云端 API，无需 GPU。
- **磁盘**：镜像约 3-4.5G + 模型 1.2G + 数据卷约 1G + 系统，建议 ≥ 100G。
- **内存**：最低 3G（需 swap），推荐 8G 从容运行 Java(1G heap)+Python(CLIP)+MySQL+Redis+Nginx。

## 五、HTTPS（有域名时）

1. 域名解析 A 记录指向 ECS 公网 IP；
2. 阿里云控制台申请免费 SSL 证书（或个人用 Let's Encrypt certbot）；
3. 在 `deploy/nginx/conf/nginx.conf` 增加 443 server 块，配置证书路径与 `proxy_pass`；
4. 安全组开放 443，并建议将 80 重定向到 443。

## 六、安全清单

- [x] 数据库/Redis 不暴露公网（Compose 仅绑 127.0.0.1）
- [x] 密钥仅在服务器 `.env`，不进 Git、不进镜像
- [x] 用户图片、模型、数据库不进 Git
- [ ] HTTPS（待域名）
- [ ] 安全组最小化（部署时配置）
- [ ] 旧 DashScope Key / 邮箱授权码轮换（用户侧）
