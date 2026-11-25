# 01 · 入门与环境：在 WSL2 里跑起 Dify

> 目标：一小时内，你在自己机器上拥有一个完整的 Dify（连接本地 Ollama 模型，零 API 费用）。

## 1. Dify 是什么

Dify 是一个开源的 **LLM 应用开发平台**：把「接模型、写 Prompt、管知识库、编排流程、发布 API、看日志」这些活打包成一个带 Web 控制台的系统。

💡 **Java 视角**：如果把你平时搭一套 AI 应用的活翻译成 Java 技术栈——

| 你要做的事 | 传统 Java 做法 | Dify 做法 |
|---|---|---|
| 接入 OpenAI/本地模型 | 自己封装 SDK、处理重试和流式 | 模型供应商里填个 URL/Key |
| 管理系统提示词 | 硬编码或放配置中心，改一次发一次版 | 控制台里改，即时生效 |
| 文档问答（RAG） | 接 ES/向量库 + 自己写分段、检索、拼 Prompt | 上传文档，勾选几下 |
| 多步 AI 流程 | 写一堆 if/else + 异步编排 | 画流程图（Workflow） |
| 给前端提供 AI 接口 | 自己写 Controller + SSE | 应用发布即 API |
| 看每次调用的 token 用量 | 自己埋点 | 内置日志和统计 |

一句话：**Dify ≈ AI 应用的 Spring Boot + Admin 后台**。你的 Java 服务通过 HTTP API 调用 Dify，Prompt 和流程的迭代不再需要改 Java 代码发版。

## 2. 架构概览（Docker Compose 部署）

`docker compose up -d` 会拉起这些容器（1.17.1）：

| 类别 | 容器 | 职责 |
|---|---|---|
| 核心 | `api` / `api_websocket` | REST API 与 WebSocket |
| 核心 | `worker` / `worker_beat` | Celery 异步任务（文档索引、定时补偿） |
| 核心 | `web` | 控制台前端（Next.js） |
| 核心 | `plugin_daemon` | 模型/工具插件运行时 |
| 核心 | `agent_backend` + `local_sandbox` | Dify Agent 沙箱运行时 |
| 中间件 | `db_postgres` / `redis` | 业务数据库 + 缓存/队列 |
| 中间件 | `weaviate` | 向量数据库（默认） |
| 接入 | `nginx` | 统一入口（80/443） |
| 安全 | `ssrf_proxy` / `agent_ssrf_proxy` | 出站请求过滤（防 SSRF） |
| 代码执行 | `sandbox` | Workflow 代码节点的隔离执行环境 |

> 注意：1.17.x 的 compose 比老教程里「8 个容器」的版本多了 `api_websocket`、`worker_beat`、`plugin_daemon`、`agent_backend` 等，**别因为不认识就删**。

## 3. 环境准备：WSL2 + Docker

Windows 终端（PowerShell）执行：

```powershell
# 安装 WSL2 + Ubuntu（已安装则跳过）
wsl --install -d Ubuntu-22.04
```

进入 WSL2 的 Ubuntu，安装 Docker Engine（推荐在 WSL 内直接装，不依赖 Docker Desktop）：

```bash
# 在 WSL2 Ubuntu 内执行
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
# 退出 WSL 重新登录，然后验证：
docker --version        # 需要 19.03+
docker compose version  # 需要 v2.24.0+
```

> 也可以装 Docker Desktop for Windows（设置里勾选 WSL2 后端），效果等同。区别见第 6 节 Ollama 地址。

## 4. 一键部署 Dify

把本教程 `scripts/deploy-wsl2.sh` 拷到 WSL2 里执行（或照着脚本里的命令手动做）：

```bash
bash deploy-wsl2.sh
```

脚本做了这些事（也可手动执行）：

```bash
# 1) 克隆 1.17.1 发布 tag（不要 clone main 分支）
cd ~
git clone --branch "$(curl -s https://api.github.com/repos/langgenius/dify/releases/latest | jq -r .tag_name)" \
    https://github.com/langgenius/dify.git
cd dify/docker

# 2) 生成 .env：脚本会把 DB/REDIS 密码、SECRET_KEY、INIT_PASSWORD 换成随机值
cp .env.example .env

# 3) 关键：让容器能通过 host.docker.internal 访问 WSL 宿主机上的 Ollama
#    （原生 Linux Docker 默认不解析这个域名，Docker Desktop 才自动解析）
cat > docker-compose.override.yaml <<'EOF'
services:
  api:
    extra_hosts:
      - "host.docker.internal:host-gateway"
  api_websocket:
    extra_hosts:
      - "host.docker.internal:host-gateway"
  worker:
    extra_hosts:
      - "host.docker.internal:host-gateway"
  worker_beat:
    extra_hosts:
      - "host.docker.internal:host-gateway"
EOF

# 4) 启动（首次会拉镜像，耐心等）
docker compose up -d

# 5) 验证
docker compose ps
```

预期结果：所有容器 `Up` 或 `healthy`；`init_permissions` 显示 `Exited (0)` 是**正常的**（它是一次性权限初始化任务）。

然后打开浏览器访问 **http://localhost/install**，创建管理员账号。

> 国内拉镜像慢的话，给 Docker 配镜像加速器（`/etc/docker/daemon.json`），或先把镜像 `docker pull` 下来再启动。

## 5. 装 Ollama 并拉模型

```bash
# 在 WSL2 Ubuntu 内执行（scripts/ollama-setup.sh 有完整版）
curl -fsSL https://ollama.com/install.sh | sh

# 让 Ollama 监听所有网卡（否则 Dify 容器访问不到它）
sudo systemctl edit ollama.service
# 在 [Service] 下加一行：
#   Environment="OLLAMA_HOST=0.0.0.0"
sudo systemctl daemon-reload && sudo systemctl restart ollama

# 拉模型：一个聊天 + 一个向量（embedding）
ollama pull qwen3:4b
ollama pull bge-m3

ollama list  # 确认
```

- `qwen3:4b`：聊天模型，中文不错，CPU 上 5–10 tok/s，够用；
- `bge-m3`：中文向量模型，知识库检索靠它。
- 内存 ≥16 GiB 可换 `qwen3:8b`；纯体验可降级 `qwen3:1.7b`。

> ⚠️ 安全提醒：`OLLAMA_HOST=0.0.0.0` 会把 Ollama 暴露到局域网。仅在内网/可信网络使用，公网服务器务必加防火墙。

## 6. 在 Dify 中添加 Ollama 模型供应商

控制台 → 右上角头像 → **设置 → 模型供应商 → Ollama → 添加模型**，加两个：

| 模型类型 | 模型名称 | Base URL | 其他 |
|---|---|---|---|
| LLM（聊天） | `qwen3:4b` | `http://host.docker.internal:11434` | 上下文 32768，最大输出 4096 |
| Text Embedding | `bge-m3` | `http://host.docker.internal:11434` | 默认即可 |

- 模型名称必须和 `ollama list` 输出**完全一致**；
- 保存时 Dify 会测试连通性，绿勾才算成功；
- 再把 **默认模型**（设置 → 模型供应商 → 右上角「默认模型」）里的系统推理模型设为 `qwen3:4b`，Embedding 设为 `bge-m3`，省得每个应用都选一遍。

**地址怎么填？**

| Ollama 跑在哪 | Dify 跑在哪 | Base URL |
|---|---|---|
| WSL2 宿主机 | WSL2 内 Docker（本教程） | `http://host.docker.internal:11434`（需第 4 步的 override） |
| Windows 宿主机 | Docker Desktop | `http://host.docker.internal:11434`（自动解析） |
| 任意机器 | 任意机器 | `http://<该机器IP>:11434`（且 OLLAMA_HOST=0.0.0.0） |

> `localhost` 永远不行：容器里的 localhost 是容器自己。

## 7. 验证清单

```bash
# ① 容器状态
docker compose ps

# ② 控制台可打开
curl -s -o /dev/null -w '%{http_code}\n' http://localhost/install   # 期望 200

# ③ Ollama 可被容器访问（在 WSL 里执行）
curl -s http://host.docker.internal:11434/api/tags | head -c 200   # 应看到 qwen3:4b、bge-m3

# ④ API 连通（把 app-xxxx 换成你在 Dify 控制台创建的应用 API Key）
curl -s http://localhost/v1/info -H "Authorization: Bearer app-xxxx"
# 期望：{"name":"...","mode":"chat",...}
```

## 8. 常见启动问题

| 现象 | 原因 / 解决 |
|---|---|
| nginx 起不来 | 80 端口被占：`sudo lsof -i :80`，或改 `.env` 的 `EXPOSE_NGINX_PORT=8080` |
| 镜像拉取失败/超时 | 配 Docker 镜像加速器；或单独 `docker pull langgenius/dify-api:1.17.1` 预热 |
| 容器反复重启 | `docker compose logs -f api --tail=100` 看日志；内存不足最常见（≥4 GiB） |
| 添加 Ollama 模型失败 | 90% 是地址或 `OLLAMA_HOST`：确认容器内 `curl http://host.docker.internal:11434` 通 |
| 想换向量库（省内存） | `.env` 里 `VECTOR_STORE=pgvector`（用 Postgres 的 pgvector 扩展，比 Weaviate 轻），**首次部署前就决定**，之后换要重建索引 |
| 忘记管理员密码 | 停止 Dify，删 `docker/volumes` 里的 db 数据重新来（会丢所有数据，慎用） |

---

下一步：[02 · 核心概念](02-core-concepts.md)，把 Dify 的零件和 Java 世界对上号。
