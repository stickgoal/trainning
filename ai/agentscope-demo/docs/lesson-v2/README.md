### AgentScope 实战：做一个会查公告、会评估、会写简报的投标助理

你要做的是一个**政府采购投标助理**：登录后对它说「帮我看看最近有没有适合我们的项目」，它会自己去查公告、对照公司资质打分、问你要不要提交投标意向，最后在工作区里存一份四段式简报。

用的是 **AgentScope 2.0.4（Java）+ Spring Boot 3.5.3**，全程从空目录开始。

**为什么做这个题目**：投标专员每天得刷几十个公告，逐个对照自家资质、算预算、盯截止日期，一个项目看漏了就是几十万的损失。这活儿重复、繁琐、又不敢出错——正好是让 Agent 搭把手、人来拍板的典型场景。

#### 一、怎么学这套教程

九个里程碑，按顺序做，**每篇结束时都有一个你能亲眼看到的结果**：

| 顺序 | 文档 | 做完你能看到 |
|---|---|---|
| 1 | `01-跑起来.md` | 登录页能登录，聊天页能打开 |
| 2 | `02-给Agent装上工具.md` | 编译通过，Agent 的六件"兵器"备齐 |
| 3 | `03-让Agent开口说话.md` | 流式回复，能看到它一步步调工具 |
| 4 | `04-给Agent立规矩.md` | 它知道今天几号；提交投标前会停下来问你 |
| 5 | `05-能扛大活Harness.md` | 一份真实简报写进 `reports/` 目录 |
| 6 | `06-接入MCP.md` | 投标记录搬进独立服务，Agent 通过 MCP 调用它；提交投标照样弹确认 |
| 7 | `07-概念与选型速查.md` | 回头补理论：Agent / Chat / RAG / MCP 怎么分 |
| 8 | `08-上线与扩展.md` | 分布式部署、RAG、中断任务怎么加 |
| 收尾 | `附录-文件清单与验收.md` | 逐项打勾，确认一个文件都没漏 |

**学习原则只有一条：底座照抄，核心手写，重点弄懂。**

- **照抄**：登录注册、JWT、前端页面、数据库脚本、工作区模板。这些是 Spring Boot 的常规功夫，知道流程就够，别在这儿耗时间。一条命令铺好。
- **手写并弄懂**：所有跟 Agent 有关的代码——工具、装配、流式接口、权限。教程会用「**加粗**」标出每段代码里真正要带走的那个点，其余扫一眼即可。

#### 二、开工前的准备

| 要装的东西 | 版本 | 检查 |
|---|---|---|
| JDK | 17 | `java -version` |
| Maven | 3.9+ | `mvn -v` |
| MySQL | 8.0+ | `mysql --version` |
| 一个 OpenAI 兼容的大模型 Key | — | 见下 |

模型二选一，在 `03` 里只改一个方法：

- **Agnes**（参考工程默认）：设环境变量 `AGNES_API_KEY`
- **DeepSeek**：设环境变量 `DEEPSEEK_API_KEY`，`baseUrl` 用 `https://api.deepseek.com`

没有 MySQL 就用 Docker 起一个：

```bash
docker run -d --name lesson-mysql -e MYSQL_ROOT_PASSWORD=root -p 3306:3306 mysql:8.0
```

全程用系统 `mvn`，**不要用 `./mvnw`**。

#### 三、铺底座（现在就可以做）

把 `docs/lesson-v2/` 整个目录放进你的空工程根目录，然后：

```bash
# 1) 建目录骨架
mkdir -p src/main/java/me/maiz/prepare/agentscopedemo/{agent/tools,common,config,controller,domain,dto,mapper}
mkdir -p src/main/resources

# 2) 一条命令铺好所有"照抄"的文件（登录、前端、数据、工作区、技能）
cp -r docs/lesson-v2/materials/src-overlay/. src/

# 3) 建库导数据（默认账号 admin / admin123）
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS agentscope_demo DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_unicode_ci;"
mysql -u root -p agentscope_demo < src/main/resources/db/schema.sql
```

PowerShell 用户把第 2 步换成：

```powershell
Copy-Item -Recurse -Force docs/lesson-v2/materials/src-overlay/* src/
```

铺完 `src/` 下应该有 28 个文件。剩下的 18 个，是你在 `01`～`03` 里亲手写的。`06` 篇还会在主工程旁边新建一个 `bidding-service/` 目录（9 个文件，全部手写）。

> `schema.sql` 里有 `DROP TABLE IF EXISTS`，**只手动导这一次**。所以 `application.yml` 里必须写 `spring.sql.init.mode: never`，否则每次重启都会把你注册的用户冲掉。

#### 四、怎么算学会了

不看参考工程，自己能把这七件事做出来就算过关：

1. `mvn -DskipTests compile` 通过，服务能起。
2. 不带 token 访问 `/chat` 返回 401，登录后放行。
3. 问「最近有哪些招标公告」，它真的去调 `fetch_BiddingNotice_list`，而不是编。
4. 说「提交投标意向」，它停下来等你点确认；点拒绝，它就不提交。
5. 换个账号登录，看不到上一个账号的会话；重启服务，会话还在。
6. Harness 模式下让它出简报，`reports/` 里多一份带「结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作」的文件。
7. 先起 `bidding-service`、再起主工程，两个都正常启动；问「本周投了哪些标」，它调的是另一个服务里的 `query_weekly_bid_records`。

逐条命令和预期输出在 `附录-文件清单与验收.md`。

#### 五、卡住了怎么办

先看报错属于哪一类，附录里有「报错 → 原因 → 怎么办」对照表。三个最常见的：

- 启动就报 `Resource not found: skills` → 第 2 步底座没铺全，`src/main/resources/skills/` 是空的。
- `Communications link failure` → MySQL 没起，或 `application.yml` 里库名密码不对。
- 问什么都答「我没有这个能力」→ 模型 Key 没设对，或工具没注册进 `Toolkit`。
- 启动报 `Client failed to initialize` → `06` 篇的 `bidding-service` 没先启动。启动顺序是硬约束：先起它，再起主工程。
