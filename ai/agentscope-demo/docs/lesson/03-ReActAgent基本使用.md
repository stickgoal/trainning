### ReActAgent 基本使用（一）：从空目录搭出骨架、登录与前端

> 一句话定位：这一份文档结束时，你手里有一个**能编译、能启动、能登录、能打开聊天页**的 Spring Boot 工程，而且每一行都是自己敲的。
>
> 主线任务：用 `admin / admin123` 登录，拿到 JWT；不带 token 访问 `/chat` 被拦，带 token 放行。
>
> 本段课时：2 ｜ 前置阅读：`02-概念与基础.md`

#### 一、先说清楚一个取舍

参考工程里 `ChatController` 同时注入 `ReActAgent` 与 `HarnessAgent`，`AppConfig` 也同时定义两个 Bean。这意味着**从零搭建时，两个 Bean 必须一起落地，Spring 上下文才起得来**。

所以本套教案按「文件落地顺序」排步骤，把 Harness 相关的几行代码在 `03B` 里一次性写进 `AppConfig` / `AgentFactory` / `ChatController`，但**原理讲解放到 `04-HarnessAgent使用.md`**。你会在代码里看到暂时不理解的 `.workspace(...)`、`.enablePlanMode()`——先原样写入，不用纠结，第 4 章会逐行拆开。

另外，三个真实工程文件篇幅较大（`ChatController.java` 543 行、`BiddingNoticeTools.java` 413 行、`SampleNotices.java` 335 行）。为了让你**复现出的工程与参考工程完全一致**，教案不拆类、不造中间版本，而是给完整全文 + 分块讲解。这是刻意的教学取舍。

#### 二、步骤总览

| 步骤 | 你新建什么 | 跑完看到什么 |
|---|---|---|
| 0 | `pom.xml`、启动类、`application.yml`、`.gitignore` | `mvn -DskipTests compile` 通过 |
| 1 | 登录链路 13 个 Java 文件 + 导入 `schema.sql` | 登录拿到 token；未登录访问 `/chat` 返回 401 |
| 2 | 4 个前端页面（素材，直接拷贝） | 登录页能打开、能跳转 |
| 3 | 端到端验证 | `curl` 与页面两条路径都通 |
| 4~6 | 见 `03B`（领域模型、工具、Agent 装配） | 能流式对话、能调工具 |
| 7~10 | 见 `03C`（middleware / skill / permission 讲解与验证） | 确认卡、时间注入、CSV 导出 |

#### 三、分步实操

##### 1、步骤 0：从空目录搭出最小闭环

（1）**目标**

在一个**空目录**里建出 Maven 工程，写 4 个文件，让编译通过。

（2）**现在缺什么**

现在目录里什么都没有。你可能会想「先 `git clone` 参考工程跑起来」——**别这么做**。一旦从现成代码起步，后面所有章节都会退化成读别人的实现。

（3）**操作**

先建目录骨架：

```bash
mkdir -p src/main/java/me/maiz/prepare/agentscopedemo/{agent/tools,common,config,controller,domain,dto,exception,interceptor,mapper,security,service}
mkdir -p src/main/resources/{static,db,workspace/skills/bid-review,workspace/subagents,skills/csv-exporter/scripts}
mkdir -p src/test/java/me/maiz/prepare/agentscopedemo
```

> Windows PowerShell：`New-Item -ItemType Directory -Force -Path <上列每个路径>`，或直接按 README §六（2）的命令建。

**文件 1：`pom.xml`**（负责：锁定基线版本与全部依赖）

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.3</version>
        <relativePath/> <!-- lookup parent from repository -->
    </parent>
    <groupId>me.maiz.prepare</groupId>
    <artifactId>agentscope-demo</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <name>agentscope-demo</name>
    <description>agentscope-demo</description>

    <properties>
        <java.version>17</java.version>
        <agentscope.version>2.0.4</agentscope.version>
        <jjwt.version>0.12.6</jjwt.version>
        <mybatis-plus.version>3.5.7</mybatis-plus.version>
    </properties>
    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>cn.hutool</groupId>
            <artifactId>hutool-all</artifactId>
            <version>5.8.48</version>
        </dependency>

        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>

        <!-- 登录：MySQL + MyBatis-Plus + 安全 + JWT + 参数校验 -->
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>com.baomidou</groupId>
            <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
            <version>${mybatis-plus.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-crypto</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-api</artifactId>
            <version>${jjwt.version}</version>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-impl</artifactId>
            <version>${jjwt.version}</version>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>io.jsonwebtoken</groupId>
            <artifactId>jjwt-jackson</artifactId>
            <version>${jjwt.version}</version>
            <scope>runtime</scope>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.agentscope</groupId>
            <artifactId>agentscope-harness</artifactId>
            <version>${agentscope.version}</version>
        </dependency>
        <!-- OpenAI 兼容模型扩展（DeepSeek 的 provider 实现也在此模块内） -->
        <dependency>
            <groupId>io.agentscope</groupId>
            <artifactId>agentscope-extensions-model-openai</artifactId>
            <version>${agentscope.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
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

**依赖表加一列「拿掉会怎样」，比只说作用更能建立因果感**：

| 依赖 | 作用 | 拿掉会怎样 |
|---|---|---|
| `spring-boot-starter-parent:3.5.3` | 锁定 Java 17 基线 | 版本漂移，`@RequestParam` 等行为可能对不上 |
| `agentscope-harness:2.0.4` | Agent 引擎（含 core） | `import ReActAgent` / `HarnessAgent` 找不到符号 |
| `agentscope-extensions-model-openai:2.0.4` | 模型适配层 | 没有 `OpenAIChatModel`，接不上任何模型 |
| `mybatis-plus-spring-boot3-starter` | 用户表 / 公告表 CRUD | `BaseMapper` 找不到 |
| `jjwt-api/impl/jackson` | 签发与校验 JWT | 登录拿不到 token |
| `spring-security-crypto` | BCrypt 密码 | 密码明文比对，登录逻辑不成立 |
| `hutool-all` | `IdUtil.nanoId()` 生成 sessionId | `/session/new` 要自己实现随机 ID |

**文件 2：`src/main/java/me/maiz/prepare/agentscopedemo/AgentscopeDemoApplication.java`**（负责：启动 Spring 容器）

```java
package me.maiz.prepare.agentscopedemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AgentscopeDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentscopeDemoApplication.class, args);
    }

}
```

> 参考工程的启动类里有一行被注释掉的 `AgentFactory.initOtelTraincing()` 与一个 import。那是可观测性的预留位（第 5 章讲），**删掉不影响任何功能**，这里给的是干净版。

**文件 3：`src/main/resources/application.yml`**（负责：把配置外置）

```yaml
server:
  port: 8087

spring:
  application:
    name: agentscope-demo
  datasource:
    driver-class-name: com.mysql.cj.jdbc.Driver
    url: jdbc:mysql://localhost:3306/agentscope_demo?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false
    username: root
    password: ${MYSQL_PASSWORD:root}
  sql:
    init:
      mode: never      # schema.sql 手动导入一次，绝不交给启动时自动执行

app:
  agentscope:
    workspace: .agentscope/workspace

jwt:
  secret: ${JWT_SECRET:agentscope-demo-lesson-secret-key-at-least-32-bytes-long}
  expiration-ms: 86400000
```

**每个键都有代码在用**，不是凑数：

| 配置键 | 谁读它 | 注意 |
|---|---|---|
| `server.port` | Spring Boot | 教案统一 8087，端口冲突就改这里 |
| `spring.datasource.*` | MyBatis-Plus | 库名 `agentscope_demo` 要与导入命令一致 |
| `app.agentscope.workspace` | `WorkspaceInitializer`、`ReportTools`、`AppConfig` | Harness 工作区与产物的根路径 |
| `jwt.secret` | `JwtTokenProvider` | **必须 ≥ 32 字节**，否则 jjwt 的 `Keys.hmacShaKeyFor` 抛异常 |
| `jwt.expiration-ms` | `JwtTokenProvider` | 毫秒，86400000 = 24 小时 |

> **为什么 `spring.sql.init.mode: never`**：`schema.sql` 里有 `DROP TABLE IF EXISTS`。若配成 `always`，每次重启都会清空用户表和 20 条公告，学员注册的用户与会话全丢。这是真会踩的坑。

**文件 4：`.gitignore`**（负责：别把运行数据提交进仓库）

```gitignore
target/
.idea/
*.iml
.agent_temp/
.agentscope/
cp.txt
```

> `.agentscope/` 是运行期产物（会话状态、工作区文件），必须忽略；模板文件在 `src/main/resources/workspace/`，不受影响。

（4）**运行**

```bash
mvn -DskipTests compile
```

（5）**预期结果**

```text
[INFO] BUILD SUCCESS
[INFO] Total time:  xx.xxx s
```

**这一步先不要启动应用**。空壳启动时访问 `/` 会得到 404（服务活着，只是没有任何 Controller 在处理 `/`），而 404 和「数据库没连上」很容易混在一起。等步骤 1 的登录链路写完，再一次性启动验证。

（6）**为什么是这样**

`pom.xml` 里唯一"多余"的东西是版本属性：把 `agentscope.version`、`jjwt.version`、`mybatis-plus.version` 集中声明，是为了后面换版本时只改一处。**但注意不要把不同模块的发行版本号强行统一**——例如某些框架的 core 是正式版、starter 是 beta 版，统一写一个属性会解析失败。本项目的三个属性各自对应真实发行版，已实证可解析。

（7）**验收点**

- `mvn -DskipTests compile` 退出码 0；
- `target/classes/me/maiz/prepare/agentscopedemo/AgentscopeDemoApplication.class` 存在；
- 目录骨架与 §三.1（3）一致。

##### 2、步骤 1：登录功能跑通

（1）**目标**

让「谁能用这个助理」有答案：注册/登录、JWT 签发、拦截器保护业务接口。

（2）**现在缺什么**

现在任何人都可以直接调后面的 `/chat`。更要命的是第 2 章讲过的多租户隔离——`RuntimeContext.userId` 得有人提供。如果不知道当前是谁，Agent 就没法把会话存到 `<userId>/<sessionId>/` 下。

（3）**操作**

**先导入数据**（`schema.sql` 是素材，直接拷贝，不需要理解）：

```bash
cp docs/lesson/materials/db/schema.sql src/main/resources/db/
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS agentscope_demo DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_unicode_ci;"
mysql -u root -p agentscope_demo < src/main/resources/db/schema.sql
```

这个文件做三件事：建 `sys_user` 表、插入默认管理员 `admin / admin123`（BCrypt 哈希）、建 `bidding_notice` 表并插入 20 条公告。验证：

```bash
mysql -u root -p agentscope_demo -e "SELECT COUNT(*) FROM bidding_notice; SELECT username FROM sys_user;"
```

预期：

```text
+----------+
| COUNT(*) |
+----------+
|       20 |
+----------+
+----------+
| username |
+----------+
| admin    |
+----------+
```

> **你会看到 20 条而不是 3 条。这不是错误**，因为教学数据扩充到了 20 条、覆盖 16 个地域，专门用来演示「任务涉及 3 个以上项目」时触发计划模式。

下面 13 个文件请逐个新建。**每个文件都给全文**，包名统一 `me.maiz.prepare.agentscopedemo`。

**文件 1：`domain/SysUser.java`**

```java
package me.maiz.prepare.agentscopedemo.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String password;

    private String nickname;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
```

**文件 2：`mapper/UserMapper.java`**

```java
package me.maiz.prepare.agentscopedemo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import me.maiz.prepare.agentscopedemo.domain.SysUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
}
```

**文件 3：`dto/LoginRequest.java`**

```java
package me.maiz.prepare.agentscopedemo.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank String username,
        @NotBlank String password
) {
}
```

**文件 4：`dto/RegisterRequest.java`**

```java
package me.maiz.prepare.agentscopedemo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(max = 64) String username,
        @NotBlank @Size(min = 6, max = 64) String password,
        @Size(max = 64) String nickname
) {
}
```

**文件 5：`dto/AuthResponse.java`**

```java
package me.maiz.prepare.agentscopedemo.dto;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresIn,
        Long userId,
        String username,
        String nickname
) {
}
```

**文件 6：`dto/UserInfo.java`**

```java
package me.maiz.prepare.agentscopedemo.dto;

import java.time.LocalDateTime;

public record UserInfo(
        Long id,
        String username,
        String nickname,

        LocalDateTime createdAt
) {
}
```

**文件 7：`exception/AuthException.java`**

```java
package me.maiz.prepare.agentscopedemo.exception;

public class AuthException extends RuntimeException {

    public AuthException(String message) {
        super(message);
    }
}
```

**文件 8：`exception/GlobalExceptionHandler.java`**

```java
package me.maiz.prepare.agentscopedemo.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<Map<String, String>> handleAuthException(AuthException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }
}
```

**文件 9：`security/JwtTokenProvider.java`**（负责：签发 / 校验 token）

```java
package me.maiz.prepare.agentscopedemo.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Component
public class JwtTokenProvider {

    private static final String CLAIM_USER_ID = "userId";

    private final SecretKey key;
    private final long expirationMs;

    public JwtTokenProvider(@Value("${jwt.secret}") String secret,
                            @Value("${jwt.expiration-ms}") long expirationMs) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
    }

    public String generateToken(Long userId, String username) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(expirationMs)))
                .signWith(key)
                .compact();
    }

    public String getUsername(String token) {
        return parseClaims(token).getSubject();
    }

    public Long getUserId(String token) {
        Object value = parseClaims(token).get(CLAIM_USER_ID);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            return Long.valueOf(text);
        }
        return null;
    }

    public boolean isValid(String token) {
        try {
            Claims claims = parseClaims(token);
            return claims.getSubject() != null && claims.get(CLAIM_USER_ID) != null;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long getExpirationMs() {
        return expirationMs;
    }
}
```

> `Keys.hmacShaKeyFor` 要求密钥至少 32 字节，这就是 `application.yml` 里那串默认值写得那么长的原因。**改成短字符串会在启动时抛 `WeakKeyException`**，不是代码 bug。

**文件 10：`service/AuthService.java`**

```java
package me.maiz.prepare.agentscopedemo.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import me.maiz.prepare.agentscopedemo.domain.SysUser;
import me.maiz.prepare.agentscopedemo.dto.AuthResponse;
import me.maiz.prepare.agentscopedemo.dto.LoginRequest;
import me.maiz.prepare.agentscopedemo.dto.RegisterRequest;
import me.maiz.prepare.agentscopedemo.exception.AuthException;
import me.maiz.prepare.agentscopedemo.mapper.UserMapper;
import me.maiz.prepare.agentscopedemo.security.JwtTokenProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Transactional
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final JwtTokenProvider jwtTokenProvider;

    public AuthService(UserMapper userMapper, JwtTokenProvider jwtTokenProvider) {
        this.userMapper = userMapper;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    public void register(RegisterRequest request) {
        Long count = userMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("用户名已存在");
        }

        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname());
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);
    }

    public AuthResponse login(LoginRequest request) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new AuthException("用户名或密码错误");
        }

        String token = jwtTokenProvider.generateToken(user.getId(), user.getUsername());
        return new AuthResponse(token, "Bearer", jwtTokenProvider.getExpirationMs(),
                user.getId(), user.getUsername(), user.getNickname());
    }
}
```

**文件 11：`interceptor/JwtInterceptor.java`**（负责：把 userId 写进 request，供 `ReqUtil` 取用）

```java
package me.maiz.prepare.agentscopedemo.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import me.maiz.prepare.agentscopedemo.security.JwtTokenProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

@Component
public class JwtInterceptor implements HandlerInterceptor {

    public static final String CURRENT_USER = "currentUser";
    public static final String CURRENT_USER_ID = "currentUserId";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;

    public JwtInterceptor(JwtTokenProvider jwtTokenProvider) {
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length());
            if (jwtTokenProvider.isValid(token)) {
                request.setAttribute(CURRENT_USER, jwtTokenProvider.getUsername(token));
                request.setAttribute(CURRENT_USER_ID, jwtTokenProvider.getUserId(token));
                return true;
            }
        }

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"未登录或 token 无效\"}");
        return false;
    }
}
```

**文件 12：`config/WebConfig.java`**（负责：哪些路径要登录）

```java
package me.maiz.prepare.agentscopedemo.config;

import me.maiz.prepare.agentscopedemo.interceptor.JwtInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final JwtInterceptor jwtInterceptor;

    public WebConfig(JwtInterceptor jwtInterceptor) {
        this.jwtInterceptor = jwtInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/api/**", "/chat", "/chat/**", "/session", "/session/**")
                .excludePathPatterns(
                        "/api/auth/register",
                        "/api/auth/login");
    }
}
```

> 注意静态页面 `/login.html`、`/chat.html`、`/chatStream.html` **不在拦截范围**——否则登录页自己都打不开。前端拿到 token 后自己存进 `localStorage`，请求时带 `Authorization: Bearer ...`。

**文件 13：`controller/AuthController.java`**

```java
package me.maiz.prepare.agentscopedemo.controller;

import jakarta.validation.Valid;
import me.maiz.prepare.agentscopedemo.domain.SysUser;
import me.maiz.prepare.agentscopedemo.dto.AuthResponse;
import me.maiz.prepare.agentscopedemo.dto.LoginRequest;
import me.maiz.prepare.agentscopedemo.dto.RegisterRequest;
import me.maiz.prepare.agentscopedemo.dto.UserInfo;
import me.maiz.prepare.agentscopedemo.interceptor.JwtInterceptor;
import me.maiz.prepare.agentscopedemo.mapper.UserMapper;
import me.maiz.prepare.agentscopedemo.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final UserMapper userMapper;

    public AuthController(AuthService authService, UserMapper userMapper) {
        this.authService = authService;
        this.userMapper = userMapper;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request) {
        authService.register(request);
        return ResponseEntity.ok(Map.of("message", "注册成功"));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserInfo me(@RequestAttribute(JwtInterceptor.CURRENT_USER_ID) Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        }
        return new UserInfo(user.getId(), user.getUsername(), user.getNickname(), user.getCreatedAt());
    }
}
```

（4）**运行**

```bash
mvn -DskipTests compile
mvn spring-boot:run
```

另开一个终端：

```bash
# 1) 登录
curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}'

# 2) 不带 token 访问被保护的路径
curl -s -i http://localhost:8087/chat?question=hello

# 3) 带 token 访问
TOKEN=<上一步返回的 token>
curl -s -i -H "Authorization: Bearer $TOKEN" "http://localhost:8087/chat?question=hello&sessionId=s1"
```

（5）**预期结果**

登录返回：

```json
{"token":"eyJhbGciOiJIUzI1NiJ9...","tokenType":"Bearer","expiresIn":86400000,"userId":1,"username":"admin","nickname":"管理员"}
```

不带 token：

```text
HTTP/1.1 401
{"error":"未登录或 token 无效"}
```

带 token 访问 `/chat`：**你会看到 404 或空的错误响应。这不是错误，因为 `ChatController` 要到 `03B` 才写**——拦截器已经放行了，只是还没有接口在处理 `/chat`。这正是「先验证登录，再打通主链路」的意义。

（6）**为什么是这样**

`JwtInterceptor` 把 `userId` 放进 `request.setAttribute`，后面 `ReqUtil.getUserId()` 再从 `RequestContextHolder` 里取。这一跳很关键：**Agent 的会话隔离不依赖前端传 userId**（前端传的可以伪造），而是依赖服务端验过签的 token。

（7）**验收点**

- 登录返回 `token` 且 `userId=1`；
- 不带 token 访问 `/chat` 是 401，不是 404；
- 带 token 不是 401（404 允许）；
- `mysql -u root -p agentscope_demo -e "SELECT COUNT(*) FROM bidding_notice;"` 返回 20。

##### 3、步骤 2：前端预置

（1）**目标**

把 4 个页面放进 `static/`，让浏览器有地方可点。

（2）**现在缺什么**

后端能返回 JSON，但课堂上需要一个能看见「工具卡片、确认卡、过程栏」的界面。

（3）**操作**

> **以下文件是素材，直接拷贝，不需要理解**：`static/index.html`、`static/login.html`、`static/chat.html`、`static/chatStream.html`。理由：这一章教的是后端 Agent 装配与事件流，前端只是显示器；`chatStream.html` 有 57 KB，手抄两小时、抄错一个括号就会卡住整章。

```bash
cp -r docs/lesson/materials/static/. src/main/resources/static/
```

复制后确认：

```bash
ls -l src/main/resources/static/
```

预期 4 个文件：`chat.html`、`chatStream.html`、`index.html`、`login.html`。

页面分工（**这部分要理解**）：

| 页面 | 作用 |
|---|---|
| `index.html` | 跳板：有 `authToken` 就跳 `chat.html`，否则跳 `login.html` |
| `login.html` | 登录/注册；成功后把 token 存进 `localStorage.authToken` |
| `chat.html` | 非流式聊天页（早期版本，保留作对照） |
| `chatStream.html` | **主页面**：流式聊天；`?mode=harness` 切到 Harness 任务，右侧过程栏显示工具/思考事件 |

（4）**运行**

重启应用（或 `mvn spring-boot:run` 保持运行），浏览器打开：

```text
http://localhost:8087/login.html
```

（5）**预期结果**

看到登录框；输入 `admin / admin123` 后跳到 `chat.html`。**此时点发送会失败或没有回复，这不是错误**，因为 `ChatController` 还没写（03B）。

（6）**为什么是这样**

Spring Boot 的 `static/` 目录直接映射为静态资源，不经过 `WebConfig` 的拦截器（路径没匹配 `/api/**`、`/chat**` 等）。所以登录页可以先于后端接口存在。

（7）**验收点**

- `http://localhost:8087/` 自动跳到 `login.html`；
- 登录后 `localStorage.authToken` 有值；
- `http://localhost:8087/chatStream.html` 能打开（即使还不能对话）。

##### 4、步骤 3：先做一次「登录 + 隔离」的端到端自检

（1）**目标**

确认登录链路在浏览器与 curl 两条路径都成立，且第二个用户看不到第一个用户的东西（等 03B 的 `/session/list` 落地后再补完整验证）。

（2）**操作**

```bash
# 注册第二个用户
curl -s -X POST http://localhost:8087/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"username":"zhang","password":"zhang123","nickname":"老张"}'

# 用新用户登录
curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"zhang","password":"zhang123"}'
```

（3）**预期结果**

注册返回 `{"message":"注册成功"}`；重复注册同一用户名返回 `400 {"error":"用户名已存在"}`；新用户登录拿到 `userId=2`。

（4）**为什么是这样**

`GlobalExceptionHandler` 把 `IllegalArgumentException` 翻成 400、`AuthException` 翻成 401。`userId` 不同 → 后续 `.agentscope/sessions/1/` 与 `.agentscope/sessions/2/` 是两个目录，这就是多租户隔离的落点。

（5）**验收点**

- 两个用户 `userId` 不同；
- 错误密码返回 401 且信息是「用户名或密码错误」。

#### 四、常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| `WeakKeyException` / 启动时密钥报错 | `jwt.secret` 少于 32 字节 | 换更长的字符串，或用 `JWT_SECRET` 环境变量 |
| `Communications link failure` | MySQL 没起 / 库名密码不对 | `mysql -u root -p -e "show databases;"`；核对 `MYSQL_PASSWORD` |
| `Unknown column 'requirements'` | 没导 schema.sql | 重跑导入命令 |
| 登录 404 | `AuthController` 路径写错 | 应为 `POST /api/auth/login`，类上是 `@RequestMapping("/api/auth")` |
| 页面 404 | 素材没复制到 `static/` | 重跑复制命令并重启 |
| 启动端口被占用 | 8087 被别的进程占 | 改 `application.yml` 的 `server.port`，后续命令同步改 |
| `mvnw` 卡住 | wrapper 下载 / HOME 路径问题 | 一律用系统 `mvn` |

#### 五、本段总结与衔接

##### 1、你已经有什么

```mermaid
flowchart LR
    A["空目录"] --> B["pom + 启动类 + 配置"]
    B --> C["MySQL：sys_user + 20 条公告"]
    C --> D["JWT 登录链路"]
    D --> E["4 个前端页面"]
    E --> F["下一步：领域模型 + 工具 + Agent 装配"]
```

##### 2、重点与难点

**重点**：`userId` 来自验过签的 token，不来自前端；`spring.sql.init.mode` 必须 `never`；配置键与 `@Value` 一一对应。

**难点**：为什么静态页面不能被拦截器拦；为什么空壳阶段的 404 是「对的」。

##### 3、课后作业

（1）**基础题**：画出登录请求从 `AuthController` 到 `MysqlAgentStateStore` 之外（本段只到 `UserMapper`）的完整调用链。

（2）**巩固题**：把端口改成 8090，列出教案里所有需要同步修改的命令。

（3）**进阶题**：给 `WebConfig` 增加 `/actuator/**` 放行规则，说明为什么生产环境不该这么做。

（4）**思考题**：如果前端把 `userId` 也放在请求参数里传过来，后端应该信谁？为什么？

##### 4、配套代码说明

本段落地 4 + 13 = 17 个文件，素材 1 份（schema.sql）+ 4 份（HTML）。下一段 `03B-ReActAgent核心装配.md` 会落地领域模型、4 个工具类、`ChatController`、`AppConfig`、`AgentFactory` 等，并让 `/chat/stream` 真正跑起来。
