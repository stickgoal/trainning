# Project Reactor 学习项目

一个循序渐进、每个知识点都能独立运行的 Reactor Core 学习仓库。
不引入 Spring Boot，专注响应式编程本身：**Mono / Flux → 操作符 → 错误处理 → 背压 → 调度器 → 测试**。

技术栈：Java 17 + Maven + Reactor Core 3.7.19 + JUnit 5 + StepVerifier。

---

## 环境要求与快速开始

需要 JDK 17、Maven 3.6+。依赖已全部本地缓存，可离线运行。

```bash
# 编译并运行全部测试（7 个）
mvn -o clean test

# 运行某个示例：把类名替换成你想学的章节
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.MonoDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.FluxDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.OperatorDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.ErrorHandlingDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.BackpressureDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.SchedulerDemo
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.ColdHotDemo
```

> 也可以用 IDE 直接右键每个类的 `main` 方法运行。pom 中已配置 `-Dfile.encoding=UTF-8`，中文输出正常。

---

## 学习路线（建议按顺序）

| 章节 | 示例类 | 核心知识点 | 一句话要点 |
|---|---|---|---|
| 01 | `MonoDemo` | `just` / `empty` / `fromCallable` / `defer`、三种 subscribe 回调 | 不订阅不执行；`just` 组装时定值，`defer` 订阅时才生成 |
| 02 | `FluxDemo` | `just` / `fromIterable` / `range` / `generate` / `interval` / `take` | Flux 发 0~N 个元素，`interval` 在 parallel 线程运行 |
| 03 | `OperatorDemo` | `map` / `filter` / `flatMap` / `concatMap` / `doOnXxx` / `reduce` | `flatMap` 交错乱序，`concatMap` 严格保序 |
| 04 | `ErrorHandlingDemo` | `onErrorReturn` / `onErrorResume` / `onErrorMap` / `retry` | `onError` 是终止信号，出错后不再发元素 |
| 05 | `BackpressureDemo` | `doOnRequest` / `BaseSubscriber` / `onBackpressureDrop` | 下游 `request(n)` 决定上游发多少，防止慢消费者被压垮 |
| 06 | `SchedulerDemo` | `subscribeOn` / `publishOn` / 各类调度器 | `subscribeOn` 管整条链，`publishOn` 只管其后的操作符 |
| 07 | `ColdHotDemo` | `publish` / `ConnectableFlux` / `refCount` | 冷流每订阅独立一份数据，热流所有订阅者共享 |
| 测试 | `StepVerifierTest` | `expectNext` / `expectError` / 虚拟时间 / 背压验证 | 用声明式序列验证响应式代码，定时任务无需真实等待 |

---

## 核心概念速查

### 三个信号
`onNext`（数据）、`onComplete`（正常结束）、`onError`（异常结束）。
后两者是**终结信号**，互斥且最多一次；一旦发出，序列即结束。

### 组装期 vs 订阅期
调用 `map`、`filter` 等操作符只是**组装**一条流水线，什么都不会发生。
只有调用 `subscribe()` 才触发**订阅**，数据才开始流动。`doOnSubscribe` 可观察这一刻。

### 冷流 vs 热流
- 冷流（just / range / fromCallable）：每次订阅都重新产生一份独立数据。
- 热流（publish / refCount）：所有订阅者共享同一数据源，晚订阅的会错过之前的信号。

### 背压（Backpressure）
Reactive Streams 的核心机制：下游通过 `request(n)` 主动声明需求量，上游按需生产。
常见溢出策略：`onBackpressureBuffer`（缓冲）、`onBackpressureDrop`（丢弃）、`onBackpressureLatest`（只保留最新）。

### 调度器选型
| 调度器 | 适用场景 |
|---|---|
| `parallel()` | CPU 密集计算，固定线程数 = CPU 核数 |
| `boundedElastic()` | 阻塞 I/O（JDBC、同步 HTTP），可伸缩但线程数有上限 |
| `single()` | 严格顺序、单线程复用 |
| `immediate()` | 当前线程，测试常用 |

### 常见坑
- `flatMap` 不保序，需要保序用 `concatMap`。
- `onError` 终止序列，`onErrorReturn` 返回默认值后序列也结束，后续元素不会再来。
- `retry` 会重新订阅，副作用（如日志、RPC）会重复执行，谨慎使用。
- `subscribeOn` 写多个只有最靠近源头的生效；线程切换用 `publishOn` 更直观。

---

## 建议练习

学完示例后，可以自己动手扩展：

1. 在 `MonoDemo` 对比 `fromCallable` 与 `fromRunnable`。
2. 在 `OperatorDemo` 加入 `defaultIfEmpty` / `switchIfEmpty`、`distinct`、`groupBy`。
3. 在 `ErrorHandlingDemo` 实现 `retryWhen` + 指数退避。
4. 在 `BackpressureDemo` 改试 `onBackpressureBuffer` 和 `onBackpressureLatest`。
5. 给每个示例补一个 `StepVerifier` 测试，断言你观察到的行为。

---

## 项目结构

```
src/main/java/com/example/reactive/
├── MonoDemo.java            # 01 Mono 基础与订阅
├── FluxDemo.java            # 02 Flux 创建
├── OperatorDemo.java        # 03 常用操作符
├── ErrorHandlingDemo.java   # 04 错误处理
├── BackpressureDemo.java    # 05 背压
├── SchedulerDemo.java       # 06 线程调度
├── ColdHotDemo.java         # 07 冷流与热流
└── support/Log.java         # 带线程名的日志工具（观察线程切换用）
src/test/java/com/example/reactive/
└── StepVerifierTest.java    # 响应式测试范例（7 个用例）
```
