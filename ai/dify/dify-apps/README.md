# dify-apps：可导入的 Dify 应用 DSL

这里放两个「应用即配置」的 DSL 文件，在 Dify 控制台一键导入即可得到对应应用。

| 文件 | 类型 | 对应文档 |
|---|---|---|
| `java-mentor-chat.yml` | 聊天应用（chat） | docs/03 手搓版 |
| `code-review-workflow.yml` | 工作流（workflow） | docs/05 实战一 |

## 导入步骤

1. Dify 控制台 → 首页 → **创建应用 → 导入 DSL**（或「从 DSL 导入」）；
2. 粘贴文件全文（或上传文件）→ 确认；
3. **导入后检查清单**（按清单过一遍，约 1 分钟）：

| 检查项 | 操作 |
|---|---|
| 模型是否有效 | 打开编排页，看模型是否还是 `qwen3:4b`；如果提示模型不存在，说明你的 Ollama 供应商没配好（docs/01 第 6 节）或模型名不同，重新选一个 |
| 提示词完整 | 抽查系统提示词是否完整（本 DSL 与文档中给出的一致） |
| 变量名 | 工作流「开始」节点的 `code_diff` 变量应保持原名——API 调用靠它传参 |
| 发布 | 右上角「发布」，然后到「访问 API」创建 Key |

4. 验证：

```bash
# 聊天应用
curl -s http://localhost/v1/info -H "Authorization: Bearer app-xxxx"

# 工作流
curl -s http://localhost/v1/workflows/run \
  -H "Authorization: Bearer app-xxxx" -H 'Content-Type: application/json' \
  -d '{"inputs":{"code_diff":"+ public User get(Long id){ return repo.findById(id).get(); }"},"response_mode":"blocking","user":"test"}'
```

## 导出自己的 DSL

应用做好后：控制台 → 应用列表 → 右上角「导出」→ 下载 YAML。把下载的 DSL 提交进 Git，
就得到了「应用配置的版本管理」——改 Prompt 也能 review、diff、回滚。

## 说明

- DSL 按 Dify 1.17.x 的导出格式编写；不同小版本的 DSL  schema 可能有细微差异，
  导入报错时以控制台提示为准，通常是「重新选择模型」一类的一键修复。
- 聊天 DSL 里的模型供应商写的是 `ollama` + `qwen3:4b`；用云模型（DeepSeek/通义等）
  就在导入后把模型换成对应供应商的模型，Prompt 不用动。
