# Dify 实战教程：从入门到生产级（Java 开发者版）

面向**初级 Java 开发**的 Dify 完整教程：用 Java 开发者熟悉的概念类比 LLM 应用开发，所有配置和代码均可直接复制运行。

| 项目 | 版本 / 说明 |
|---|---|
| Dify | 1.17.1（2026-09-10 发布，社区版最新稳定版） |
| 示例项目 | Spring Boot 3.5.15 + Java 17 + Maven |
| 模型 | Ollama 本地推理（qwen3:4b 聊天 + bge-m3 向量），零 API 费用 |
| 部署 | WSL2 Ubuntu + Docker Compose |

## 目录结构

```
dify/
├── README.md                     ← 本文件（总览 + 学习路线）
├── docs/                         ← 教程正文（8 章）
│   ├── 01-getting-started.md     WSL2 + Docker 部署 Dify、接入 Ollama
│   ├── 02-core-concepts.md       核心概念（用 Java 类比讲清）
│   ├── 03-first-app.md           第一个应用：Java 学习导师（聊天应用）
│   ├── 04-knowledge-rag.md       知识库与 RAG（文档问答）
│   ├── 05-workflow-agent.md      Workflow 编排与 Agent
│   ├── 06-java-integration.md    Java 集成 + 示例项目详解
│   ├── 07-production.md          生产级部署（安全/备份/升级/监控）
│   └── 08-use-cases.md           5 个典型用例（可直接抄配置）
├── dify-java-demo/               ← 完整配套示例项目（Spring Boot）
│   ├── pom.xml
│   ├── README.md                 项目自己的说明（结构/API/测试）
│   └── src/                      Dify 客户端 + SSE 流式 + 演示页面
├── dify-apps/                    ← 可导入的 Dify 应用 DSL（应用即配置）
│   ├── java-mentor-chat.yml      聊天应用（Java 学习导师）
│   ├── code-review-workflow.yml  工作流应用（代码审查）
│   └── README.md                 导入步骤 + 导入后检查清单
└── scripts/                      ← WSL2 一键部署脚本
    ├── deploy-wsl2.sh            部署 Dify（WSL2 Ubuntu 内执行）
    ├── ollama-setup.sh           安装 Ollama + 拉取模型
    └── health-check.sh           部署后健康检查
```

## 学习路线（建议 3 天）

| 天 | 章节 | 产出 |
|---|---|---|
| Day 1 上午 | 01 + 02 | 本地跑起 Dify，理解核心概念 |
| Day 1 下午 | 03 + 04 | 做出「Java 学习导师」聊天应用 + 知识库问答 |
| Day 2 | 05 + 06 | 掌握 Workflow/Agent，跑通 Java 示例项目 |
| Day 3 | 07 + 08 | 生产级部署要点 + 5 个用例落地 |

## 5 分钟快速开始

```bash
# 1. 进入 WSL2 Ubuntu，安装 Docker（已装则跳过）
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER   # 重新登录 WSL 后生效

# 2. 一键部署 Dify 1.17.1（脚本自动处理 .env、密钥、host.docker.internal）
bash scripts/deploy-wsl2.sh

# 3. 安装 Ollama 并拉取模型（聊天 + 向量）
bash scripts/ollama-setup.sh

# 4. 打开 http://localhost/install 创建管理员账号
#    然后在 设置 → 模型供应商 → Ollama 中添加模型（见 docs/01 第 7 节）

# 5. 跑 Java 示例项目（另开一个终端，Windows 侧即可）
cd dify-java-demo
export DIFY_BASE_URL=http://localhost/v1
export DIFY_APP_API_KEY=app-xxxxx        # Dify 控制台 → 应用 → 访问 API 创建
mvn spring-boot:run
# 浏览器打开 http://localhost:8080/ 体验流式聊天
```

## 环境要求

| 项 | 最低 | 说明 |
|---|---|---|
| CPU / 内存 | 2 核 / 4 GiB | Dify 官方最低要求；本机跑 Ollama 建议 8 GiB+ |
| WSL2 | Ubuntu 22.04+ | `wsl --install -d Ubuntu-22.04` |
| Docker | 19.03+ | Compose 2.24.0+ |
| Java（示例项目） | JDK 17 | Maven 3.9+ |

## 本教程的验证状态（诚实声明）

| 内容 | 验证方式 |
|---|---|
| Java 示例项目 | ✅ 本机实测：`mvn test` 26 个用例全部通过（含 SSE 流式解析、会话记忆、错误处理） |
| Dify 部署命令 / compose 结构 / .env 变量 | ✅ 对照 Dify 1.17.1 官方 docker-compose.yaml、.env.example 与官方文档逐一核对 |
| Dify API 契约（请求/响应/SSE 事件） | ✅ 对照 Dify 官方 API 文档（2026-09/10 更新版） |
| DSL 文件 | ⚠️ 按 1.17.x 导出格式编写；导入后如提示模型/知识库缺失，按 dify-apps/README.md 的检查清单 1 分钟修复 |
| 容器实际启动 | ⚠️ 编写环境无 Docker 守护进程，需你在 WSL2 中执行 scripts/deploy-wsl2.sh（脚本含健康检查，失败会给出提示） |

## 常用入口

- Dify 控制台：http://localhost（WSL2 内部署时，Windows 浏览器直接访问）
- Dify API Base：http://localhost/v1
- 示例项目：http://localhost:8080/（聊天演示页）、/actuator/health（健康检查）
