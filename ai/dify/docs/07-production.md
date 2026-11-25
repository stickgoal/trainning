# 07 · 生产级部署：从能跑到敢上生产

> 目标：拿一份生产检查清单，逐项确认后再把 Dify 暴露给真实用户。

## 1. 生产 vs 开发部署的差异

| 项 | 开发（docs/01） | 生产 |
|---|---|---|
| 密钥 | 脚本随机生成 | 随机生成 + 密钥管理，**绝不提交 Git** |
| 管理员 | /install 裸奔 | `INIT_PASSWORD` 先占位，防抢先注册 |
| 协议 | HTTP | HTTPS（nginx 内置 certbot 或外层网关） |
| 数据库 | 容器内 Postgres | 容器内 + 定期备份（或托管 RDS） |
| 向量库 | 默认 Weaviate | 按数据量选型（见第 4 节） |
| 监控 | docker ps | 健康检查 + 日志采集 + 告警 |
| 升级 | 随意 | 备份 → 灰度 → 验证 → 回滚预案 |

## 2. .env 安全项（生产必改）

`docker/.env` 里这些值，**首次启动前**全部换掉（deploy 脚本已自动处理，手工部署照着做）：

```bash
cd ~/dify/docker

# 生成随机值（每条单独执行）
openssl rand -base64 42        # → SECRET_KEY
openssl rand -base64 24        # → DB_PASSWORD、REDIS_PASSWORD（可同一个）
openssl rand -base64 24        # → PLUGIN_DAEMON_KEY
openssl rand -base64 24        # → INIT_PASSWORD（管理员初始化密码）
python3 -c "import secrets; print(secrets.token_urlsafe(32))"  # → DIFY_AGENT_API_TOKEN
```

| 变量 | 作用 | 注意事项 |
|---|---|---|
| `SECRET_KEY` | 加密会话/凭证 | **上线后别改**，改了全员掉线、文件 URL 失效 |
| `INIT_PASSWORD` | 锁住 /install 页面 | 防别人抢先注册管理员 |
| `DB_PASSWORD` / `REDIS_PASSWORD` | 中间件密码 | 默认值是公开的，必须改 |
| `PLUGIN_DAEMON_KEY` / `PLUGIN_DIFY_INNER_API_KEY` | 插件间内部调用 | 默认值同样是公开的 |
| `DIFY_AGENT_SERVER_SECRET_KEY` | Agent 令牌加密 | 注释里明确要求生产替换 |
| `CONSOLE_API_URL` / `CONSOLE_WEB_URL` / `APP_WEB_URL` | 对外 URL | OAuth 回调和分享链接靠它们 |
| `WEB_API_CORS_ALLOW_ORIGINS` | API 跨域 | 生产别用 `*`，列确切域名 |
| `NGINX_CLIENT_MAX_BODY_SIZE` | 上传体积 | 默认 100M，按需调 |
| `SSRF_PROXY_ALLOW_PRIVATE_IPS` | 允许工作流访问的内网段 | 默认全禁，按最小化原则开 |

## 3. HTTPS

**方案 A：Dify 自带 nginx + certbot**（单机推荐）

```bash
cd ~/dify/docker
# .env 里配置
NGINX_HTTPS_ENABLED=true
NGINX_ENABLE_CERTBOT_CHALLENGE=true
NGINX_SERVER_NAME=dify.yourdomain.com
NGINX_SSL_CERT_FILENAME=dify.yourdomain.crt      # 放入 docker/nginx/ssl/
NGINX_SSL_CERT_KEY_FILENAME=dify.yourdomain.key
docker compose down && docker compose up -d
```

**方案 B：外层网关**（已有 Caddy/Traefik/SLB）

Dify 只监听内网端口，外层终结 TLS 反代到 `http://<dify>:80`。注意转发 `/v1` 流式接口时关缓冲：

```nginx
location /v1/ {
    proxy_pass http://dify_upstream;
    proxy_buffering off;                 # SSE 必须
    proxy_cache off;
    proxy_read_timeout 3600s;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
}
```

## 4. 向量库选型

| 向量库 | 数据量 | 部署成本 | 选型建议 |
|---|---|---|---|
| Weaviate（默认） | 中 | 中（独立容器） | 默认用它，别折腾 |
| pgvector | 小-中 | **低**（Postgres 扩展，一个容器搞定） | 内存紧张的开发/小生产 |
| Qdrant | 大 | 中 | 纯向量场景，性能好、资源省 |
| Milvus | 很大 | 高（etcd+minio+milvus） | 千万级以上向量 |
| Elasticsearch | 大 | 高 | 已有 ES，且要混合检索 |

切换：改 `.env` 的 `VECTOR_STORE` 再启动对应 profile（compose 已内置）。⚠️ **换向量库 = 索引不迁移 = 知识库全部重建**，选型要在灌数据前定。

## 5. 备份与恢复

```bash
# —— 备份（每天定时，crontab）——
mkdir -p ~/dify-backup/$(date +%F)

# ① 数据库（应用元数据、用户、知识库配置全在这）
docker exec -t dify-db-postgres-1 pg_dump -U postgres dify \
  | gzip > ~/dify-backup/$(date +%F)/dify-db.sql.gz

# ② 上传的文件/存储卷
tar czf ~/dify-backup/$(date +%F)/dify-volumes.tgz -C ~/dify/docker/volumes .

# ③ .env 和 override（配置也是资产）
cp ~/dify/docker/.env ~/dify-backup/$(date +%F)/

# 保留 14 天
find ~/dify-backup -maxdepth 1 -mtime +14 -exec rm -rf {} \;
```

恢复：停 Dify → 解压 volumes → `gunzip -c xxx.sql.gz | docker exec -i dify-db-postgres-1 psql -U postgres dify` → 启动。

> 向量库数据在 `volumes/weaviate`，一起备；但换过向量库版本（Weaviate 小版本跳跃）的备份不一定能直接恢复，**恢复演练要定期做**。

## 6. 升级流程

```bash
cd ~/dify
# 1) 备份（见第 5 节）——不可跳过
# 2) 拉目标版本
git fetch --tags
git checkout 1.18.0            # 示例：目标 tag
cd docker

# 3) 对比配置：把新 .env.example 与你 .env 的差异合入你的 .env
diff .env.example .env

# 4) 拉镜像重启
docker compose pull
docker compose up -d

# 5) 验证
docker compose ps
curl -s http://localhost/v1/info -H "Authorization: Bearer $KEY"
```

⚠️ **Weaviate 版本陷阱**：1.17.1 把 Weaviate 升到了 1.39.x。如果老数据在旧版 Weaviate 里，**必须按版本路径逐级升级**，跳版可能静默损坏向量索引（ release notes 明确警告）。拿不准就先在测试环境演一次。

⚠️ 数据库迁移是 api 容器启动时自动跑的，升级后看 `docker compose logs api --tail=100` 确认无迁移错误。

## 7. 监控与日志

```bash
# 容器状态与重启次数（重启次数一直涨 = 有问题）
watch -n 5 'docker compose ps'

# 实时日志
docker compose logs -f --tail=200 api worker

# 容器资源
docker stats
```

生产建议再补：

| 层 | 手段 |
|---|---|
| 容器 | Docker healthcheck 已内置；接 Portainer/cAdvisor 看资源 |
| 日志 | Filebeat/Loki 收集 `LOG_FILE=/app/logs/server.log` |
| 应用 | Dify 内置「日志」页看每次调用的 token/耗时；接 Sentry（`API_SENTRY_DSN`） |
| 告警 | 磁盘 >80%、api 5xx 率、worker 队列堆积（Celery 队列深度） |

## 8. 性能与容量

| 场景 | 调法 |
|---|---|
| API 并发不够 | `.env` 的 `SERVER_WORKER_AMOUNT=1` 提到 2–4 |
| 文档索引慢 | `CELERY_WORKER_AMOUNT` 提到 4–8；Helm 部署可拆独立 embedding 队列（1.17 支持） |
| 大文档解析 OOM | worker 容器加内存限制；巨型 PDF 先拆 |
| 长回答被截断 | 模型的 max_tokens；`TEXT_GENERATION_TIMEOUT_MS`（默认 60s） |
| 多工作区 | 单实例支持多租户工作区；跨地域再考虑多实例 |

💡 本地 Ollama 是最大瓶颈：qwen3:4b 在 CPU 上 5–10 tok/s，一个回答几十秒。生产要么上 GPU，要么换 API 模型（DeepSeek/通义等，Dify 里加供应商即可，代码零改动）。

## 9. 安全加固清单

- [ ] 全部默认密钥已换（第 2 节）
- [ ] `INIT_PASSWORD` 已设，/install 不裸奔
- [ ] HTTPS + HSTS；控制台不暴露在内网以外（或加 SSO/IP 白名单）
- [ ] `WEB_API_CORS_ALLOW_ORIGINS` 不用 `*`
- [ ] API Key 只存服务端；按应用建独立 Key（泄露了只废一把）
- [ ] 防火墙只放 80/443；5003（插件调试）、5432/6379 不对外
- [ ] SSRF 白名单按最小原则开
- [ ] 定期 `docker image prune` + 主机打补丁
- [ ] 备份做了恢复演练（没演练过的备份等于没有）

## 10. 高可用简述

单机 compose 的瓶颈是 Postgres/Redis 单点。要 HA：

1. Postgres/Redis 换托管或主从（改 `.env` 的 `DB_HOST`/`REDIS_HOST`）；
2. api/worker 横向扩（`docker compose up -d --scale worker=3`，注意 worker 无状态）；
3. 存储用 S3/OSS（`STORAGE_TYPE` + 插件配置），别用本地卷；
4. 前置 SLB + 多节点，每节点跑一套 compose 指向同一套外部中间件。

---

下一篇：[08 · 典型用例](08-use-cases.md)，五个能直接抄的落地场景。
