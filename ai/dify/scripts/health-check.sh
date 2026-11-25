#!/usr/bin/env bash
# ============================================================
# Dify 部署健康检查（在 WSL2 Ubuntu 内执行）
# 用法: bash health-check.sh
# 环境变量: DIFY_HOME（默认 ~/dify） DIFY_APP_API_KEY（可选，验证应用 Key）
# ============================================================
set -uo pipefail

DIFY_HOME="${DIFY_HOME:-$HOME/dify}"
BASE="${DIFY_BASE_URL:-http://localhost/v1}"
KEY="${DIFY_APP_API_KEY:-}"

pass=0
fail=0
ok()  { echo "  [OK] $*"; pass=$((pass + 1)); }
bad() { echo "  [FAIL] $*"; fail=$((fail + 1)); }

# ---------- 1. 容器状态 ----------
echo "== 1. 容器状态 =="
if [ -d "$DIFY_HOME/docker" ]; then
  cd "$DIFY_HOME/docker"
  docker compose ps --format 'table {{.Service}}\t{{.State}}\t{{.Status}}' 2>/dev/null \
    || docker compose ps 2>/dev/null \
    || bad "docker compose ps 失败（Docker 没启动？）"
else
  bad "找不到 $DIFY_HOME/docker（DIFY_HOME 设对了吗）"
  exit 1
fi

# ---------- 2. 控制台 ----------
echo "== 2. 控制台 =="
code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 http://localhost/install || true)"
[ "$code" = "200" ] && ok "/install 返回 200" || bad "/install 返回 $code"

# ---------- 3. Ollama 可达性 ----------
echo "== 3. Ollama（宿主机 11434） =="
if curl -s --max-time 3 http://host.docker.internal:11434/api/tags 2>/dev/null | grep -q '"name"'; then
  ok "host.docker.internal:11434 可达"
  curl -s --max-time 3 http://host.docker.internal:11434/api/tags 2>/dev/null \
    | grep -o '"name":"[^"]*"' | sed 's/"name":"/      模型: /;s/"$//'
else
  bad "Ollama 不可达（执行 bash ollama-setup.sh；确认 OLLAMA_HOST=0.0.0.0）"
fi

# ---------- 4. Dify API ----------
echo "== 4. Dify API =="
if [ -n "$KEY" ]; then
  info="$(curl -s --max-time 5 "$BASE/info" -H "Authorization: Bearer $KEY" || true)"
  if echo "$info" | grep -q '"name"'; then
    name="$(echo "$info" | grep -o '"name":"[^"]*"' | head -1 | sed 's/"name":"//;s/"$//')"
    mode="$(echo "$info" | grep -o '"mode":"[^"]*"' | head -1 | sed 's/"mode":"//;s/"$//')"
    ok "API Key 有效: 应用=$name 模式=$mode"
  else
    bad "API 调用失败: $info"
  fi
else
  echo "  [SKIP] 未设置 DIFY_APP_API_KEY，跳过（export DIFY_APP_API_KEY=app-xxxx 后重跑）"
fi

echo
echo "结果: $pass 项通过, $fail 项失败"
[ "$fail" -eq 0 ]
