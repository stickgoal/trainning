# 04 · 知识库与 RAG：让模型引用你的文档

> 目标：建一个「Java 面试题库」知识库，灌入文档，验证检索效果，并挂到聊天应用上。预计 40 分钟。

## 1. 创建知识库

控制台 → **知识库 → 创建知识库**：

| 配置项 | 值 | 说明 |
|---|---|---|
| 名称 | `Java 面试题库` | |
| 索引方式 | 高质量（High Quality） | 走 embedding 向量检索；「经济」模式用关键词，不推荐 |
| Embedding 模型 | `bge-m3`（Ollama） | **建库后不可更换**，选错只能重建 |
| 检索设置 | 向量检索，top_k=4，不开阈值 | 先跑通再调 |

> ⚠️ 同一个知识库下所有文档共用同一个 Embedding 模型。换模型 = 全量重建，所以第一次就选对。

## 2. 准备并上传文档

新建一个文件 `java-basic.md`（下面这份可直接用，也可以换成你自己的文档）：

```markdown
# Java 基础面试题

## JVM、JDK、JRE 的区别
JDK 是 Java 开发工具包，包含 JRE 和编译器 javac 等工具；JRE 是运行时环境，包含 JVM 和核心类库；JVM 是执行字节码的虚拟机。写代码需要 JDK，跑代码只需要 JRE。

## == 和 equals 的区别
== 比较基本类型比值、引用类型比地址；equals 默认（Object 实现）也是比地址，但可以被重写。String、Integer 等重写了 equals 按内容比较。重写 equals 必须同时重写 hashCode。

## HashMap 和 ConcurrentHashMap 的区别
HashMap 非线程安全，多线程 put 可能死循环（JDK7）或数据覆盖；ConcurrentHashMap 用分段锁/CAS+synchronized（JDK8）保证线程安全，并发读不加锁。单线程场景用 HashMap，并发场景用 ConcurrentHashMap。

## ArrayList 和 LinkedList 的区别
ArrayList 基于动态数组，随机访问 O(1)，尾部插入均摊 O(1)，中间插入 O(n)；LinkedList 基于双向链表，随机访问 O(n)，插入删除 O(1)（已知节点）。遍历多、随机访问多用 ArrayList，频繁头尾操作用 LinkedList。

## 什么是依赖注入
依赖注入（DI）是控制反转（IoC）的实现方式：对象不自己 new 依赖，而是由容器在运行时注入。好处是解耦、易测试。Spring 通过 @Autowired/@Resource 或构造器实现 DI。
```

上传：知识库 → **添加数据 → 上传文件** → 选 `java-basic.md` → 分段设置保持**自动**（默认 500 字/段，重叠 50 字）→ 保存并处理。

## 3. 分段与索引：发生了什么

上传后 Celery worker 异步处理，状态流转：

```
waiting → parsing → cleaning → splitting → indexing → completed
```

| 设置 | 建议 | 说明 |
|---|---|---|
| 分段模式 | 自动（通用） | Markdown/代码类文档可选「按标题分段」，语义更完整 |
| 分段长度 | 500 字 + 50 重叠 | 太长稀释语义，太短丢上下文 |
| 清洗 | 默认开 | 去空白、重复符号 |
| 索引方式 | 高质量 | 用 bge-m3 生成向量 |

💡 Java 视角：分段 ≈ 分页存储，embedding ≈ 建倒排/向量索引，检索 ≈ SQL 查询。这套流程 Dify 全自动，你只调参数。

## 4. 检索测试：先验证再上线

知识库 → **召回测试**（左侧菜单），输入「HashMap 线程安全吗」，看返回的片段和分数：

| 分数 | 含义 | 动作 |
|---|---|---|
| > 0.7 | 相关 | 可用 |
| 0.4–0.7 | 边缘 | 调 prompt 或分段 |
| < 0.4 | 不相关 | 换 embedding 模型/改分段/补文档 |

**调优手段**（按性价比排序）：

1. 换检索模式：`混合检索`（向量+全文）中文场景通常比纯向量稳；
2. 调 `top_k`：3→5，召回多了但噪声也多了；
3. 开 `score_threshold`（0.5 左右）：过滤低分片段，防模型胡扯；
4. 重写文档：删废话、加小标题——**文档质量比参数更影响效果**。

## 5. 挂到聊天应用

两种用法：

**用法 A：聊天应用挂知识库（推荐，最快）**

应用编排 → **上下文 → 添加** → 选 `Java 面试题库` → 检索模式选 `混合检索`，top_k=4。之后用户提问，Dify 自动检索并把命中片段拼进 Prompt。开启「引用溯源」后，回答会带引用角标，前端能从响应 `metadata.retriever_resources` 拿到来源（示例项目已展示）。

**用法 B：自己控制检索（Java 后端做 RAG）**

用知识库 Service API 先检索，把片段拼进自己的 Prompt 再发给应用——适合要做权限过滤、多库合并、自定义重排的场景。见下面第 6 节。

## 6. 用 API 操作知识库（curl 完整流程）

知识库接口用**独立的 Key**：控制台 → 知识库 → 右上角 **Service API → 创建 API Key**（可限定能访问哪些库）。

```bash
export KB_KEY="kb-xxxxxxxx"        # 知识库 Service API Key
export BASE="http://localhost/v1"

# ① 建库
curl -s $BASE/datasets -H "Authorization: Bearer $KB_KEY" \
  -H 'Content-Type: application/json' -d '{"name":"Java 面试题库"}'
# 记下返回的 id（dataset_id）

# ② 灌文档（文本文档，自动触发索引）
curl -s $BASE/datasets/{dataset_id}/document/create-by-text \
  -H "Authorization: Bearer $KB_KEY" -H 'Content-Type: application/json' \
  -d '{
    "name": "Java 基础.md",
    "text": "## HashMap\nHashMap 非线程安全……\n\n## ConcurrentHashMap\nJDK8 起用 CAS+synchronized……",
    "indexing_technique": "high_quality",
    "process_rule": {"mode": "automatic"}
  }'
# 返回 batch id；文档索引是异步的

# ③ 轮询索引状态，直到 completed
curl -s $BASE/datasets/{dataset_id}/documents/{batch}/indexing-status \
  -H "Authorization: Bearer $KB_KEY"

# ④ 检索测试
curl -s $BASE/datasets/{dataset_id}/retrieve \
  -H "Authorization: Bearer $KB_KEY" -H 'Content-Type: application/json' \
  -d '{
    "query": "HashMap 线程安全吗",
    "retrieval_model": {
      "search_method": "hybrid_search",
      "top_k": 4,
      "score_threshold_enabled": false
    }
  }'
```

Java 侧对应代码见示例项目 `DifyKnowledgeClient` + `KnowledgeService`（含「建库→灌文档→等索引→检索」全封装），测试见 `DifyKnowledgeClientTest`。

## 7. 质量 checklist

- [ ] 文档去掉页眉页脚、无意义表格、乱码——脏数据直接毁检索
- [ ] 每个文档有清晰标题层级（按标题分段更准）
- [ ] 一个知识库只放同一主题的文档（混库会互相干扰）
- [ ] 上线前用 10 个真实问题做召回测试，记录命中分数
- [ ] 回答必须带引用来源（`retriever_resources`），没引用=没检索到=模型在编

---

下一篇：[05 · Workflow 与 Agent](05-workflow-agent.md)，把多步 AI 流程画成图。
