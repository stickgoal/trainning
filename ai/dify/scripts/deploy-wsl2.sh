#!/usr/bin/env bash
# ============================================================
# Dify 1.17.1 一键部署脚本（在 WSL2 Ubuntu 内执行）
# 用法: bash deploy-wsl2.sh
# 环境变量: DIFY_HOME（默认 ~/dify） DIFY_VERSION（默认 1.17.1）
# ============================================================
set -euo pipefail

DIFY_HOME="${DIFY_HOME:-$HOME/dify}"
DIFY_VERSION="${DIFY_VERSION:-1.17.1}"

log()  { echo -e "\n\033[1;32m==> $*\033[0m"; }
warn() { echo -e "\033[1;33m[警告] $*\033[0m"; }
die()  { echo -e "\033[1;31m[错误] $*\033[0m" >&2; exit 1; }

# ---------- 0. 依赖检查 ----------
log "检查依赖"
for cmd in git curl jq docker openssl; do
  command -v "$cmd" >/dev/null 2>&1 || die "缺少命令: $cmd（请先安装）"
done
docker compose version >/dev/null 2>&1 || die "Docker Compose 不可用（需要 v2.24.0+）"
docker info >/dev/null 2>&1 || die "Docker 守护进程未启动，或当前用户不在 docker 组（执行 sudo usermod -aG docker \$USER 后重新登录 WSL）"

# ---------- 1. 获取源码 ----------
log "获取 Dify 源码（版本 $DIFY_VERSION）"
if [ -d "$DIFY_HOME/.git" ]; then
  warn "$DIFY_HOME 已存在，跳过克隆（要重建请先备份并删除该目录）"
else
  TAG="$(curl -s --max-time 10 https://api.github.com/repos/langgenius/dify/releases/latest | jq -r .tag_name)"
  if [ -z "$TAG" ] || [ "$TAG" = "null" ]; then
    warn "GitHub API 取最新版本失败，回退到 v$DIFY_VERSION"
    TAG="v$DIFY_VERSION"
  fi
  git clone --branch "$TAG" --depth 1 https://github.com/langgenius/dify.git "$DIFY_HOME"
fi
cd "$DIFY_HOME/docker"

# ---------- 2. 生成 .env（密钥随机化） ----------
log "生成 .env"
if [ -f .env ]; then
  cp .env ".env.backup.$(date +%Y%m%d%H%M%S)"
  warn ".env 已存在，已备份，沿用旧配置"
else
  cp .env.example .env
  DB_PW="$(openssl rand -base64 24 | tr -d '/+=' | head -c 24)"
  REDIS_PW="$(openssl rand -base64 24 | tr -d '/+=' | head -c 24)"
  SECRET="$(openssl rand -base64 42)"
  INIT_PW="$(openssl rand -base64 12 | tr -d '/+=' | head -c 12)"
  PLUGIN_KEY="$(openssl rand -base64 32 | tr -d '/+=' | head -c 32)"
  sed -i "s|^SECRET_KEY=.*|SECRET_KEY=$SECRET|" .env
  sed -i "s|^INIT_PASSWORD=.*|INIT_PASSWORD=$INIT_PW|" .env
  sed -i "s|^DB_PASSWORD=.*|DB_PASSWORD=$DB_PW|" .env
  sed -i "s|^REDIS_PASSWORD=.*|REDIS_PASSWORD=$REDIS_PW|" .env
  sed -i "s|^PLUGIN_DAEMON_KEY=.*|PLUGIN_DAEMON_KEY=$PLUGIN_KEY|" .env
  echo "$INIT_PW" > "$DIFY_HOME/INIT_PASSWORD.txt"
  echo "  已随机化: SECRET_KEY / INIT_PASSWORD / DB_PASSWORD / REDIS_PASSWORD / PLUGIN_DAEMON_KEY"
fi

# ---------- 3. override：让容器访问宿主机 Ollama ----------
log "写入 docker-compose.override.yaml（host.docker.internal）"
cat > docker-compose.override.yaml <<'EOF'
# 由 deploy-wsl2.sh 生成。
# 原生 Linux Docker 默认不解析 host.docker.internal，这里显式映射到网关，
# 使 Dify 容器可以访问 WSL 宿主机上的 Ollama（http://host.docker.internal:11434）。
# 注意：Docker Desktop 环境下此文件可省略（已自动解析）。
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

# ---------- 4. 启动 ----------
log "启动 Dify（首次拉镜像约 10-30 分钟，取决于网速）"
docker compose up -d

# ---------- 5. 健康检查 ----------
log "等待控制台就绪（最多 150 秒）"
code="000"
for _ in $(seq 1 30); do
  code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 3 http://localhost/install || true)"
  [ "$code" = "200" ] && break
  sleep 5
done

if [ "$code" = "200" ]; then
  log "部署完成"
  echo "  控制台:     http://localhost/install"
  if [ -f "$DIFY_HOME/INIT_PASSWORD.txt" ]; then
    echo "  初始化密码: $(cat "$DIFY_HOME/INIT_PASSWORD.txt")（同时存于 $DIFY_HOME/INIT_PASSWORD.txt）"
  fi
  echo "  API Base:   http://localhost/v1"
  echo
  echo "  下一步:"
  echo "    1) bash ollama-setup.sh         安装 Ollama + 拉取模型"
  echo "    2) 按 docs/01 第 6 节在 Dify 里添加 Ollama 模型供应商"
  echo "    3) bash health-check.sh         全面体检"
else
  die "控制台未就绪（HTTP $code）。排查: docker compose logs -f --tail=200 nginx api"
fi
