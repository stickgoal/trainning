#!/usr/bin/env bash
# ============================================================
# 在 WSL2 Ubuntu 内安装 Ollama 并拉取 Dify 所需模型
# 用法: bash ollama-setup.sh
# 环境变量: CHAT_MODEL（默认 qwen3:4b） EMBED_MODEL（默认 bge-m3）
# ============================================================
set -euo pipefail

CHAT_MODEL="${CHAT_MODEL:-qwen3:4b}"
EMBED_MODEL="${EMBED_MODEL:-bge-m3}"

log() { echo -e "\n\033[1;32m==> $*\033[0m"; }

# ---------- 1. 安装 Ollama ----------
log "安装 Ollama"
if command -v ollama >/dev/null 2>&1; then
  echo "已安装: $(ollama --version 2>/dev/null || echo '版本未知')"
else
  curl -fsSL https://ollama.com/install.sh | sh
fi

# ---------- 2. 监听所有网卡（容器才能访问） ----------
log "配置 OLLAMA_HOST=0.0.0.0"
if command -v systemctl >/dev/null 2>&1 && systemctl list-units --full -all 2>/dev/null | grep -q ollama.service; then
  sudo mkdir -p /etc/systemd/system/ollama.service.d
  sudo tee /etc/systemd/system/ollama.service.d/override.conf >/dev/null <<'EOF'
[Service]
Environment="OLLAMA_HOST=0.0.0.0"
EOF
  sudo systemctl daemon-reload
  sudo systemctl restart ollama
  echo "已通过 systemd 配置并重启"
else
  warn "未检测到 systemd 托管的 ollama.service（WSL 未启用 systemd？）"
  warn "请手动执行: OLLAMA_HOST=0.0.0.0 ollama serve &"
  warn "注意: 0.0.0.0 会把 Ollama 暴露到局域网，仅在内网/可信网络使用"
fi

# ---------- 3. 拉模型 ----------
log "拉取模型: $CHAT_MODEL / $EMBED_MODEL"
ollama pull "$CHAT_MODEL"
ollama pull "$EMBED_MODEL"

log "当前模型:"
ollama list

echo
echo "下一步（Dify 控制台）:"
echo "  设置 → 模型供应商 → Ollama → 添加模型"
echo "    · LLM:            $CHAT_MODEL    Base URL: http://host.docker.internal:11434"
echo "    · Text Embedding: $EMBED_MODEL   Base URL: http://host.docker.internal:11434"
echo "  详见 docs/01-getting-started.md 第 6 节"
