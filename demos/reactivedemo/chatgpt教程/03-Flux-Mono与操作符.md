# 操作符：把数据转换成业务结果

##### 一、先理解“上游”和“下游”

Reactor 链是一串 Publisher。数据从上游流向下游；每个操作符返回新的 Publisher，不会修改原来的 Publisher。`map` 对每个元素做普通的一对一转换；`flatMap` 把每个值转换成新的 Publisher，再把内部结果摊平成一个流；`filter` 决定元素是否保留。

##### 二、最小闭环：map 与 flatMap 不可互换

```java
Mono<String> id = Mono.just("1001");
Mono<Order> wrong = id.map(this::findOrder); // 如果 findOrder 返回 Mono<Order>，结果是 Mono<Mono<Order>>
Mono<Order> right = id.flatMap(this::findOrder); // 展开内部 Mono
```

编译器类型是很好的老师：遇到 Mono<Mono<T>>，通常需要 flatMap；普通对象转换则用 map。若 map 函数抛异常，异常会成为 onError 信号。

##### 三、常用选择表与实操

| 需求 | 常用操作符 | 关键语义 |
|---|---|---|
| 同步转换一个值 | map | T -> R |
| 根据值启动异步查询 | flatMap | T -> Publisher<R>，结果可能交错 |
| 异步查询但保持源顺序 | flatMapSequential | 并发执行，按源顺序输出 |
| 串行且保序 | concatMap | 前一个内层流完成后再处理下一个 |
| 合并独立 Mono | zip | 全部提供值后组 tuple；空源需特别处理 |
| Flux 收集成列表 | collectList | 等上游结束后一次产出 List |
| 空值兜底 | switchIfEmpty | 为空时切换备用 Publisher |

在订单服务，订单先查，用户与商品查询互不依赖，因此可以 zip；商品项目需要保留输入顺序，所以示例用 concatMap。若使用 flatMap 增加并发，返回顺序可能不同。真实系统可用 `flatMapSequential(repository::item, 8)` 限制并发并保序，数字必须依据下游容量设置。

##### 四、错误与面试题

zip 的某个 Mono 为空时，组合结果可能为空，因此要明确各查询的空值语义。`then` 忽略上游值，只等待完成后启动下一步；不适合还需要前序对象字段的场景。面试题：map/flatMap 的返回类型差异？如何限制 fan-out 并发？如何保证结果顺序？

##### 五、复盘与作业

把商品查询分别改写 concatMap、flatMap、flatMapSequential，使用带延迟的模拟仓储观察输出顺序。提交时注明并发上限、顺序要求和异常处理，不能只说“哪个更快”。
