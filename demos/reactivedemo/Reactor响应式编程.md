### Project Reactor 响应式编程

在前面的课程里，我们写接口、调模型、连数据库，用的都是一种"排队办事"的思路：一行代码没执行完，下一行就得干等。这种写法简单直观，但只要你做过并发稍微多一点的活，就会撞上一堵墙——**每个请求都要线程等着，线程是有限的，请求却是无限的**，并发一上来，线程池就爆了。

这一章要讲的 Reactor，就是专门解决"如何用少量线程扛住大量并发"的。它是 Spring WebFlux 的底层引擎，也是 Java 世界最主流的响应式库。学完这一章，你会掌握一套"组装流水线、按需流动、出错可兜底"的编程模型——并用它把前面写的 DeepSeek 调用，从"一次傻等一个请求"升级成"一次并发处理一批请求"。

<br>

> **本章主线案例**：用 Reactor 异步批量调用 DeepSeek，做一个客服意图分类器。8 条用户输入灌进去，并发分类，最后输出"查询天气 / 查询订单 / 闲聊"。这个案例会贯穿全章，从最小闭环一路长成完整流水线。

<br>

#### 一、为什么需要响应式编程

##### 1、从一个"线程不够用"的翻车现场说起

假设你接了个活：做一个 AI 客服的意图分类接口。用户发一句话，程序调一次 DeepSeek，判断他是查天气、查订单还是闲聊。你按最朴素的方式写：

```java
// 传统写法：一个请求占一个线程，线程在等 API 时空转
public String classify(String input) {
    HttpRequest req = ...;                       // 组装请求
    HttpResponse<String> resp = http.send(req);  // 阻塞：线程在这里干等 1~3 秒
    return parse(resp);                          // 解析返回
}
```

单个请求没问题。但压测一上，问题就来了：假设每次 DeepSeek 调用平均耗时 2 秒，你的服务器线程池只有 200 个线程，那么每秒最多处理 100 个请求。第 101 个请求进来，只能排队；排太久，直接超时。**线程全耗在"等网络返回"上了，CPU 却闲着。**

这就是传统同步阻塞模型的根本矛盾：

```mermaid
flowchart LR
    subgraph 传统阻塞模型
        R1["请求1"] --> T1["线程1<br/>等待API 2秒"]
        R2["请求2"] --> T2["线程2<br/>等待API 2秒"]
        R3["请求3"] --> T3["线程3<br/>等待API 2秒"]
        R4["请求N"] --> T4["线程不够<br/>排队/超时"]
    end
```

##### 2、两条路：加线程，还是换模型

面对这个问题，通常有两条路。我们把它们摊开对比：

| 对比维度 | 传统阻塞（Servlet / 一请求一线程） | 响应式（Reactor / 事件循环） |
|---|---|---|
| 并发模型 | 每个请求独占一个线程 | 少量线程 + 事件回调，线程不干等 |
| 等待 I/O 时 | 线程阻塞挂起，占着资源 | 线程立即释放，回调来了再继续 |
| 线程数 | 随并发量线性增长 | 固定少量线程即可 |
| 资源消耗 | 高并发时内存/上下文切换开销大 | 资源占用稳定 |
| 代码风格 | 顺序、命令式，好写好调试 | 组装、声明式，初学有门槛 |
| 适用场景 | 常规 CRUD、阻塞型驱动 | 高并发 I/O 密集、流式处理 |

一句话概括：**阻塞模型靠"堆人"扛并发，响应式靠"不傻等"扛并发。** 后者在 I/O 密集型场景（调 API、查数据库、读文件）优势尤其明显——而这恰好是我们做 AI 应用的日常。

##### 3、什么是响应式编程：数据流与传播

响应式编程（Reactive Programming）是一种**面向数据流和变化传播**的编程范式。听起来抽象，抓住两个词就行：

（1）**数据流（Stream）**：把一切——一个请求、一批用户输入、一串消息——都看成一条"流动的数据管道"。数据从源头流进来，经过一个个加工站，最后流到消费者手里。

（2）**变化传播（Propagation）**：管道上某个节点一有数据，就自动"流"给下游，不需要你手动一句句调用。你只负责描述"管道怎么接"，数据自己会流动。

用一张图看它的心智模型：

```mermaid
flowchart LR
    S["数据源<br/>用户输入"] --> OP1["map<br/>解析"]
    OP1 --> OP2["filter<br/>过滤"]
    OP2 --> OP3["flatMap<br/>调用API"]
    OP3 --> C["消费者<br/>subscribe"]
    C -.->|"反向：request(n) 请求n个"| OP3
```

注意图中那条**虚线箭头**：数据从上往下流，但需求（背压信号）从下往上传。这种"双向"能力，正是响应式区别于普通流式 API 的关键，我们后面会专门讲。

##### 4、Reactor 与它的两个主角：Mono 和 Flux

**Project Reactor** 是 JVM 上响应式编程的事实标准，是 Spring 官方的选择。它实现了 Reactive Streams 规范，核心就两个类型：

（1）**Mono\<T\>**：代表 **0 或 1 个元素**的异步序列。适合"一次调用返回一个结果"的场景，比如调一次 API、查一条记录。

（2）**Flux\<T\>**：代表 **0 到 N 个元素**的异步序列。适合"一批数据""无限流"的场景，比如批量任务、实时消息。

两者的区别，一张图看清：

```mermaid
flowchart TD
    subgraph Mono["Mono：0或1个元素"]
        M1["①"] -->|"onNext"| M2["消费者"]
        M1 -->|"onComplete"| M2
    end
    subgraph Flux["Flux：0到N个元素"]
        F1["①"] --> F2["②"] --> F3["③"] --> F4["..."] --> FC["消费者"]
        F4 -->|"onComplete"| FC
    end
```

它们共享同一套信号协议，一共三种信号：

（1）**onNext**：传递一个正常数据元素；

（2）**onComplete**：序列正常结束，后面没有数据了；

（3）**onError**：序列异常终止，并携带异常对象。

其中 onComplete 和 onError 是**终结信号**，二者互斥且只会出现一个——要么正常收尾，要么出错终止。这个约定非常重要，后面讲错误处理时会反复用到。

##### 5、为什么要学它：价值与使用场景

什么情况下我们**应该**上 Reactor？看这几个信号：

（1）你的服务大量调用外部 API / 数据库，I/O 等待占了绝大部分时间；

（2）并发量高，线程池频繁打满，加线程已经解决不了问题；

（3）你需要流式处理、背压控制，比如实时推送、大批量数据管道；

（4）你在用 Spring WebFlux、R2DBC、RSocket 这些响应式技术栈。

反过来，如果你只是写简单的 CRUD、追求代码直白好维护，传统的阻塞写法完全够用，不必为了响应式而响应式。**技术选型的第一原则是匹配场景。**

> 记住本章最重要的一句话：**Reactor 不是让单次调用变快，而是让服务器用同样的资源扛住更多并发。**

<br>

#### 二、最小闭环：跑通第一次响应式调用

理解了"为什么"，我们先别急着堆概念。按"先跑通、再优化"的思路，这一节用最短的代码，把一次 DeepSeek 调用装进 Mono 里跑起来，亲手感受 Reactor 的"懒执行"和"订阅触发"。

##### 1、准备环境

本章代码基于 Java 17 + Maven，依赖 Reactor Core 与 Jackson（解析 JSON）。DeepSeek 调用统一走官方 API（OpenAI 兼容接口）：

（1）模型：`deepseek-flash`；

（2）地址：`https://api.deepseek.com`；

（3）密钥：从系统环境变量 `DEEPSEEK_API_KEY` 读取，**绝不写死在代码里**。

```shell
# Windows 终端确认环境变量已配置
echo %DEEPSEEK_API_KEY%
```

> 注意：`deepseek-flash` 是推理模型，思考过程会消耗 token。所以代码里 `max_tokens` 要给足（示例用 800），否则思考还没结束，额度就用光了，`content` 字段会是空的。真正的结果在 `choices[0].message.content`，思考过程在 `reasoning_content`，别取错。

##### 2、一个约定：用 openai 库还是 HTTP 客户端？

教材其他章节的示例代码，多用 Python 的 `openai` 库对接 DeepSeek。但本章是 **Java 技术栈**，`openai` 的 Python 库在这里用不上。按"不支持则按需要生成其他调用代码"的原则，我们采用 Java 17 自带的 `HttpClient` 直接调 DeepSeek 的 OpenAI 兼容接口——协议完全一致（同样的 URL、同样的 Bearer 鉴权、同样的 JSON 结构），只是换了个客户端实现。

这样做还有一个额外好处：HTTP 调用天然是**阻塞**的，正好拿来演示 Reactor 最核心的实践——如何把阻塞调用包成 Mono、并切到正确的线程池。

##### 3、最小闭环：一次调用 = 一个 Mono

新建 `DeepSeekClient.java`，核心是把阻塞的 `http.send()` 装进 `Mono.fromCallable`：

```java
public Mono<String> classify(String userInput) {
    return Mono.fromCallable(() -> doCall(userInput))   // ① 包起来：此刻不会执行
               .subscribeOn(Schedulers.boundedElastic());// ② 切线程：阻塞调用专用线程池
}
```

两行代码，藏着两个关键设计：

（1）**`Mono.fromCallable` = 懒执行**：调用 `classify()` 只是"组装"了一条流水线，HTTP 请求**根本没发出去**。只有下游 `subscribe()` 时，`doCall()` 才会真正执行。这就是响应式和命令式最直观的区别。

（2）**`subscribeOn(boundedElastic())` = 线程隔离**：`HttpClient.send()` 是阻塞方法，如果放在 `parallel` 计算线程上，会堵死整个事件循环。`boundedElastic` 是 Reactor 专门给阻塞任务准备的弹性线程池，用它才安全。

##### 4、订阅：没有 subscribe，一切都不会发生

配套类 `SingleCallDemo` 演示了完整闭环：

```java
DeepSeekClient client = new DeepSeekClient();
Mono<String> result = client.classify("成都今天天气怎么样");

System.out.println("组装完毕，此刻还没有发出任何请求...");

String json = result.block();          // 订阅并等待结果
System.out.println("收到结果: " + json);
```

运行它，输出是：

```text
组装完毕，此刻还没有发出任何请求...
收到结果: {"intent":"查询天气"}
```

这里有个容易踩的坑，值得单独提醒：

> **坑**：如果这里只写 `result.subscribe(...)` 而不 `block()`，你可能什么结果都看不到。因为 HTTP 调用在 `boundedElastic` 线程上**异步**执行，而 `main` 线程会立刻跑完退出，程序跟着结束。`block()` 会阻塞等待结果返回，所以 demo 里能看到输出。但要记住：**`block()` 只适合在 main / 测试里用，业务链路里应保持全异步，滥用 block 会让响应式退化成阻塞式。**

##### 5、小结：组装期 vs 订阅期

这一节我们建立了响应式最重要的时间观：

```mermaid
flowchart LR
    A["组装期<br/>classify()<br/>只是搭管道"] -->|"subscribe() 触发"| B["订阅期<br/>真正发请求<br/>数据开始流动"]
```

（1）**组装期**：调用 `just` / `fromCallable` / `map` 等操作符，只是在描述"数据该怎么流"，什么都不会发生；

（2）**订阅期**：`subscribe()` 一调用，流水线才激活，数据开始流动，信号开始传播。

带着"组装 vs 订阅"这把钥匙，我们进入第三节，把单个调用扩展成批量并发流水线。

<br>

#### 三、主线任务：打造批量意图分类流水线

这一节是本章的核心。我们要把第二节那个"一次一个"的分类器，升级成"一次一批"的并发流水线：**8 条用户输入灌进去，并发调 DeepSeek，解析出意图，最后输出统计结果**。沿途把 Reactor 的主干操作符讲透。

##### 1、整体设计：一条流式流水线

先看全貌。整条流水线的数据流如下：

```mermaid
flowchart TD
    A["Flux.fromIterable<br/>8条用户输入"] --> B["flatMap 并发<br/>concurrency=4"]
    B --> C1["Mono① 调DeepSeek"]
    B --> C2["Mono② 调DeepSeek"]
    B --> C3["Mono③ 调DeepSeek"]
    B --> C4["Mono④ 调DeepSeek"]
    C1 --> D["timeout 超时保护"]
    C2 --> D
    C3 --> D
    C4 --> D
    D --> E["retry 失败重试"]
    E --> F["onErrorResume 兜底"]
    F --> G["map 解析intent"]
    G --> H["doOnNext 打印结果"]
    H --> I["then 汇总完成"]
```

一句话串起来：**数据源 → 并发调用 → 容错 → 解析 → 输出**。下面是完整代码，我们逐段拆解。

##### 2、完整代码：ReactivePipelineDemo

```java
Flux.fromIterable(INPUTS)                       // 1. 数据源：8 条输入
        .flatMap(input -> client.classify(input) // 2. 并发调用
                        .timeout(Duration.ofSeconds(25))   // 3. 超时保护
                        .retry(1)                          // 4. 失败重试 1 次
                        .onErrorResume(e -> Mono.just("{...}"))  // 5. 兜底
                        .map(ReactivePipelineDemo::extractIntent) // 6. 解析
                        .map(intent -> input + "  ==>  " + intent),
                4)                                         // 并发上限 = 4
        .doOnNext(line -> System.out.println("[结果] " + line)) // 7. 观测
        .then()                                            // 8. 只关心完成
        .doOnSuccess(v -> System.out.println("全部完成"))
        .block();
```

##### 3、数据源：Flux.fromIterable

`Flux.fromIterable(INPUTS)` 把一个 `List<String>` 变成一条 Flux 数据流。它**按需**推送元素——下游要一个，它给一个，不会一股脑全倒出来。这是背压的基础。

除了 `fromIterable`，常用的创建方式还有：

（1）`Flux.just(a, b, c)`：直接列举几个元素；

（2）`Flux.range(1, 100)`：生成 1~100 的整数序列；

（3）`Flux.interval(Duration.ofSeconds(1))`：每隔 1 秒发一个递增序号，适合定时任务。

##### 4、并发的核心：flatMap

`flatMap` 是整条流水线的引擎，它的作用是**把每个元素变成一个 Mono/Flux，再把这些流"打平"合并成一条流**：

```mermaid
flowchart TD
    A["Flux: 输入1, 输入2, 输入3"] --> B["flatMap"]
    B --> M1["输入1 → Mono ①"]
    B --> M2["输入2 → Mono ②"]
    B --> M3["输入3 → Mono ③"]
    M1 --> C["合并后的 Flux<br/>结果交错到达"]
    M2 --> C
    M3 --> C
```

关键在第二个参数 `4`——**并发上限**。它表示"同一时刻最多有 4 个内部流在跑"。这既是并发控制，也是背压思想的体现：

（1）不写这个参数，默认并发度很高，8 个请求同时打出去，可能触发限流；

（2）写成 4，则先发 4 个，其中一个完成、腾出名额，才发下一个；

（3）实测输出里，`[发出]` 和 `[结果]` 交错出现，正是这个"腾挪"过程的可视化。

> **flatMap vs map**：如果转换是同步、一对一的，用 `map`；如果转换本身是异步的（返回一个 Mono），用 `flatMap`。调 API 显然是异步，所以用 flatMap。

##### 5、容错三件套：timeout / retry / onErrorResume

网络调用不可靠，Reactor 把容错做成了一条"可组合的链条"：

（1）**`timeout(25s)`**：单条调用超过 25 秒就中断，防止某个请求把整条流水线拖死；

（2）**`retry(1)`**：失败后重新订阅一次（注意：会重新发 HTTP 请求）。幂等的查询类调用适合重试，写入类调用要谨慎；

（3）**`onErrorResume(...)`**：重试仍失败，就返回一条兜底数据，让流水线继续走下去，而不是整体崩掉。

三者的执行顺序，就是它们在链上的排列顺序：

```mermaid
flowchart LR
    A["调用"] --> B{"成功?"}
    B --"是"--> Z["返回结果"]
    B --"否/超时"--> C["retry 重试1次"]
    C --> D{"成功?"}
    D --"是"--> Z
    D --"否"--> E["onErrorResume<br/>返回兜底值"]
    E --> Z
```

##### 6、解析与观测：map 与 doOnNext

（1）**`map(extractIntent)`**：对每条 JSON 结果做同步转换，用 Jackson 读出 `intent` 字段；

（2）**`doOnNext(...)`**：纯粹的"副作用观察点"，打印每条结果，**不改变数据流本身**。它是调试响应式链路的利器——想看某个环节的数据，插一个 `doOnNext` 就行。

类似的观测操作符还有 `doOnSubscribe`（订阅时）、`doOnError`（出错时）、`doOnComplete`（完成时）。

##### 7、收尾：then 与 block

（1）**`then()`**：丢弃前面所有的元素，只保留完成信号——当我们只关心"全都跑完了没"时用它；

（2）**`doOnSuccess`**：在计算总耗时时打印汇总；

（3）**`block()`**：在 main 方法末尾阻塞等待整条流水线结束。再次强调，这是 demo 的权宜之计，业务代码里应交给框架去订阅。

##### 8、主线任务：跑起来，读懂输出

运行 `ReactivePipelineDemo`（确保已配置 `DEEPSEEK_API_KEY`）：

```shell
mvn -o exec:exec -Dexec.mainClass=com.example.reactive.ai.ReactivePipelineDemo
```

预期输出（耗时与结果顺序因网络和模型而异）：

```text
[发出] 成都今天天气怎么样
[发出] 我的订单到哪了
[发出] 你好呀
[发出] 帮我看看北京明天会不会下雨
[结果] 我的订单到哪了  ==>  查询订单
[发出] 谢谢你的帮助
[结果] 成都今天天气怎么样  ==>  查询天气
[结果] 你好呀  ==>  闲聊
...
全部完成，耗时 2895 ms
```

**主线任务**：读懂这段输出，并回答三个问题——

（1）为什么 `[发出]` 只有 4 条就停了，需要等 `[结果]` 出现才继续？（提示：并发上限）

（2）为什么 `[结果]` 的顺序和 `[发出]` 不一致？（提示：flatMap 不保序）

（3）8 条调用串行大约要 16 秒，这里只用了约 3 秒，并发带来了几倍提升？

能把这三个问题讲清楚，这一章的主干你就掌握了。

<br>

#### 四、进阶：背压、调度、测试与常见坑

第三节的流水线已经能用了。这一节我们补齐三个工程化的关键点——背压、线程调度、响应式测试，再聊聊面试常问的坑。

##### 1、背压：让下游掌握节奏

回看第一章那张图里的虚线箭头：数据从上往下流，**需求信号从下往上传**。这个反向机制就叫**背压（Backpressure）**——下游通过 `request(n)` 告诉上游"我只要 n 个，别发多了"。

```mermaid
flowchart LR
    P["生产者<br/>Flux"] -->|"onNext 数据"| S["消费者<br/>Subscriber"]
    S -.->|"request(3) 我只要3个"| P
```

为什么需要它？想象上游每秒产 10000 条、下游每秒只能处理 100 条，没有背压的话，下游会被数据淹没、内存溢出。有了背压，下游按自己的处理能力"要货"，上游按需生产，系统就不会崩。

我们代码里的 `flatMap(input -> ..., 4)` 的并发上限，本质上就是一种背压应用：下游限制了同时在途的请求数。

（1）`onBackpressureBuffer()`：存不下的先缓存起来（有内存风险，要设容量）；

（2）`onBackpressureDrop()`：处理不过来就丢弃；

（3）`onBackpressureLatest()`：只保留最新的一条。

##### 2、线程调度：subscribeOn 与 publishOn

这是面试高频考点，也是实际开发最容易搞错的地方。Reactor 提供了几个调度器：

| 调度器 | 用途 |
|---|---|
| `Schedulers.parallel()` | CPU 密集型计算，线程数 = CPU 核数 |
| `Schedulers.boundedElastic()` | 阻塞型任务（HTTP、JDBC、文件 I/O），可伸缩 |
| `Schedulers.single()` | 单线程，需要严格顺序时用 |
| `Schedulers.immediate()` | 就在当前线程执行 |

两个切换线程的操作符，区别是核心：

（1）**`subscribeOn`**：指定**订阅发生在哪个线程**，对整条链的上游生效。写多个只有第一个生效。我们的 `DeepSeekClient` 用它把阻塞调用切到 `boundedElastic`；

（2）**`publishOn`**：指定**它之后的操作符在哪个线程执行**，可以写多个，每写一次就切一次线程。

用一张图看两者作用范围：

```mermaid
flowchart LR
    A["上游<br/>subscribeOn 在这里生效"] --> B["publishOn ①"]
    B --> C["中间操作符<br/>在①的线程"]
    C --> D["publishOn ②"]
    D --> E["下游操作符<br/>在②的线程"]
```

> **实践口诀**：阻塞调用用 `subscribeOn(boundedElastic())` 包住源头；需要切换后续处理线程时用 `publishOn`。千万别在 `parallel()` 线程上做阻塞 I/O。

##### 3、响应式测试：StepVerifier

响应式代码是异步的，用传统 `assertEquals` 很难测。Reactor 官方提供了 `StepVerifier`，用"声明期望的信号序列"的方式来测：

```java
StepVerifier.create(Flux.just(1, 2, 3).map(n -> n * 2))
        .expectNext(2)      // 期望第一个元素是 2
        .expectNext(4)
        .expectNext(6)
        .verifyComplete();  // 期望正常结束
```

它的几个常用能力：

（1）`expectNext(...)`：逐个断言元素；

（2）`expectError()` / `expectErrorMessage(...)`：断言错误信号；

（3）`withVirtualTime(...)`：虚拟时间，让 `interval` 这种定时任务**瞬间**测完，不用真的等；

（4）`thenRequest(n)`：验证背压交互。

##### 4、常见坑与面试题

（1）**"组装了 Mono，为什么没发出请求？"** —— 忘了订阅。Reactor 是懒执行的，没有 `subscribe()` 或 `block()`，什么都不会发生。

（2）**"flatMap 和 concatMap 有什么区别？"** —— `flatMap` 并发、不保序；`concatMap` 逐个订阅、严格保序。要顺序用 concatMap，要性能用 flatMap。

（3）**"subscribeOn 写了很多个，为什么没用？"** —— 只有最靠近数据源（最上游）的那个 `subscribeOn` 生效；要分段切线程用 `publishOn`。

（4）**"block() 能不能用在业务代码里？"** —— 尽量不要。它会阻塞线程，抵消响应式优势，还可能在某些调度器上抛异常。只在 main、测试、或集成非响应式代码时用。

（5）**"什么是背压，为什么需要它？"** —— 下游通过 request(n) 反向控制上游的生产速率，防止快速生产者压垮慢速消费者。

（6）**"deepseek-flash 返回 content 为空怎么办？"** —— 它是推理模型，思考过程会吃掉 token。把 `max_tokens` 调大，结果取 `choices[0].message.content`，而不是 `reasoning_content`。

<br>

#### 五、总结与作业

##### 1、本章知识地图

一条主线，把本章串起来：

```mermaid
flowchart LR
    A["痛点<br/>阻塞等待 线程打满"] --> B["响应式<br/>数据流 + 懒执行"]
    B --> C["两个主角<br/>Mono 0~1 / Flux 0~N"]
    C --> D["核心操作<br/>map转换 flatMap并发<br/>filter过滤"]
    D --> E["工程化<br/>背压 调度 容错 测试"]
    E --> F["产出<br/>并发批量分类流水线"]
```

核心就一句话：**Reactor 让你用"组装流水线"的方式描述异步逻辑，用少量线程、按需流动地扛住高并发。**

##### 2、重点与难点

**重点**（必须掌握）：

（1）Mono 与 Flux 的区别，以及"组装期 vs 订阅期"的时间观；

（2）`flatMap` 并发与 `concurrency` 上限，这是主线任务的核心；

（3）容错三件套：`timeout` → `retry` → `onErrorResume` 的顺序与作用。

**难点**（多琢磨）：

（1）背压的双向数据流：数据向下、需求向上；

（2）`subscribeOn` 与 `publishOn` 的作用范围差异；

（3）为什么阻塞调用必须切到 `boundedElastic`，而不能留在 `parallel`。

##### 3、课后作业

（1）**基础题**：跑通 `SingleCallDemo` 和 `ReactivePipelineDemo`，回答第三节主线任务的三个问题，并记录两次运行的耗时。

（2）**巩固题**：把流水线里的 `flatMap` 换成 `concatMap`，对比输出顺序和总耗时的变化，用一句话总结两者的取舍。

（3）**进阶题**：给流水线加一个"统计各意图数量"的收尾步骤，用 `collectMap` 或 `groupBy` 输出类似 `{查询天气=3, 查询订单=3, 闲聊=2}` 的结果。

（4）**思考题**：如果把 `concurrency` 从 4 调到 8 或 16，耗时会一直变短吗？什么情况下调大反而有害？（提示：限流、连接数、模型 QPS）

> 本章配套代码位于 `src/main/java/com/example/reactive/ai/`：`DeepSeekClient.java`（Mono 封装）、`SingleCallDemo.java`（最小闭环）、`ReactivePipelineDemo.java`（并发流水线）。已有基础示例（Mono/Flux/操作符/背压/调度器/冷热流）在 `src/main/java/com/example/reactive/` 下，`StepVerifierTest` 在 `src/test/` 下，可对照学习。
