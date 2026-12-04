### 附录 A：完整源文件清单（复现勾检表）

> 用途：**只拿教案 + `materials/` 从空目录复现工程时，逐项勾选**。每一个文件要么在正文给了全文，要么在 `materials/` 有可复制的副本。
>
> 用法：先按 `README.md` §六 一次性复制素材，再按 `03` → `03B` → `03C` → `03D` → `04` 的顺序手写正文文件，最后用本表核对。

#### 一、总览

| 分类 | 文件数 | 来源 |
|---|---|---|
| 根目录配置 | 2 | 正文全文 |
| `src/main/java` 主代码 | 31 | 30 篇正文全文 + 1 份素材 |
| `src/test/java` | 1 | 正文全文（可选） |
| `src/main/resources` 配置 | 2 | 正文全文 |
| `src/main/resources/db` | 1 | 素材 |
| `src/main/resources/static` | 4 | 素材 |
| `src/main/resources/workspace` | 5 | 正文全文 + 素材副本 |
| `src/main/resources/skills` | 2 | 1 篇正文全文 + 2 份素材 |
| **合计** | **48** | 46 个 `src` 文件 + 2 个根目录文件 |

> 两个数字不矛盾：`find src -type f | wc -l` 得到 **46**（只数 `src` 下），加上根目录的 `pom.xml`、`.gitignore` 才是本表合计 **48**。附录 B 的验收表用 46，指的就是 `src` 下那部分。

> 参考工程另有 `readme.md`、`HELP.md`、`mvnw`、`mvnw.cmd`、`.mvn/wrapper/maven-wrapper.properties`、`.gitattributes`——**这些不属于复现范围**：教案一律用系统 `mvn`，不需要 wrapper；README 由 `docs/lesson/README.md` 代替。

#### 二、根目录

| # | 路径 | 全文位置 | 勾选 |
|---|---|---|---|
| 1 | `pom.xml` | `03-ReActAgent基本使用.md` §三.1 文件 1 | ☐ |
| 2 | `.gitignore` | `03-ReActAgent基本使用.md` §三.1 文件 4 | ☐ |

#### 三、src/main/java（31 个）

| # | 路径 | 全文位置 | 勾选 |
|---|---|---|---|
| 1 | `AgentscopeDemoApplication.java` | `03` §三.1 文件 2 | ☐ |
| 2 | `agent/AgentFactory.java` | `03C` §二.1 文件 8 | ☐ |
| 3 | `agent/tools/BiddingNoticeTools.java` | `03B` §二.1 文件 8 | ☐ |
| 4 | `agent/tools/CompanyProfileTools.java` | `03B` §二.1 文件 5 | ☐ |
| 5 | `agent/tools/ReportTools.java` | `03B` §二.1 文件 7 | ☐ |
| 6 | `agent/tools/SubmitBidTools.java` | `03B` §二.1 文件 6 | ☐ |
| 7 | `common/ReqUtil.java` | `03C` §二.1 文件 1 | ☐ |
| 8 | `config/AppConfig.java` | `03C` §二.1 文件 7 | ☐ |
| 9 | `config/SseDataFilter.java` | `03C` §二.1 文件 3 | ☐ |
| 10 | `config/WebConfig.java` | `03` §三.2 文件 12 | ☐ |
| 11 | `config/WorkspaceInitializer.java` | `03C` §二.1 文件 5 | ☐ |
| 12 | `controller/AuthController.java` | `03` §三.2 文件 13 | ☐ |
| 13 | `controller/ChatController.java` | `03C` §二.1 文件 9 | ☐ |
| 14 | `controller/ChatHistoryController.java` | `03C` §二.1 文件 6 | ☐ |
| 15 | `domain/BiddingNotice.java` | `03B` §二.1 文件 1 | ☐ |
| 16 | `domain/CompanyProfile.java` | `03B` §二.1 文件 2 | ☐ |
| 17 | `domain/SampleNotices.java` | **素材**：`materials/SampleNotices.java` | ☐ |
| 18 | `domain/SysUser.java` | `03` §三.2 文件 1 | ☐ |
| 19 | `dto/AuthResponse.java` | `03` §三.2 文件 5 | ☐ |
| 20 | `dto/BidEvaluationResult.java` | `03B` §二.1 文件 3 | ☐ |
| 21 | `dto/ChatResponse.java` | `03C` §二.1 文件 2 | ☐ |
| 22 | `dto/LoginRequest.java` | `03` §三.2 文件 3 | ☐ |
| 23 | `dto/RegisterRequest.java` | `03` §三.2 文件 4 | ☐ |
| 24 | `dto/UserInfo.java` | `03` §三.2 文件 6 | ☐ |
| 25 | `exception/AuthException.java` | `03` §三.2 文件 7 | ☐ |
| 26 | `exception/GlobalExceptionHandler.java` | `03` §三.2 文件 8 | ☐ |
| 27 | `interceptor/JwtInterceptor.java` | `03` §三.2 文件 11 | ☐ |
| 28 | `mapper/BiddingNoticeMapper.java` | `03B` §二.1 文件 4 | ☐ |
| 29 | `mapper/UserMapper.java` | `03` §三.2 文件 2 | ☐ |
| 30 | `security/JwtTokenProvider.java` | `03` §三.2 文件 9 | ☐ |
| 31 | `service/AuthService.java` | `03` §三.2 文件 10 | ☐ |

> 包名前缀统一为 `me.maiz.prepare.agentscopedemo`。表中路径均相对 `src/main/java/me/maiz/prepare/agentscopedemo/`。

测试文件单独列出（1 个，可选）：

| # | 路径 | 全文位置 | 勾选 |
|---|---|---|---|
| 1 | `src/test/java/me/maiz/prepare/agentscopedemo/AgentscopeDemoApplicationTests.java` | `03C` §二.1 文件 10（可选） | ☐ |

> 此表单独编号，与上表的 31 个主代码文件不连号。

#### 四、src/main/resources 配置与数据

| # | 路径 | 全文位置 / 素材 | 勾选 |
|---|---|---|---|
| 1 | `application.yml` | `03` §三.1 文件 3（**教案自建版本**） | ☐ |
| 2 | `logback-spring.xml` | `03C` §二.1 文件 4 | ☐ |
| 3 | `db/schema.sql` | 素材：`materials/db/schema.sql` | ☐ |
| 4 | `static/index.html` | 素材：`materials/static/index.html` | ☐ |
| 5 | `static/login.html` | 素材：`materials/static/login.html` | ☐ |
| 6 | `static/chat.html` | 素材：`materials/static/chat.html` | ☐ |
| 7 | `static/chatStream.html` | 素材：`materials/static/chatStream.html` | ☐ |
| 8 | `workspace/AGENTS.md` | `04` §三.2 文件 1 + 素材 | ☐ |
| 9 | `workspace/MEMORY.md` | `04` §三.2 文件 2 + 素材 | ☐ |
| 10 | `workspace/tools.json` | `04` §三.2 文件 3 + 素材 | ☐ |
| 11 | `workspace/skills/bid-review/SKILL.md` | `04` §三.2 文件 4 + 素材 | ☐ |
| 12 | `workspace/subagents/qualification-auditor.md` | `04` §三.2 文件 5 + 素材 | ☐ |
| 13 | `skills/csv-exporter/SKILL.md` | `03D` §四.2 + 素材 | ☐ |
| 14 | `skills/csv-exporter/scripts/export_to_csv.py` | 素材：`materials/skills/csv-exporter/scripts/export_to_csv.py` | ☐ |

#### 五、素材目录（`docs/lesson/materials/`）清单

```text
materials/
├── SampleNotices.java
├── db/schema.sql
├── static/index.html
├── static/login.html
├── static/chat.html
├── static/chatStream.html
├── workspace/AGENTS.md
├── workspace/MEMORY.md
├── workspace/tools.json
├── workspace/skills/bid-review/SKILL.md
├── workspace/subagents/qualification-auditor.md
├── skills/csv-exporter/SKILL.md
└── skills/csv-exporter/scripts/export_to_csv.py
```

**为什么这些是素材**（不是教学重点，体积大或纯数据）：4 个前端页面合计约 88 KB；`schema.sql` 是 20 条公告 + 管理员账号的数据；`SampleNotices.java` 是 335 行离线示例工厂；CSV 脚本是 57 行通用工具。**技术点不经过的代码，直接拷贝。**

#### 六、一条命令核对

```bash
# 列出你搭出来的工程文件（应与本表逐行对照）
find src -type f | sort

# 只核对数量：应为 31 + 1 + 14 = 46 个 src 下文件
find src -type f | wc -l

# 核对素材已全部就位
find docs/lesson/materials -type f | sort
```

> 注意：`find src -type f | wc -l` 得到 **46** 才算齐（31 个 main java + 1 个 test java + 14 个 resources）。若少了，回到对应章节补；若多了（例如自己加的 `application.properties`），检查是不是和 `application.yml` 冲突。

#### 七、复现完成后的三问

（1）**把教程里所有代码块删掉，你还能按文字描述写出这一步吗？** 若不能，说明那一步只读了代码没理解设计意图。

（2）**关掉参考工程，从空目录重来一遍能走到最后吗？** 这是本课程的验收标准。

（3）**删掉任意一章的代码，系统是「少一个能力」还是「整个跑不起来」？** 后者说明耦合错了：middleware / skill / permission / Harness 都应该是可摘的能力，主链路（登录 + 流式对话 + 工具）不该依赖它们才能启动。
