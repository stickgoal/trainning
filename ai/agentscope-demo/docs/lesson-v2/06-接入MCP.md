### 06 把工具搬出去：用 MCP 接入其他服务

> 接 `05`。到上一篇为止，Agent 的工具都是自己工程里的 Java 方法。这一篇把「投标记录」搬到一个独立的服务里，Agent 通过 **MCP 协议**去调它。
>
> 做完你能看到：两个服务分别启动；问「本周投了哪些标」，它查的是另一个服务里的真实记录；提交投标前照样弹确认框。

#### 一、为什么要把工具搬出去

##### 1、现在的写法卡在哪

`02` 篇的 `submit_bid` 是 `SubmitBidTools` 里的一个方法，记录存在一个 `ConcurrentHashMap` 里。练习够用，放到公司里会有三个问题：

- **只有这个 Agent 用得了。** 合同系统想读投标记录、门户想展示、别的团队的 Agent 想复用——都没有入口，它只是个私有方法。
- **数据跟着 Agent 生死。** Agent 一重启，Map 清空。
- **改一行要发整个应用。** 投标记录加个字段、校验规则变一下，就得把 Agent 重新编译、重新部署，还得重新确认 ReAct 循环没被影响。

这时市场部提了个需求：**周简报里要写「本周实际投了哪些标」。** 这个能力属于「投标记录」这块业务，不属于 Agent。硬塞进 `AgentFactory` 旁边，上面三个问题只会更严重。

##### 2、MCP 解决的是什么

**MCP（Model Context Protocol）是一个开放协议，把「外部能力怎么提供给模型」标准化**：工具叫什么、参数是什么、怎么调用、结果怎么回，都有固定格式。相当于给 AI 应用定了一个 USB 接口——设备（服务）按接口做，主机（Agent）按接口用，双方不需要知道对方内部怎么实现。

本篇里三个角色：

| 角色 | 是谁 | 干什么 |
|---|---|---|
| **Server 服务端** | 新建的 `bidding-service`（端口 10012） | 把自己的功能按协议暴露出去：新增投标记录、查询本周记录 |
| **Client 客户端** | 主工程里的 `BidMcpToolsRegistrar` | 连上服务端，拿到工具清单，替 Agent 发起调用 |
| **Transport 传输** | Streamable HTTP（`http://localhost:10012/mcp`） | 规定报文怎么传 |

**对模型来说，什么都没变。** 它看到的仍然是一份工具清单，仍然用 function calling 点名调用。它不知道、也不需要知道 `add_bid_record` 是在另一个进程里执行的。

**变的是开发者这一侧**：工具从「new 一个对象注册进去」变成「连一个服务注册进来」。

| | 本地 Tool（`02` 篇） | MCP Tool（本篇） |
|---|---|---|
| 实现在哪 | Agent 工程里的 `@Tool` 方法 | 另一个服务里 |
| 怎么注册 | `toolkit.registerTool(obj)` | `toolkit.registration().mcpClient(client)` |
| 写工具用什么框架 | 必须是 AgentScope | 随便，本篇服务端用的是 **Spring AI** |
| 调用开销 | 一次方法调用 | 一次网络请求 |
| 会怎么坏 | 抛异常 | 连不上、超时、服务端返回错误文本 |
| 谁能调用 | 只有这个 Agent | 任何支持 MCP 的客户端 |

#### 二、先做服务端：bidding-service

##### 1、新建一个独立的小工程

在主工程**旁边**建目录 `bidding-service/`。它不是 Maven 多模块，就是一个独立的 Spring Boot 工程，有自己的 `pom.xml`，单独启动、单独部署。

**为什么服务端用 Spring AI，而不是 AgentScope？** 因为服务端不需要 Agent 运行时——没有循环、没有记忆、没有权限，只是「把几个方法按协议暴露出去」。Spring AI 的 MCP Server starter 一个依赖就够。顺带也证明了上一节的表：MCP 两端可以用不同框架。

**（1）`bidding-service/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!-- 与课程主工程保持同一基线：Spring Boot 3.5.3 + Java 17 -->
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.3</version>
        <relativePath/>
    </parent>

    <groupId>com.example</groupId>
    <artifactId>bidding-service</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <name>bidding-service</name>
    <description>投标记录 MCP Server：通过 MCP 协议暴露本周投标记录查询与新增工具</description>

    <properties>
        <java.version>17</java.version>
        <spring-ai.version>1.1.0</spring-ai.version>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.ai</groupId>
                <artifactId>spring-ai-bom</artifactId>
                <version>${spring-ai.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <!-- 参考 demall-ai-mcp-server：Spring AI MCP Server WebMVC -->
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-starter-mcp-server-webmvc</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

真正起作用的只有一个依赖：`spring-ai-starter-mcp-server-webmvc`。版本不用写，由 `spring-ai-bom`（1.1.0）统一管——和主工程用 `spring-boot-starter-parent` 管版本的道理一样。名字里的 `webmvc` 表示它基于 Spring MVC，和主工程是同一套 Web 栈。

这里没有 AgentScope，也没有数据库。

**（2）`bidding-service/src/main/resources/application.yml`**

```yaml
server:
  port: 10012

spring:
  application:
    name: bidding-service
  ai:
    mcp:
      server:
        name: bidding-mcp-server
        version: 1.0.0
        protocol: STREAMABLE
        type: SYNC

logging:
  level:
    com.example.biddingservice: DEBUG
```

| 键 | 含义 | 要注意什么 |
|---|---|---|
| `server.port` | 10012 | **不能和主工程的 8087 撞** |
| `spring.ai.mcp.server.name` / `version` | 服务端自我介绍 | 握手时原样返回给客户端，用来认服务 |
| `spring.ai.mcp.server.protocol` | `STREAMABLE` | 传输方式。一个地址、普通 POST 就能用，网关和负载均衡都认 |
| `spring.ai.mcp.server.type` | `SYNC` | 工具方法同步执行，返回结果再应答 |

不用配地址：这个 starter 默认把服务挂在 **`/mcp`** 上，所以完整地址是 `http://localhost:10012/mcp`。

**（3）`BiddingServiceApplication.java`**

```java
package com.example.biddingservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 投标记录 MCP Server 启动类。 */
@SpringBootApplication
public class BiddingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BiddingServiceApplication.class, args);
    }
}
```

启动类里没有任何和 MCP 有关的东西。**MCP 服务端就是一个普通的 Spring Boot 应用**，协议部分全交给 starter。

##### 2、两个工具：业务代码

包路径是 `com.example.biddingservice.tool`。

**（1）`BidRecord.java`：一条记录长什么样**

```java
package com.example.biddingservice.tool;

import java.time.LocalDateTime;

/** 一条投标记录：MCP 新增工具写入的数据，查询工具读出的也是它。 */
public record BidRecord(
        String id,
        String noticeId,
        String projectName,
        String note,
        String submitter,
        LocalDateTime submittedAt) {}
```

`record` 是 Java 17 的不可变数据类型，括号里一行一个字段。它替代了 `02` 篇里那个东拼西凑的 Map——字段有名字、有类型，编译器帮你查。

**（2）`BidRecordStore.java`：存和查**

```java
package com.example.biddingservice.tool;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 投标记录的存储与查询。
 *
 * <p>课程用内存表模拟业务库：服务重启即清空，和主工程原先的 submit_bid 语义一致。
 * 换成数据库时只需替换本类，MCP 工具方法不用动。
 */
@Component
public class BidRecordStore {

    private final Map<String, BidRecord> records = new ConcurrentHashMap<>();

    /**
     * 新增一条投标记录。公告编号与项目名必填，其余可为空。
     *
     * @return 校验失败时返回错误原因；成功返回 null
     */
    public String add(String tenderId, String projectName, String note, String submitter, LocalDateTime now) {
        if (tenderId == null || tenderId.isBlank()) {
            return "缺少公告编号。";
        }
        if (projectName == null || projectName.isBlank()) {
            return "缺少项目名称。";
        }
        String id = UUID.randomUUID().toString();
        records.put(
                id,
                new BidRecord(
                        id,
                        tenderId.trim(),
                        projectName.trim(),
                        note == null || note.isBlank() ? "无" : note.trim(),
                        submitter == null || submitter.isBlank() ? "未署名" : submitter.trim(),
                        now));
        return null;
    }

    /** 查询本周（周一 00:00 至给定时刻）的记录，按提交时间升序。 */
    public List<BidRecord> weekly(LocalDateTime now) {
        LocalDateTime mondayStart = now.toLocalDate().with(DayOfWeek.MONDAY).atStartOfDay();
        return records.values().stream()
                .filter(r -> !r.submittedAt().isBefore(mondayStart) && !r.submittedAt().isAfter(now))
                .sorted(Comparator.comparing(BidRecord::submittedAt))
                .toList();
    }

    /** 供测试与运维检查当前内存表大小。 */
    public int size() {
        return records.size();
    }
}
```

两个重点：

- **「本周」的边界算在 `weekly()` 里，不交给模型。** `now.toLocalDate().with(DayOfWeek.MONDAY).atStartOfDay()` 得到周一零点，只取「周一零点到此刻」之间的记录，再按时间升序。模型只负责调用，日期算术由 Java 保证正确——和 `02` 篇「评估打分用 Java 规则」是同一个原则。
- **校验失败返回错误原因字符串，而不是抛异常。** 工具的返回值会原样交给模型。抛异常，模型拿到的是一段堆栈；返回一句「缺少公告编号」，模型能直接转述给用户。

存储用的是内存 `ConcurrentHashMap`，服务重启即清空。真实项目把它换成数据库，**只需要改这一个类，两个工具方法一行不用动**。

**（3）`McpBidRecordTools.java`：对外暴露的两个工具**

```java
package com.example.biddingservice.tool;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 通过 MCP 暴露的两个投标记录工具，实现与 demall-ai-mcp-server 的 Mcp*Tools 同构。 */
@Component
public class McpBidRecordTools {

    private static final Logger log = LoggerFactory.getLogger(McpBidRecordTools.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static final String QUERY_TOOL = "query_weekly_bid_records";
    public static final String ADD_TOOL = "add_bid_record";

    private final BidRecordStore store;

    public McpBidRecordTools(BidRecordStore store) {
        this.store = store;
    }

    @Tool(
            name = QUERY_TOOL,
            description = "查询本周（周一 00:00 至当前时刻）新增的投标记录，返回每条记录的公告编号、项目名、提交人、提交时间和备注。")
    public String queryWeeklyBidRecords() {
        log.info("MCP 工具调用: {}", QUERY_TOOL);
        List<BidRecord> records = store.weekly(LocalDateTime.now());
        if (records.isEmpty()) {
            return "本周暂无投标记录。";
        }
        StringBuilder sb = new StringBuilder("本周投标记录（共 " + records.size() + " 条）：\n");
        for (BidRecord r : records) {
            sb.append("- ")
                    .append(r.noticeId())
                    .append(" ｜ ")
                    .append(r.projectName())
                    .append(" ｜ 提交人：")
                    .append(r.submitter())
                    .append(" ｜ 提交时间：")
                    .append(r.submittedAt().format(TIME))
                    .append(" ｜ 备注：")
                    .append(r.note())
                    .append('\n');
        }
        return sb.toString().stripTrailing();
    }

    @Tool(
            name = ADD_TOOL,
            description = "新增一条投标记录。公告编号和项目名称必填；提交人与备注可为空。这是写操作，调用前须得到用户确认。")
    public String addBidRecord(
            @ToolParam(description = "招标公告编号，如 T-2026-001") String noticeId,
            @ToolParam(description = "项目名称") String projectName,
            @ToolParam(description = "提交人姓名，可为空；不填记为未署名", required = false) String submitter,
            @ToolParam(description = "备注，如拟投入的项目经理，可为空", required = false) String note) {
        log.info("MCP 工具调用: {}, tender_id={}, project_name={}", ADD_TOOL, noticeId, projectName);
        String error = store.add(noticeId, projectName, note, submitter, LocalDateTime.now());
        if (error != null) {
            return "新增投标记录失败：" + error;
        }
        return "已新增投标记录："
                + noticeId.trim()
                + " ｜ "
                + projectName.trim()
                + " ｜ 提交人："
                + (submitter == null || submitter.isBlank() ? "未署名" : submitter.trim());
    }
}
```

**先看 import**：`org.springframework.ai.tool.annotation.Tool`。它和 `02` 篇 AgentScope 的 `@Tool` **同名，但不是同一个**——这里用的是 Spring AI 的。注解换了，写法要求没变，因为读它的是同一个模型：

- `description` 仍然要讲清用途、必填与否、后果。后面你会看到，这段文字会一字不差地出现在协议报文里。
- 最后一句「这是写操作，调用前须得到用户确认」是写在描述里**劝**模型的；真正**管**住它的是主工程那边的权限规则（见本篇第三节）。`04` 篇说过：提示词是劝，规则才是管。

`add_bid_record` 的四个参数里，`submitter` 和 `note` 标了 `required = false`，其余两个默认必填。

##### 3、McpConfig：让 MCP 框架找到这两个方法

```java
package com.example.biddingservice.config;

import com.example.biddingservice.tool.McpBidRecordTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MCP Server 配置。
 *
 * <p>与 demall-ai-mcp-server 一样：把 @Tool 方法注册为 ToolCallbackProvider，
 * Spring AI 的 MCP 自动配置会把它暴露给 tools/list 与 tools/call。
 */
@Configuration
public class McpConfig {

    @Bean
    public ToolCallbackProvider mcpToolCallbackProvider(McpBidRecordTools bidRecordTools) {
        return MethodToolCallbackProvider.builder().toolObjects(bidRecordTools).build();
    }
}
```

这是服务端唯一需要解释的一处。`MethodToolCallbackProvider` 的作用是**把一个对象里所有 `@Tool` 方法打包成一份「回调清单」**。MCP starter 启动时会收集所有 `ToolCallbackProvider` 类型的 Bean，把清单里的方法按协议暴露到 `/mcp`。

**没有这个 Bean，`McpBidRecordTools` 里的方法就只是普通方法**，外面谁也调不到。

##### 4、测试与启动

服务端不依赖模型和数据库，业务逻辑可以放心写单元测试：

```java
package com.example.biddingservice.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class BidRecordStoreTest {

    private final BidRecordStore store = new BidRecordStore();

    @Test
    void rejectsMissingnoticeIdOrProjectName() {
        assertEquals("缺少公告编号。", store.add(" ", "项目", "备注", "张三", LocalDateTime.now()));
        assertEquals("缺少项目名称。", store.add("T-2026-001", null, "备注", "张三", LocalDateTime.now()));
        assertEquals(0, store.size());
    }

    @Test
    void appliesDefaultsForOptionalFields() {
        LocalDateTime now = LocalDateTime.now();
        assertEquals(null, store.add("T-2026-001", "  杭州市政道路  ", null, "  ", now));

        List<BidRecord> records = store.weekly(now);
        assertEquals(1, records.size());
        assertEquals("T-2026-001", records.get(0).noticeId());
        assertEquals("杭州市政道路", records.get(0).projectName());
        assertEquals("无", records.get(0).note());
        assertEquals("未署名", records.get(0).submitter());
        assertNotNull(records.get(0).id());
    }

    @Test
    void weeklyQueryOnlyReturnsRecordsFromMondayOnwards() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 10, 0);
        LocalDateTime lastSunday = LocalDateTime.of(2026, 11, 29, 23, 59);
        LocalDateTime mondayMorning = LocalDateTime.of(2026, 11, 30, 8, 30);
        LocalDateTime future = LocalDateTime.of(2026, 12, 5, 9, 0);

        store.add("T-OLD", "上周项目", "", "张三", lastSunday);
        store.add("T-NEW", "本周项目", "", "李四", mondayMorning);
        store.add("T-FUTURE", "未来项目", "", "王五", future);

        List<BidRecord> records = store.weekly(now);
        assertEquals(1, records.size());
        assertEquals("T-NEW", records.get(0).noticeId());
        assertTrue(store.weekly(mondayMorning).stream().anyMatch(r -> r.noticeId().equals("T-NEW")));
    }

    @Test
    void weeklyQueryIncludesMondayMidnightAndSortsByTime() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 4, 10, 0);
        store.add("T-LATE", "晚提交", "", "张三", now.minusHours(1));
        store.add("T-EARLY", "周一零点", "", "李四", LocalDateTime.of(2026, 11, 30, 0, 0));

        List<BidRecord> records = store.weekly(now);
        assertEquals(2, records.size());
        assertEquals("T-EARLY", records.get(0).noticeId());
        assertEquals("T-LATE", records.get(1).noticeId());
    }
}
```

```java
package com.example.biddingservice.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class McpBidRecordToolsTest {

    private final McpBidRecordTools tools = new McpBidRecordTools(new BidRecordStore());

    @Test
    void queryReturnsFriendlyMessageWhenNoRecords() {
        assertEquals("本周暂无投标记录。", tools.queryWeeklyBidRecords());
    }

    @Test
    void addedRecordIsVisibleInWeeklyQuery() {
        String added = tools.addBidRecord("T-2026-001", "杭州市政道路", "张三", "拟投入张工");
        assertTrue(added.contains("T-2026-001"));

        String weekly = tools.queryWeeklyBidRecords();
        assertTrue(weekly.contains("本周投标记录（共 1 条）"));
        assertTrue(weekly.contains("杭州市政道路"));
        assertTrue(weekly.contains("提交人：张三"));
        assertTrue(weekly.contains("拟投入张工"));
    }

    @Test
    void invalidInputReturnsReadableFailure() {
        assertTrue(tools.addBidRecord("", "项目", "张三", "").contains("缺少公告编号"));
        assertTrue(tools.addBidRecord("T-2026-001", "", "张三", "").contains("缺少项目名称"));
        assertEquals("本周暂无投标记录。", tools.queryWeeklyBidRecords());
    }
}
```

`weeklyQueryOnlyReturnsRecordsFromMondayOnwards` 这条最值得看：它造了「上周日、本周一、未来」三条记录，断言只返回本周一那条。**它钉住的是「本周」这个业务边界的定义。**

```bash
cd bidding-service
mvn test              # 7 个测试全过
mvn spring-boot:run   # 看到 Tomcat started on port 10012
```

第一次构建要下载 Spring AI 1.1.0 的依赖，耐心等。启动后用浏览器打开 `http://localhost:10012/mcp` 看不到内容是正常的——它只接收 POST 过来的 JSON-RPC 请求。

##### 5、用 curl 看协议：握手、列工具、调工具

Agent 平时替你做了这些事。亲手走一遍，你才知道「连一个服务」具体发生了什么。新开一个终端：

```bash
MCP=http://localhost:10012/mcp
H_JSON='Content-Type: application/json'
H_ACCEPT='Accept: application/json, text/event-stream'

# 1) 握手。响应头里带回一个会话 ID
SID=$(curl -s -D - -o /dev/null -X POST $MCP -H "$H_JSON" -H "$H_ACCEPT" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1.0"}}}' \
  | grep -i '^mcp-session-id:' | awk '{print $2}' | tr -d '\r')
echo "Mcp-Session-Id = $SID"      # 先确认它不是空的，再往下走

# 2) 告诉服务端：握手完成。期望输出 202
curl -s -o /dev/null -w "%{http_code}\n" -X POST $MCP -H "$H_JSON" -H "$H_ACCEPT" \
  -H "Mcp-Session-Id: $SID" \
  -d '{"jsonrpc":"2.0","method":"notifications/initialized"}'

# 3) 列出工具
curl -s -X POST $MCP -H "$H_JSON" -H "$H_ACCEPT" -H "Mcp-Session-Id: $SID" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'
```

**第 1 步的响应**（略去 `capabilities` 细节）：

```json
{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{...},"serverInfo":{"name":"bidding-mcp-server","version":"1.0.0"}}}
```

`serverInfo` 里的名字和版本，就是你在 `application.yml` 里写的那两行。

**第 3 步的响应**：服务端用 SSE 的格式回了一行 `data: {...}`，花括号里的内容是：

```json
{
  "jsonrpc": "2.0", "id": 2,
  "result": {
    "tools": [
      {
        "name": "add_bid_record",
        "description": "新增一条投标记录。公告编号和项目名称必填；提交人与备注可为空。这是写操作，调用前须得到用户确认。",
        "inputSchema": {
          "type": "object",
          "properties": {
            "noticeId":     {"type": "string", "description": "招标公告编号，如 T-2026-001"},
            "projectName":  {"type": "string", "description": "项目名称"},
            "submitter":    {"type": "string", "description": "提交人姓名，可为空；不填记为未署名"},
            "note":         {"type": "string", "description": "备注，如拟投入的项目经理，可为空"}
          },
          "required": ["noticeId", "projectName"],
          "additionalProperties": false
        }
      },
      {
        "name": "query_weekly_bid_records",
        "description": "查询本周（周一 00:00 至当前时刻）新增的投标记录，返回每条记录的公告编号、项目名、提交人、提交时间和备注。",
        "inputSchema": {"type": "object", "properties": {}, "required": [], "additionalProperties": false}
      }
    ]
  }
}
```

**把它和 `McpBidRecordTools.java` 的源码并排看**，对应关系一目了然：

| 报文里 | 来自源码的 |
|---|---|
| `name`、`description` | `@Tool` 的两个属性 |
| `properties` 里每个参数的 `description` | `@ToolParam` 的 `description` |
| `properties` 的键名 | **Java 形参名**（Spring Boot 的父 POM 编译时默认带 `-parameters`） |
| `required` | 没标 `required = false` 的参数 |

这就是上一节说的「描述会一字不差地出现在报文里」。**服务端的 `@Tool` 描述，是 Agent 那边模型判断「什么时候调、怎么传参」的唯一依据。**

**为什么要握手、要会话 ID？** 服务端得认得出「这是刚才打过招呼的客户端」，后续每个请求都要带上 `Mcp-Session-Id`。实测：跳过握手直接 `tools/list`，返回 400。

最后调一下查询工具（只读，放心调）：

```bash
curl -s -X POST $MCP -H "$H_JSON" -H "$H_ACCEPT" -H "Mcp-Session-Id: $SID" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"query_weekly_bid_records","arguments":{}}}'
```

```text
data:{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"\"本周暂无投标记录。\""}],"isError":false}}
```

结果放在 `content[0].text` 里。注意 `text` 里外层多了一对引号——服务端把返回的字符串按 JSON 字符串原样包了一层。模型读起来没有障碍，不用处理。

#### 三、主工程接入：BidMcpToolsRegistrar

主工程**不需要加任何依赖**：MCP 客户端已经在 `agentscope-core` 里（它顺带带入了 MCP SDK 0.17.2；服务端 Spring AI 用的是 0.16.0——**版本不同、框架不同，照样互通**，因为两边说的是同一份协议）。

##### 1、连接并注册

新建 `agent/tools/BidMcpToolsRegistrar.java`，这是本篇最核心的一个类：

```java
package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.mcp.McpClientBuilder;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
@Slf4j
public class BidMcpToolsRegistrar {

    @Value("${app.agentscope.bid_mcp_server}")
    private String BID_MCP_SERVER_URL;
    private final String CLIENT_NAME="bidding_service";
    public static final String QUERY_TOOL = "query_weekly_bid_records";
    public static final String ADD_TOOL = "add_bid_record";

    public void registerInto(Toolkit toolkit) {
        log.info("注册mcp工具");
        McpClientWrapper client = McpClientBuilder.create(CLIENT_NAME)
                .streamableHttpTransport(BID_MCP_SERVER_URL)
                .timeout(Duration.ofSeconds(10))
                .initializationTimeout(Duration.ofSeconds(10))
                .buildSync();

        toolkit.registration()
                .mcpClient(client)
                .enableTools(List.of(QUERY_TOOL, ADD_TOOL))
                .apply();
    }

}
```

分三段看。

**（1）建连接**

```java
McpClientWrapper client = McpClientBuilder.create(CLIENT_NAME)
        .streamableHttpTransport(BID_MCP_SERVER_URL)
        .timeout(Duration.ofSeconds(10))
        .initializationTimeout(Duration.ofSeconds(10))
        .buildSync();
```

- `create(CLIENT_NAME)`：给这个连接起个名字。它是这个连接在框架里的标识，日志里会用到（`MCP client 'bidding_service' registered successfully`），不必和服务端的名字相同。
- `streamableHttpTransport(url)`：传输方式，必须和服务端的 `protocol: STREAMABLE` 对上。
- `timeout(10 秒)`：**每一次工具调用**最多等多久。
- `initializationTimeout(10 秒)`：**握手**最多等多久，默认 30 秒。连不上时能快点失败，而不是干等半分钟。
- `buildSync()`：建同步客户端。也有返回 `Mono` 的异步版本，教学项目用同步的更好排查。

**（2）注册进工具箱**

```java
toolkit.registration()
        .mcpClient(client)
        .enableTools(List.of(QUERY_TOOL, ADD_TOOL))
        .apply();
```

`apply()` 一个方法做了三件事，而且是**同步**做完的：握手 → 拉工具清单 → 把清单里的工具变成 AgentScope 的 `McpTool` 放进工具箱。从这一刻起，`add_bid_record` 对 Agent 来说和 `company_profile` 没有任何区别。

`enableTools` 是**挑选**：服务端以后可能有二十个工具，你只想要这两个。**注意：这里名字写错不会报错，工具只是悄悄不出现。** 所以用常量 `QUERY_TOOL`、`ADD_TOOL`，不要手写字符串。

**（3）地址从配置来**

`@Value("${app.agentscope.bid_mcp_server}")` 读地址。`@Value` **不做宽松绑定**，key 必须和配置文件里一字不差（所以配置里要写 `bid_mcp_server`，不能写成 `bid-mcp-server`）。

**为什么单独做一个类，不写进 `AgentFactory`？** `AgentFactory` 里全是静态方法，拿不到 Spring 的配置。做成 `@Component` 之后，它成了一个 Bean，`AppConfig` 就能把它传给 `AgentFactory`。

##### 2、改六处，让 Agent 用上远端工具

**（1）`SubmitBidTools.java`：下线，但不删**

```diff
--- a/src/main/java/me/maiz/prepare/agentscopedemo/agent/tools/SubmitBidTools.java
+++ b/src/main/java/me/maiz/prepare/agentscopedemo/agent/tools/SubmitBidTools.java
@@ -10,5 +10,5 @@
 import java.util.concurrent.ConcurrentHashMap;
 
-@Component
+//@Component  换用MCP版本
 @Slf4j
 public class SubmitBidTools {
```

只改了一行：把 `@Component` 注掉。它不再是 Bean，`AppConfig` 也就不再把它注册进工具箱。类留着，方便你和 `bidding-service` 里的新写法对照。

**（2）`AgentFactory.java`：整个替换成下面的版本**

```java
package me.maiz.prepare.agentscopedemo.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.coding.ShellCommandTool;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import io.agentscope.harness.agent.HarnessAgent;
import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
import me.maiz.prepare.agentscopedemo.agent.tools.BidMcpToolsRegistrar;
import org.jetbrains.annotations.NotNull;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

public class AgentFactory {
    public static final String FINDER_PROMPT = """
            你是一名政府采购信息采集员。
            
            职责：
            1. 调用 fetch_BiddingNotice_list 获取招标公告列表（排除中标公告、成交公告、更正公告、终止公告）
            2. 对每条感兴趣的公告调用 fetch_BiddingNotice_detail 获取详情与原文
            3. 输出结构化 JSON 数组，每个元素包含：
               noticeId, title, method, budget, region, purchaser,
               bidDeadline, documentDeadline, contractDurationDays,
               acceptsConsortium, requirements (字符串数组),
               sourceUrl, rawText
            4. 如果用户要求导出，调用csv-exporter技能执行导出操作
            
            要求：requirements 必须逐字引用公告原文，不得改写或概括。
            """;

    public static final String HARNESS_PROMPT =  FINDER_PROMPT+ """

                    作业方式：
                    - 任务涉及 3 个以上项目、或需要多步核对时，先用 plan_enter 列出计划，
                      写清"查什么、按什么顺序、产出什么"，等业务员确认后再执行。
                    - 需要逐条核对资质细节时，可以委派子 Agent 做专项复核，不要自己一口气全查。
                    - 正式简报必须调用 save_report 落盘到工作区 reports 目录，不要只停在对话里。

                    简报结构固定为四段：结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作。
                    """;

    /** 只读工具：读数据不产生业务后果，直接放行。 */
    private static final List<String> READ_ONLY_TOOLS =
            List.of(
                    BidMcpToolsRegistrar.QUERY_TOOL,
                    "company_profile",
                    "session_list",
                    "fetch_BiddingNotice_list",
                    "fetch_BiddingNotice_detail",
                    "evaluate_bid_worthiness",
                    "get_company_profile");

    /** 写工作区不算业务后果，助手本职，放行。 */
    private static final List<String> WORKSPACE_TOOLS =
            List.of("save_report", "plan_enter", "plan_write", "load_skill_through_path");

    /**
     * 内部编排动作：读文件、派子 Agent、查任务。
     *
     * <p>这些是助手自己调度自己，不改变业务状态，拦下来只会让流程变得难用。
     * 真正需要人把关的只有两类：<b>改变业务数据的动作</b>（提交投标）和
     * <b>从计划切到执行的那一刻</b>（plan_exit）。
     */
    private static final List<String> ORCHESTRATION_TOOLS =
            List.of(
                    "agent_spawn",
                    "agent_send",
                    "agent_list",
                    "task_output",
                    "task_list",
                    "task_cancel",
                    "wait_async_results",
                    "list_files",
                    "read_file",
                    "grep_files",
                    "memory_search",
                    "memory_get");



    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar) {

        try {

            PermissionContextState.Builder permissionContextStateBuilder = initPermission();

            return ReActAgent.builder()
                    .name("BiddingFinderAgent")
                    .sysPrompt(FINDER_PROMPT)
                    .toolkit(createToolkit(tools, toolRegistrar)) // 注册工具
                    .model(agensModel()) // 使用哪个模型
                    .skillRepository(new ClasspathSkillRepository("skills")) // 处理skill
                    .stateStore(agentStateStore)//处理持久化
                    .middlewares(middlewares) // 注册中间件,运行时添加数据
                    .permissionContext(permissionContextStateBuilder.build())
                    .build();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @NotNull
    private static Toolkit createToolkit(List tools, BidMcpToolsRegistrar toolRegistrar) {
        Toolkit toolkit = new Toolkit();
        tools.stream().forEach(toolkit::registerTool);
        toolkit.registerTool(new ShellCommandTool(
                Set.of("python"), null
        ));
        toolRegistrar.registerInto(toolkit);
        return toolkit;
    }

    private static OpenAIChatModel agensModel() {
        OpenAIChatModel agnesModel = OpenAIChatModel.builder()
                .modelName("agnes-2.5-flash") // 替换为你要用的 Agnes 模型名，如 agnes-3.0-flash
                .baseUrl("https://apihub.agnes-ai.com/v1") // 替换为 Agnes 实际的 API Base URL
                .apiKey(System.getenv("AGNES_API_KEY")) // 从环境变量读取 Key
                .build();
        return agnesModel;
    }

    @NotNull
    private static PermissionContextState.Builder initPermission() {
        PermissionContextState.Builder permissionContextStateBuilder = PermissionContextState.builder().
                mode(PermissionMode.DEFAULT);
        for (String tool : READ_ONLY_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        for (String tool : WORKSPACE_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        for (String tool : ORCHESTRATION_TOOLS) {
            permissionContextStateBuilder.addAllowRule(tool,new PermissionRule(tool,null, PermissionBehavior.ALLOW,"project"));
        }
        // 改业务数据：必须人工点头
//        permissionContextStateBuilder.addAskRule("submit_bid", new PermissionRule("submit_bid", null,PermissionBehavior.ASK,"project"));
        permissionContextStateBuilder.addAskRule(BidMcpToolsRegistrar.ADD_TOOL, new PermissionRule(BidMcpToolsRegistrar.ADD_TOOL, null,PermissionBehavior.ASK,"project"));

        // 从"写计划"切到"真执行"的那一刻：这是计划模式唯一该拦的地方
        permissionContextStateBuilder.addAskRule("plan_exit", new PermissionRule("plan_exit", null,PermissionBehavior.ASK,"project"));
        return permissionContextStateBuilder;
    }

//    public static void initOtelTraincing() {
//        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
//                .addSpanProcessor(BatchSpanProcessor.builder(OtlpGrpcSpanExporter.builder().build()).build())
//                .build();
//
//        OpenTelemetrySdk openTelemetry = OpenTelemetrySdk.builder()
//                .setTracerProvider(tracerProvider)
//                .buildAndRegisterGlobal();
//    }


    public static MiddlewareBase deadlineMiddleware() {
        return new MiddlewareBase() {

            @Override
            public Mono<String> onSystemPrompt(Agent agent, RuntimeContext ctx, String currentPrompt) {
                LocalDateTime now = LocalDateTime.now();
                String formattedNow = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                return Mono.just(currentPrompt + "\n\n## 当前时间\n今天是 " + formattedNow
                        + "。计算投标截止时间剩余天数时以此为准。");
            }
        };
    }

    public static HarnessAgent harnessFinderAgent(List<MiddlewareBase> middlewares, List<Object> tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar, String workspace) {
        Toolkit toolkit = createToolkit(tools, toolRegistrar);
        return HarnessAgent.builder()
                .sysPrompt(HARNESS_PROMPT)
                .middlewares(middlewares)
                .model(agensModel())
                .stateStore(agentStateStore)
                .toolkit(toolkit)
                .permissionContext(initPermission().build())
                .maxIters(40)
                .workspace(workspace) // 添加工作区，用于存放长任务产出的产物
                .enablePlanMode() // 开启计划模式
                .compaction(CompactionConfig.builder()
                        .triggerMessages(10)
                        .triggerTokens(10_0000)
                        .keepMessages(5)
                        .build()) // 上下文压缩
                .build();
    }
}
```

相对 `03` 篇的版本，实际只动了这几处：

```diff
--- a/src/main/java/me/maiz/prepare/agentscopedemo/agent/AgentFactory.java
+++ b/src/main/java/me/maiz/prepare/agentscopedemo/agent/AgentFactory.java
@@ -16,4 +16,5 @@
 import io.agentscope.harness.agent.HarnessAgent;
 import io.agentscope.harness.agent.memory.compaction.CompactionConfig;
+import me.maiz.prepare.agentscopedemo.agent.tools.BidMcpToolsRegistrar;
 import org.jetbrains.annotations.NotNull;
 import reactor.core.publisher.Mono;
@@ -56,4 +57,5 @@
     private static final List<String> READ_ONLY_TOOLS =
             List.of(
+                    BidMcpToolsRegistrar.QUERY_TOOL,
                     "company_profile",
                     "session_list",
@@ -91,5 +93,5 @@
 
 
-    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore) {
+    public static ReActAgent bidFinderAgent(List<MiddlewareBase> middlewares, List tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar) {
 
         try {
@@ -100,5 +102,5 @@
                     .name("BiddingFinderAgent")
                     .sysPrompt(FINDER_PROMPT)
-                    .toolkit(createToolkit(tools)) // 注册工具
+                    .toolkit(createToolkit(tools, toolRegistrar)) // 注册工具
                     .model(agensModel()) // 使用哪个模型
                     .skillRepository(new ClasspathSkillRepository("skills")) // 处理skill
@@ -113,5 +115,5 @@
 
     @NotNull
-    private static Toolkit createToolkit(List tools) {
+    private static Toolkit createToolkit(List tools, BidMcpToolsRegistrar toolRegistrar) {
         Toolkit toolkit = new Toolkit();
         tools.stream().forEach(toolkit::registerTool);
@@ -119,4 +121,5 @@
                 Set.of("python"), null
         ));
+        toolRegistrar.registerInto(toolkit);
         return toolkit;
     }
@@ -145,5 +148,6 @@
         }
         // 改业务数据：必须人工点头
-        permissionContextStateBuilder.addAskRule("submit_bid", new PermissionRule("submit_bid", null,PermissionBehavior.ASK,"project"));
+//        permissionContextStateBuilder.addAskRule("submit_bid", new PermissionRule("submit_bid", null,PermissionBehavior.ASK,"project"));
+        permissionContextStateBuilder.addAskRule(BidMcpToolsRegistrar.ADD_TOOL, new PermissionRule(BidMcpToolsRegistrar.ADD_TOOL, null,PermissionBehavior.ASK,"project"));
 
         // 从"写计划"切到"真执行"的那一刻：这是计划模式唯一该拦的地方
@@ -176,6 +180,6 @@
     }
 
-    public static HarnessAgent harnessFinderAgent(List<MiddlewareBase> middlewares, List<Object> tools, AgentStateStore agentStateStore, String workspace) {
-        Toolkit toolkit = createToolkit(tools);
+    public static HarnessAgent harnessFinderAgent(List<MiddlewareBase> middlewares, List<Object> tools, AgentStateStore agentStateStore, BidMcpToolsRegistrar toolRegistrar, String workspace) {
+        Toolkit toolkit = createToolkit(tools, toolRegistrar);
         return HarnessAgent.builder()
                 .sysPrompt(HARNESS_PROMPT)
```

| 改动 | 为什么 |
|---|---|
| `READ_ONLY_TOOLS` 开头加 `BidMcpToolsRegistrar.QUERY_TOOL` | 查询是只读的，直接放行（见下一小节） |
| `bidFinderAgent(...)`、`harnessFinderAgent(...)` 各多一个参数 `toolRegistrar` | 把注册器从 `AppConfig` 一路传进来 |
| `createToolkit(...)` 末尾加 `toolRegistrar.registerInto(toolkit)` | 本地工具注册完之后，再注册远端工具 |
| `initPermission()` 里 ASK 规则由 `submit_bid` 换成 `BidMcpToolsRegistrar.ADD_TOOL` | 权限规则是按工具名匹配的，工具改名，规则要跟着改 |

**注意没动的部分**：`sysPrompt`、`model`、`stateStore`、`middlewares`、计划模式、上下文压缩——Agent 的「脑子」一行没变。**变的只有「工具从哪来」。**

**（3）`AppConfig.java`：整个替换**

```java
package me.maiz.prepare.agentscopedemo.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.harness.agent.HarnessAgent;
import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import me.maiz.prepare.agentscopedemo.agent.tools.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Paths;
import java.util.List;

@Configuration
public class AppConfig {

    @Value("${app.agentscope.workspace}")
    private String workspace;

    @Bean
    @Qualifier("biddingFinderAgent")
    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools
                                         ,CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
        return AgentFactory.bidFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, companyProfileTools),
                agentStateStore(),
                toolRegistrar);
    }

    @Bean
    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, ReportTools reportTools, CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
        return AgentFactory.harnessFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, reportTools, companyProfileTools),
                agentStateStore(),
                toolRegistrar,
                workspace);
    }

    @Bean
    public MiddlewareBase deadlineMiddleware() {
        return AgentFactory.deadlineMiddleware();
    }

    @Bean
    public AgentStateStore agentStateStore() {
        return new JsonFileAgentStateStore(Paths.get(".agentscope/sessions"));
    }
}
```

```diff
--- a/src/main/java/me/maiz/prepare/agentscopedemo/config/AppConfig.java
+++ b/src/main/java/me/maiz/prepare/agentscopedemo/config/AppConfig.java
@@ -7,8 +7,5 @@
 import io.agentscope.harness.agent.HarnessAgent;
 import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
-import me.maiz.prepare.agentscopedemo.agent.tools.BiddingNoticeTools;
-import me.maiz.prepare.agentscopedemo.agent.tools.CompanyProfileTools;
-import me.maiz.prepare.agentscopedemo.agent.tools.ReportTools;
-import me.maiz.prepare.agentscopedemo.agent.tools.SubmitBidTools;
+import me.maiz.prepare.agentscopedemo.agent.tools.*;
 import org.springframework.beans.factory.annotation.Qualifier;
 import org.springframework.beans.factory.annotation.Value;
@@ -27,17 +24,20 @@
     @Bean
     @Qualifier("biddingFinderAgent")
-    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools, CompanyProfileTools companyProfileTools) {
+    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools
+                                         ,CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
         return AgentFactory.bidFinderAgent(
                 List.of(deadlineMiddleware()),
-                List.of(biddingNoticeTools, submitBidTools, companyProfileTools),
-                agentStateStore());
+                List.of(biddingNoticeTools, companyProfileTools),
+                agentStateStore(),
+                toolRegistrar);
     }
 
     @Bean
-    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools, ReportTools reportTools, CompanyProfileTools companyProfileTools) {
+    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, ReportTools reportTools, CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
         return AgentFactory.harnessFinderAgent(
                 List.of(deadlineMiddleware()),
-                List.of(biddingNoticeTools, submitBidTools, reportTools, companyProfileTools),
+                List.of(biddingNoticeTools, reportTools, companyProfileTools),
                 agentStateStore(),
+                toolRegistrar,
                 workspace);
     }
```

两个 Bean 方法的参数里去掉了 `SubmitBidTools`，加上了 `BidMcpToolsRegistrar`，再把它作为新参数传给 `AgentFactory`。

**（4）`application.yml`：加一行**

```yaml
app:
  agentscope:
    workspace: .agentscope/workspace
    bid_mcp_server: http://localhost:10012/mcp
```

**（5）`workspace/tools.json`**：Harness 那边还有一道工具白名单要改，单独放在第五节。

**（6）`static/chatStream.html`、`static/chat.html`：补两个显示名**

工具卡片上的中文名不是框架给的，来自页面里的 `prettifyToolName`——一张「工具名 → 中文名」的对照表，查不到就直接显示英文原名。两个新工具加进去（两个页面各有一份，都要改）：

```javascript
function prettifyToolName(name) {
    const map = {
        'fetch_BiddingNotice_list': '获取招标公告列表',
        'fetch_BiddingNotice_detail': '获取招标公告详情',
        'submit_bid': '提交投标',
        'add_bid_record': '登记投标记录',
        'query_weekly_bid_records': '查询本周投标记录',
        'plan_exit': '执行计划',
        'csv-exporter': '导出 CSV'
    };
    return map[name] || name;
}
```

`submit_bid` 那行**留着别删**：回放旧会话时还会遇到这个名字。这一步不改任何逻辑，只是让页面好看——但它说明了一件事：工具改名的影响面不止后端，凡是「按名字写死」的地方都要过一遍。

##### 3、权限规则要跟着工具名走

`04` 篇配权限时，规则是按**工具名**写的。工具搬走之后名字变了，这里就是最容易漏的地方。

**写工具 `add_bid_record`**：原来给 `submit_bid` 的 ASK 规则已经成了死规则（没有叫这个名字的工具了）。必须给新名字加一条。就算你忘了，结果也是安全的——框架的判定顺序是：

```text
deny 规则 → ask 规则 → 工具自检 → allow 规则 → 兜底：ASK
```

最后一步说明：**没配任何规则的工具，默认会弹确认。** 但依赖兜底是把安全交给了巧合，显式写出来。

**读工具 `query_weekly_bid_records`**：它必须显式加进 `READ_ONLY_TOOLS`。原因是 **AgentScope 判断一个 MCP 工具是否只读，看的是服务端在工具清单里给的只读标记，而 Spring AI 这边没有给**（回看第二节的 `tools/list` 报文，没有 `annotations` 字段）。框架不知道它只读，就会按兜底规则处理——每次查询都弹确认框，用户会疯。

##### 4、启动顺序是硬约束

先说结论：**必须先启动 `bidding-service`，再启动主工程。**

这不是习惯问题。`apply()` 内部是阻塞调用，而 `registerInto` 发生在 Spring 创建 `biddingFinderAgent` 这个 Bean 的时候——**主工程一启动，就会立刻去连 10012**。

服务端没起时启动主工程，会看到：

```text
ERROR io.agentscope.core.tool.McpClientManager -- Failed to register MCP client: bidding_service
... Client failed to initialize by explicit API call ... Caused by: java.net.ConnectException
```

随后 Spring 因为创建 `biddingFinderAgent` 失败而终止启动。

正常情况下，主工程启动日志里有这三行：

```text
BidMcpToolsRegistrar   -- 注册mcp工具
McpClientManager      -- Registering MCP client: bidding_service
McpClientManager      -- MCP client 'bidding_service' registered successfully
```

**为什么设计成启动就连？** 问题暴露得越早越好。服务端没起，启动时就失败，比用户聊到一半才发现「提交不了」强得多。

#### 四、跑一遍：看到什么

##### 1、普通对话

打开 `chatStream.html`，先问一句只读的：

> 本周有人提交过投标吗？

事件流里出现 `tool_call_start`，工具名是 `query_weekly_bid_records`，**不弹确认**（只读白名单）。工具卡片上显示的是「调用工具：查询本周投标记录」，也就是你在上一节补的显示名。

再问一句带写的：

> 帮我投第一个项目，提交人写张三

它会先去查公告，然后调用 `add_bid_record`。**这时弹出确认框**——和 `04` 篇一样的流程，只不过被拦的工具换成了远端的。点确认，投标记录写进了 `bidding-service`。

##### 2、Harness 任务

在 Harness 任务页（`chatStream.html?mode=harness`）走同样的流程。下面是一段真实运行记录（文字有删节）：

```text
你：  本周有人提交过投标吗？
Agent → query_weekly_bid_records {}
工具 ← 本周暂无投标记录。
你：  帮我投第一个
Agent → fetch_BiddingNotice_list {"limit": 10}
Agent：第一个项目是 GC-GCG261055X（中国医学科学院…修缮改造工程）…请确认，并告诉我是谁提交
你：  提交人是张三
Agent → add_bid_record {"noticeId":"GC-GCG261055X","projectName":"中国医学科学院…修缮改造工程","submitter":"张三"}
       ↑ 这里弹确认框
工具 ← 已新增投标记录：GC-GCG261055X ｜ …修缮改造工程 ｜ 提交人：张三
Agent → query_weekly_bid_records {}          ← 它自己回头核对了一遍
工具 ← 本周投标记录（共 1 条）：- GC-GCG261055X ｜ … ｜ 提交人：张三 ｜ 提交时间：2026-12-04 12:08:57 ｜ 备注：无
Agent：投标记录已提交成功。本周新增 1 条……
```

注意两点：

- **模型传的参数名是 `noticeId`、`projectName`、`submitter`**——正是 `tools/list` 报文里的 `properties` 键名。它没见过 Java 代码，全靠报文。
- `add_bid_record` 之后模型**主动**又调了一次查询来确认结果。这个行为没人要求，是工具清单里同时有「写」和「查」时模型常做的事。

**业务上的收获**：到这一步，「本周投标简报」里才能写出真实的投标记录，而不是让模型编。

##### 3、卡住了怎么办

| 现象 | 原因 | 怎么办 |
|---|---|---|
| 主工程启动报 `Client failed to initialize` | `bidding-service` 没先起，或地址端口不对 | 先起服务端，确认 `http://localhost:10012/mcp` 能握手 |
| curl 取到的 `Mcp-Session-Id` 是空的 | 第 1 步 `initialize` 没成功 | 单独跑第 1 条，看状态码和返回内容 |
| curl 调工具返回 400 | 没带 `Mcp-Session-Id`，或没做第 2 步 | 按顺序走完握手三步 |
| 日志显示注册成功，但模型不调这个工具 | `enableTools` 里名字写错，工具被悄悄过滤 | 对照 `tools/list` 报文里的 `name`，用常量别手写 |
| 每次查询都弹确认框 | `query_weekly_bid_records` 没进 `READ_ONLY_TOOLS` | 查 `AgentFactory` 的只读清单 |
| 提交投标没弹确认直接执行了 | `add_bid_record` 的 ASK 规则没配对名字 | 查 `AgentFactory.initPermission()` |
| Harness 模式下查不了投标记录，普通模式正常 | `tools.json` 白名单没放行，见下一节 | 做第五节 |

#### 五、Harness 的工具白名单：tools.json

##### 1、现象：Harness 里查不到

普通对话一切正常，切到 Harness 任务页问「本周投了哪些标」，它却说查不了——因为它手里根本没有这个工具。

原因在 `05` 篇讲过的 `tools.json`：它的 `allow` 是**按工具名**写的白名单，不在名单上的工具会在 Harness 构建时被移除。`add_bid_record` 和 `query_weekly_bid_records` 是两个新名字，名单里没有。

启动日志能佐证，找这两行：

```text
WARN  ToolFilter -- tools.json 'allow' references unknown tool 'submit_bid' (not currently registered).
INFO  ToolFilter -- tools.json filter applied: removed N tool(s); M tool(s) remain: [...]
```

第一行说明旧名字 `submit_bid` 已经没有对应的工具了；第二行方括号里是过滤后剩下的工具，里面**没有** `add_bid_record`。

##### 2、改名单，并同步到运行时副本

改 `src/main/resources/workspace/tools.json`，`allow` 里把 `submit_bid` 换成 `add_bid_record`，再加上 `query_weekly_bid_records`：

```json
"allow": [
  "company_profile",
  "fetch_BiddingNotice_list",
  "fetch_BiddingNotice_detail",
  "evaluate_bid_worthiness",
  "add_bid_record",
  "query_weekly_bid_records",
  "save_report",
  ...
]
```

然后**一定要做第二步**：把改好的文件拷到运行时工作区。

```bash
cp src/main/resources/workspace/tools.json .agentscope/workspace/tools.json
```

因为 `03` 篇的 `WorkspaceInitializer` **只复制不存在的文件**。你在 `05` 篇启动过一次，运行时那份 `tools.json` 已经存在了，改模板它不会被更新。（只删不拷也能靠启动时自动补回来，但补文件和 Harness 构建谁先谁后并不确定，可能得启动两次才生效。直接拷最稳。）

重启主工程后，日志里那行 `tools.json filter applied` 的方括号里应当出现这两个工具名。

##### 3、一个真实踩坑：`./` 前缀让白名单失效

参考工程在这个坑里栽过一次，而且栽得毫无知觉，值得你知道。

**现象**：参考工程早期的 `application.yml` 里，工作区写的是 `./.agentscope/workspace`（带 `./` 前缀）。在这个配置下，Harness 的工具箱里不但有 MCP 工具，连 `tools.json` 明确要禁掉的 `execute`、`web_search`、`write_file` 也都在。**整份 `tools.json` 都没生效。** 当时不觉得有问题，恰恰因为它是「静默」失效的：什么都不报，什么都照常能跑。

**根因**（AgentScope 2.0.4 的 `WorkspaceManager.readManagedWorkspaceFileUtf8`）：

```java
Path resolved = workspace.resolve(normalized).normalize();   // 结果被整理过，不含开头的 "."
if (!resolved.startsWith(workspace)) {                        // 但 workspace 自己没整理，是 ".\.agentscope\workspace"
    return "";                                                // 永远不相等 → 当成越界访问 → 返回空串
}
```

路径解析结果和工作区根路径一个整理过、一个没整理，带 `.` 的时候前缀比对永远失败。`tools.json` 被读成空串，过滤器认为「没有配置」，静默跳过。

**对照实验**：用参考工程自己的 `AgentFactory` 构建 Harness，同一个工作区、同一份 `tools.json`，只改路径写法：

| 路径写法 | 日志里的 `filter applied` | 工具箱 |
|---|---|---|
| `./xxx` | 没有这一行 | MCP 工具在，`execute`、`web_search`、`write_file` 也在 |
| `xxx` | 有 | 两个 MCP 工具在，禁用的全被移除 |

**后来怎么修的**：把 `./` 去掉，写成 `workspace: .agentscope/workspace`——参考工程现在就是这样，和你在 `01` 篇写的一致。所以你的白名单是生效的，上一小节那两步你必须做。

**白名单生效意味着什么**：不在 `allow` 里的工具，Harness 一律用不了，平台自带的也一样。以后给 Harness 加了新工具（或者发现某个内置工具「不见了」），先回来查这份名单。

**以后怎么自查**：启动日志里搜 `tools.json filter applied`。**有这一行，过滤器才真的跑了。**

##### 4、延伸：Harness 的声明式接法

Harness 还支持不改 Java、直接在 `tools.json` 里声明 MCP 服务（2.0.4 的 `McpServerConfig`，以下写法实测可用）：

```json
{
  "allow": ["..."],
  "mcpServers": {
    "bidding": {
      "transport": "http",
      "url": "http://localhost:10012/mcp",
      "enableTools": ["query_weekly_bid_records", "add_bid_record"],
      "prefixToolNames": true
    }
  }
}
```

`prefixToolNames` 打开后，工具名会带上服务名前缀，变成 `bidding__add_bid_record`、`bidding__query_weekly_bid_records`，并且不需要再写进 `allow`（权限规则也要改用带前缀的名字）。不加前缀的话，工具名不变，但仍须写进 `allow`。

**本篇没用这种方式**，因为它只对 HarnessAgent 生效，ReActAgent 看不到。参考工程选的是在工具箱里注册，两个 Agent 共用同一份连接。知道有这条路就够了。

#### 六、这一步换来了什么

回到开头的三个问题：

| 原来 | 现在 |
|---|---|
| 只有这个 Agent 用得了 | 任何支持 MCP 的客户端都能调 `bidding-service` |
| 数据跟着 Agent 生死 | 记录在独立服务里，Agent 重启不影响（目前仍是内存存储，换数据库只改 `BidRecordStore` 一个类） |
| 改一行要发整个应用 | 服务端单独发版，Agent 不动 |

**代价也要看清**，这些都是本地工具没有的：

- **多了一种失败方式。** 网络请求会连不上、会超时。所以才有启动顺序约束、两个超时参数。
- **服务端要自己管安全。** `bidding-service` 现在没有任何鉴权，谁都能往里写记录。真实项目要加认证，或者只部署在内网、走网关。
- **写操作要考虑幂等。** 请求超时后重试，会不会写两条？`08` 篇讲分布式部署时会回到这个问题。
- **工具名和参数是两份代码各自定义的。** `QUERY_TOOL` 在服务端和客户端各写了一遍，必须一致。协议是它们之间唯一的契约，所以 `tools/list` 报文是最好的核对依据。

**带走三句话**：

1. **MCP 对模型是透明的。** 模型只看到工具清单；变的是工具在哪、怎么连。
2. **工具换了名字，权限规则和白名单都要跟着改。** 这两样都是按名字匹配的，框架不会替你同步。
3. **能算的别让模型算。** 「本周」的边界、必填校验，都在服务端用 Java 写死，模型只负责调用。

#### 七、本篇检查

- [ ] `cd bidding-service && mvn test` 7 个测试全过
- [ ] curl 握手三步走通，`tools/list` 能列出两个工具
- [ ] 主工程启动日志出现 `MCP client 'bidding_service' registered successfully`
- [ ] 故意先不起服务端启动主工程，确认它会失败并报 `Failed to register MCP client`
- [ ] 普通对话问本周投标记录，调用 `query_weekly_bid_records` 且不弹确认
- [ ] 让它提交投标，对 `add_bid_record` 弹确认框；点拒绝不写入
- [ ] 提交后再查，记录在；重启 `bidding-service` 后记录清空（符合当前内存存储的设计）
- [ ] Harness 任务页能查到投标记录，启动日志 `tools.json filter applied` 一行里有两个工具名
- [ ] 两个聊天页面里，新工具的卡片显示中文名
