# 第二章：Python 语法基础速览

> 写给能读懂 Java、但还没正经写过 Python 的工程师。
>
> **本章目标**：读完能无障碍阅读并改写本仓库 `examples/` 下的 AI 示例，**并且能独立写出解决日常问题的 Python 脚本**。

---

## 导读

本章解决两件事：

1. **读懂**——把示例里那些"怪语法"逐个拆开，讲到你能自己写。
2. **写出**——给你一套写脚本的固定套路（1.8 节）+ 三个从零到跑的完整脚本（1.9 节）。

组织顺序是：**先换脑子 → 补语法 → 学脚本套路 → 动手写 → 看生态地图 → 查速查表**。

> 阅读建议：时间紧就通读 1.1–1.4 + 1.8，能覆盖八成日常场景；要读框架源码再回头补 1.5–1.7。

### 配套文件

| 文件 | 用途 |
|---|---|
| `python_basics_demo.py` | **纯标准库、零依赖、可直接跑**的语法演示，覆盖本章全部语法点 |
| `scripts_demo/` | **三个可运行的真实脚本**（词频统计 / CSV 报表 / 日志分析），对应 1.8–1.9 节 |
| `examples/` | **本章反复引用的 15 个 AI 示例**（LLM 调用 / LangChain / RAG / MCP / Agent 等），用于读真实代码 |
| 附录 · 语法点覆盖对照表 | 逐条列出"语法点 → 在哪节讲 → 出现在哪个示例文件"，用于自查 |

```bash
python python_basics_demo.py                       # 语法演示，零依赖
python scripts_demo/01_wordcount.py --help         # 脚本实战，零依赖
```

### 三个贯穿本章的心智问题

1. **Python 和 Java 最反直觉的差别是什么？** → 1.1 节
2. **示例里那些怪语法各自是干什么的？** → 1.2–1.7 节 + 1.10 节串讲
3. **怎么写出一个能用的脚本？** → 1.8 节（套路）+ 1.9 节（实战）

> 环境搭建（解释器安装、venv、pip/uv 镜像、LLM API Key、VSCode 配置）见**第一章**。本章直接从语法开始。

---

## 2.1 从 Java 到 Python：先换脑子

### 2.1.1 五个最反直觉的差别

| \# | 差别 | Java 习惯 | Python 现实 |
| --- | --- | --- | --- |
| 1 | **缩进即语法** | 大括号 `{}` 管作用域 | 缩进（4 个空格）管作用域，少/多一个空格就报错 |
| 2 | **动态类型 + 可选类型提示** | `String s = "x";` 必须声明 | `s = "x"` 也能跑；但建议写 `s: str = "x"` |
| 3 | **一切皆对象** | 基本类型 `int` 不是对象 | 连 `int`、`function` 都是对象，可以当变量传来传去 |
| 4 | **没有访问修饰符** | `private/public/protected` | 靠约定：`_name` 表示"私有"（单下划线），并不强制 |
| 5 | **鸭子类型** | 靠 `implements` 接口 | "长得像就行"（Protocol，见 1.5.5），不强制继承 |

**最重要的第一条**：Python 用缩进划分代码块，不要画蛇添足加分号，也不要用大括号。

```python
# Java: if (x > 0) { System.out.println("正"); }
if x > 0:
    print("正")          # 缩进 4 空格，属于 if 块
print("这行不在 if 里")   # 退回原缩进，if 结束
```

### 2.1.2 模块入口 `if __name__ == "__main__"`

Java 的 `public static void main` 对应 Python 的这个固定写法：

```python
def main() -> None:
    print("Hello, Python")

if __name__ == "__main__":
    main()
```

规则只有两条：

- 直接 `python xxx.py` 运行时，`__name__` 等于 `"__main__"`，里面的代码执行；
- 被 `import` 进别的文件时，`__name__` 是模块名，里面的代码**不执行**（避免 import 就自动跑副作用）。

> **写脚本必记**：所有脚本都这么开头。它是脚本的"入口约定"，也让脚本能被别的代码安全复用。

### 2.1.3 import 体系

Java 的 `import com.foo.Bar;` 对应 Python 的四种写法：

```python
import os                          # 整模块导入，用 os.getenv(...)
from os import getenv             # 只导入某个名字，直接用 getenv(...)
from dataclasses import dataclass, field   # 一次导入多个
import os as operating_system      # 起别名（长模块名常用）
```

> 关键认知：**模块 = 一个 .py 文件；包 = 一个目录**（目录里通常有 `__init__.py`）。
> `from langchain_core.tools import tool` 就是"从 langchain_core 包的 tools 模块导入 tool"。

### 2.1.4 注释与 docstring

```python
# 这是单行注释（类比 Java 的 //）

"""这是文档字符串（docstring），写在文件/函数/类开头，
用三引号。它不是普通注释，会被工具读取（IDE 悬浮提示、help() 都靠它）。
示例里 @tool 就是把 docstring 当"工具说明"发给 LLM。"""
```

---

## 2.2 变量、类型与数据结构

### 2.2.1 变量与类型提示

```python
x = 10          # 不声明类型也能用（动态类型）
x = "hi"        # 甚至可以换成字符串——Java 不允许，Python 允许

# 但请养成写类型提示的习惯，读起来和 Java 一样清楚：
count: int = 5
name: str = "张三"
price: float = 9.9
active: bool = True
```

函数返回类型用 `->`：

```python
def add(a: int, b: int) -> int:
    return a + b
```

> Java 类比：`public int add(int a, int b)`。`x: int = 5` ≈ `int x = 5;`。
> Python 的类型提示**运行时不做强制检查**，但 IDE 补全和静态检查器（mypy）会受益。

### 2.2.2 基础类型

| Python | ≈ Java | 说明 |
| --- | --- | --- |
| `int` | `long` | 任意精度，不会溢出 |
| `float` | `double` | 浮点 |
| `str` | `String` | 不可变 |
| `bool` | `boolean` | `True`/`False`（首字母大写） |
| `None` | `null` | 但它是**单例**，判断用 `is None` 而非 `== None` |

```python
n: None = None
if n is None:          # 正确写法
    print("是空")
```

> 判断"有没有值"一律用 `is None` / `is not None`，这是 Python 的强约定（`==` 可能被对象自定义的比较逻辑干扰）。

### 2.2.3 字符串

```python
name = "张三"

# f-string：把变量塞进 {}，类比 String.format
print(f"{name} 今年 {2026 - 1990} 岁")

# f-string 里能放任意表达式，包括三元运算符
ok = True
print(f"结果: {'成功' if ok else '失败'}")

# 原始字符串 r"..."：反斜杠不转义，写正则/Windows 路径必备
import re
pattern = r"\d{3}-\d{4}"      # 如果是普通字符串要写成 "\\d"

# 多行字符串：用三引号，常用来写 prompt / SQL
prompt = """
你是一位助手。
请回答用户的问题。
"""
```

**最常用的字符串方法**（写脚本几乎天天用）：

```python
s = "  Hello, World  "
s.strip()                 # 去首尾空白 -> "Hello, World"
s.strip().split(",")      # 切分 -> ["Hello", " World"]
"-".join(["a", "b"])      # 拼接 -> "a-b"
"abc".upper()             # 转大写
"abc".startswith("ab")    # 前缀判断
"a,b,c".replace(",", ";") # 替换
```

### 2.2.4 容器四件套：list / tuple / dict / set

```python
# list ≈ Java List/ArrayList（可变、可混合类型）
items: list = [1, "二", 3.0]
items.append("四")                 # ≈ List.add

# 泛型容器写法（Python 3.9+），强烈推荐
names: list[str] = ["Alice", "Bob"]                     # ≈ List<String>
messages: list[dict] = [{"role": "user", "content": "你好"}]  # ≈ List<Map>

# tuple ≈ 不可变数组，也常当"轻量 record"
point: tuple = (10, 20)

# 元组解包：一次给多个变量赋值（Java 没有这种写法）
major, minor = (3, 12)
print(f"{major}.{minor}")

# 元组可逐个元素比较，常用来做版本判断
if (major, minor) >= (3, 10):
    print("满足 3.10+")

# dict ≈ Java Map
scores: dict[str, int] = {"Alice": 90, "Bob": 80}
scores["Cindy"] = 85                          # map.put
print(scores.get("David", 0))                 # 带默认值取值，map.get(k, default)

# set ≈ Java HashSet，去重
tags: set = {"java", "python", "java"}        # 结果只有两个元素
```

**dict 和 set 是写脚本的主力**，常用操作值得记牢：

```python
d = {"a": 1, "b": 2}

d.keys()                    # 所有键
d.values()                  # 所有值
d.items()                   # 键值对（遍历用）
d.get("c", 0)               # 取不到返回默认值，避免 KeyError
"a" in d                    # 键是否存在（O(1)）

# 计数：defaultdict 是统计类脚本的标配
from collections import Counter, defaultdict
print(Counter(["a", "b", "a"]))          # Counter({'a': 2, 'b': 1}) —— 词频统计一行搞定
```

> **选型速记**：需要顺序和可变 → `list`；需要不可变/当 key → `tuple`；需要按下标取 → `dict`；需要去重或集合运算 → `set`。

### 2.2.5 类型注解：够用就行

上面已经讲了日常够用的绝大部分。这里补三点，剩下的进阶特性（泛型、overload 等）给一张速查表，**用到再查**。

**① 可选与联合类型**（Python 3.10+ 用 `|`）：

```python
def find(name: str) -> str | None:      # 可能返回 None
    ...

mode: Literal["read", "write"] = "read"        # 只能是这几个字面量之一（≈ 枚举）
cb: Callable[[int, int], int] = add            # 函数类型（≈ 函数式接口）
anything: Any = 123                            # 放弃检查，尽量少用（会“传染”）
```

**② 容器参数优先用抽象类型**（≈ 面向接口而非实现）：

```python
from collections.abc import Sequence, Mapping

def total(xs: Sequence[int]) -> int:      # list、tuple 都能传
    return sum(xs)

def sum_scores(scores: Mapping[str, int]) -> int:
    return sum(scores.values())
```

**③ 一张表覆盖进阶类型**（读框架源码时会对上号）：

| 写法 | 作用 | Java 类比 |
| --- | --- | --- |
| `TypeVar("T")` + `Generic[T]` | 泛型，保证"进什么出什么" | `<T>` |
| `Protocol` | 结构化接口，不继承也算实现 | `interface`（更松） |
| `TypedDict` | 给 dict 标注固定键结构 | record / 已知字段的 Map |
| `Final` | 常量，检查器阻止重新赋值 | `final` |
| `@overload` | 声明多种调用形态（只给检查器看） | 方法重载签名 |
| `Annotated[T, meta]` | 给类型挂元数据（FastAPI/Pydantic 核心机制） | 注解 + 元数据 |
| `TYPE_CHECKING` | 只在检查期导入，避免循环依赖 | 前向声明 |

> 一句话：**注解是给人和工具看的，运行时不拦你。**写脚本时用 `list[str]`、`dict[str, int]`、`X | None` 就够；要给别人当库用，再上 mypy。

**Pydantic 补充**：需要"运行时也校验"时用 Pydantic（FastAPI 章节大量使用）。

```python
from pydantic import BaseModel, ValidationError

class User(BaseModel):
    id: int
    name: str
    email: str | None = None

try:
    User(id="not-an-int", name="Bob")   # 构造时就校验，抛 ValidationError
except ValidationError as e:
    print(type(e).__name__)
```

> `TypedDict` 只管检查期结构，`Pydantic` 管运行时校验 + 自动转换 + 序列化。内部传递用前者更轻，对外接口用后者更严。

### 2.2.6 可变默认参数的坑

```python
# 危险写法：默认参数在函数定义时只创建一次，所有调用共享同一个 list
def bad(x=[]):
    x.append(1)
    return x
bad()   # [1]
bad()   # [1, 1]  ← 陷阱！第二次调用还在用同一个 list

# 正确写法：用 None 占位，函数内新建
def good(x=None):
    if x is None:
        x = []
    x.append(1)
    return x
```

这正是 `@dataclass` 里必须写 `field(default_factory=list)` 的原因（见 1.5.6）。

---

## 2.3 控制流与集合变换

### 2.3.1 if / elif / else

```python
n = 7
if n > 10:
    desc = "大"
elif n > 5:        # 注意是 elif，不是 else if
    desc = "中"
else:
    desc = "小"

# 三元表达式（≈ Java 的 ? :）
label = "偶" if n % 2 == 0 else "奇"
```

### 2.3.2 for 循环家族

```python
for fruit in ["苹果", "香蕉"]:      # 直接遍历（≈ 增强 for）
    print(fruit)

for i in range(1, 4):              # 1, 2, 3（左闭右开，≈ IntStream.range）
    print(i)

for idx, fruit in enumerate(["苹果", "香蕉"], 1):   # 同时拿索引和值（从 1 编号）
    print(idx, fruit)

for k, v in zip(["a", "b"], [1, 2]):                # 并行遍历多个序列
    print(k, v)

if "python" in tags:               # 成员判断（≈ contains）
    print("包含")

while True:                        # 无限循环 + break（脚本里常用来"重试/轮询"）
    break
```

> 没有 `for (int i = 0; i < n; i++)`——Python 只遍历"可迭代对象"。需要下标就用 `enumerate`，需要并行就 `zip`。

### 2.3.3 推导式（本章最该掌握的一节）

推导式是 Python 的灵魂语法，相当于 Java 的 Stream 但更短。**写脚本时数据清洗九成靠它。**

```python
nums = [1, 2, 3, 4, 5]

# 列表推导：变换 + 收集，≈ stream().map().collect(toList())
squares = [x * x for x in nums]                 # [1, 4, 9, 16, 25]

# 带过滤，≈ stream().filter().collect()
evens = [x for x in nums if x % 2 == 0]         # [2, 4]

# 字典推导
upper_map = {k: k.upper() for k in ["a", "b"]}  # {'a': 'A', 'b': 'B'}

# 集合推导
unique_lens = {len(w) for w in ["hi", "hello", "hi"]}   # {2, 5}

# 生成器表达式：(...) 不立即算，按需产出，省内存
gen = (x * x for x in nums)
```

**实战三连**（这三行覆盖了日常数据清洗的大半）：

```python
rows = [{"name": "Alice", "age": 17}, {"name": "Bob", "age": 20}]

# 过滤 + 提取字段
adults = [r["name"] for r in rows if r["age"] >= 18]        # ['Bob']

# 排序（key 是排序依据，reverse 降序）
by_age = sorted(rows, key=lambda r: r["age"], reverse=True)

# 分组（按字段聚合，很常用）
from collections import defaultdict
by_first = defaultdict(list)
for r in rows:
    by_first[r["name"][0]].append(r)
```

### 2.3.4 异常处理 try / except / raise

```python
def divide(a: int, b: int) -> float:
    if b == 0:
        raise ValueError("除数不能为 0")   # raise ≈ throw
    return a / b

try:
    divide(1, 0)
except ValueError as e:                     # except ... as e ≈ catch (ValueError e)
    print(f"出错了: {e}")
except (TypeError, KeyError) as e:          # 一次捕获多种
    print(f"类型/键错误: {e}")
else:
    print("没出错才执行")                    # 可选分支
finally:
    print("无论成败都执行")                 # ≈ finally
```

**脚本里的实用模式——出错返回兜底值，不让程序崩**：

```python
def to_int(s: str) -> int | None:
    try:
        return int(s)
    except ValueError:
        return None
```

> 两条纪律：① 捕获**具体**异常，别写裸 `except:` 吞掉一切；② 脚本处理外部数据（文件、接口）时，每个不可信输入都要有兜底。

### 2.3.5 with 与资源管理

```python
# 离开 with 块自动 close 文件，不会漏关（≈ Java try-with-resources）
with open("data.txt", "w", encoding="utf-8") as f:
    f.write("内容")
# 到这里 f 已自动关闭，即使中间抛了异常

# 一次开两个
with open("in.txt", encoding="utf-8") as fin, open("out.txt", "w", encoding="utf-8") as fout:
    fout.write(fin.read().upper())
```

> **写脚本第一课**：读文件一律 `encoding="utf-8"`，否则 Windows 上中文必乱码。

需要"进入/退出各做一件事"（比如计时、加锁）时，用 `@contextmanager` 自己造一个：

```python
import time
from contextlib import contextmanager

@contextmanager
def timer(label: str):
    start = time.perf_counter()
    try:
        yield                       # yield 之前 ≈ 进入，之后 ≈ 退出
    finally:
        print(f"{label} 耗时 {time.perf_counter() - start:.3f}s")

with timer("数据处理"):
    total = sum(x ** 2 for x in range(100_000))
```

> 原理：`with` 需要对象实现 `__enter__` / `__exit__`（≈ Java `AutoCloseable.close()`）。`@contextmanager` 把"生成器"自动包装成这样的对象，是九成场景的省事写法。

---

## 2.4 函数

### 2.4.1 定义、默认参数、关键字参数

```python
def greet(name: str, greeting: str = "你好") -> str:   # greeting 有默认值
    return f"{greeting}，{name}"

greet("李四")                       # 用默认 greeting
greet("王五", "Hi")                 # 位置传参
greet(name="赵六", greeting="Yo")   # 关键字传参（顺序可乱，可读性更好）

# 多返回值：实际返回的是 tuple，调用方解包
def min_max(numbers: list[int]) -> tuple[int, int]:
    return min(numbers), max(numbers)

lo, hi = min_max([3, 1, 4, 1, 5])
```

> **脚本里多用关键字参数**：`run(path="a.csv", limit=10)` 比 `run("a.csv", 10)` 好读太多，尤其是布尔参数。

### 2.4.2 `*` 与 `**` 解包

```python
def query(city: str, unit: str = "celsius") -> str:
    return f"{city}({unit})"

args = {"city": "北京", "unit": "celsius"}
query(**args)        # **dict 展开成关键字参数
```

```python
# 定义侧：*args 收位置参数，**kwargs 收关键字参数（写通用包装器必备）
def log_call(func):
    def wrapper(*args, **kwargs):
        print(f"调用 {func.__name__}")
        return func(*args, **kwargs)
    return wrapper

# 解包侧：*list 展开成位置参数
nums = [1, 2, 3]
print(*nums)                    # 等价于 print(1, 2, 3)
merged = {**{"a": 1}, **{"b": 2}}   # 合并 dict -> {'a': 1, 'b': 2}
first, *middle, last = [1, 2, 3, 4, 5]   # 星号解包取中间
```

> 示例 `01_llm_basics.py` 里 `get_weather(**args)` 就是 LLM 返回的参数 dict 直接展开传给工具函数——这是 Agent 调工具的经典写法。

### 2.4.3 lambda 匿名函数

```python
square = lambda x: x * x          # 单表达式，无 return 关键字
square(5)                          # 25
```

实战几乎只用作 `key`：

```python
sorted(rows, key=lambda r: r["age"])                 # 按字段排序
sorted(paths, key=lambda p: p.stat().st_mtime)       # 按修改时间排序
```

> 超过一个表达式就该写 `def`，别硬塞 lambda。

### 2.4.4 函数是一等公民

Python 函数可以像普通变量一样传参、返回、存进容器（Java 要用函数式接口/方法引用）：

```python
from collections.abc import Callable

def apply(data: list[int], fn: Callable[[int], int]) -> list[int]:
    return [fn(x) for x in data]

apply([1, 2, 3], lambda x: x + 1)    # [2, 3, 4]

# 常用场景：把处理步骤做成"可配置的清单"（脚本里很实用）
STEPS: dict[str, Callable[[str], str]] = {
    "strip": str.strip,
    "upper": str.upper,
}
```

这是装饰器（1.5.8）和"把工具函数注册给 LLM"的基础。

### 2.4.5 几个值得早知道的函数工具

```python
from functools import partial, lru_cache

# partial：冻结部分参数，造"专用版本"
def power(base: int, exponent: int) -> int:
    return base ** exponent

square = partial(power, exponent=2)
square(5)                               # 25

# lru_cache：自动缓存（递归/重复计算的救命稻草）
@lru_cache(maxsize=128)
def fib(n: int) -> int:
    return n if n < 2 else fib(n - 1) + fib(n - 2)
```

> 老式的 `map` / `filter` / `reduce` 现在基本被**推导式**取代——`[x*2 for x in nums]` 比 `list(map(lambda x: x*2, nums))` 短且快。遇到旧代码认识即可，自己写优先用推导式。

---

## 2.5 面向对象与抽象

> 写脚本可以不用类；但读 AI 示例必须懂——示例里到处是 `@dataclass`、`ABC`、`Protocol`。

### 2.5.1 类、`__init__`、`self`

```python
class Animal:
    def __init__(self, name: str) -> None:   # 构造器，self 必须显式写（≈ Java 的 this）
        self.name = name
    def speak(self) -> str:
        return f"{self.name} 叫"

Animal("狗").speak()
```

> `self` 不是关键字但约定俗成，相当于 Java 的 `this`，且**必须**作为第一个参数写。

### 2.5.2 继承与多态

```python
class Dog(Animal):
    def speak(self) -> str:        # 重写
        return f"{self.name} 汪汪"

def let_it_speak(a: Animal) -> None:   # 多态：接收父类，实际跑子类
    print(a.speak())

# 调用父类实现
class Puppy(Dog):
    def speak(self) -> str:
        return "（奶声）" + super().speak()
```

### 2.5.3 抽象基类 ABC

```python
from abc import ABC, abstractmethod

class Shape(ABC):
    @abstractmethod
    def area(self) -> float: ...    # ... 是 Ellipsis，表示"留空"，强制子类实现

class Circle(Shape):
    def __init__(self, r: float) -> None:
        self.r = r
    def area(self) -> float:
        return 3.14 * self.r ** 2
```

> 类比 Java `abstract class`。示例 `07_a2a_demo.py`、`11_enterprise_arch.py` 都用 `BaseAgent(ABC)` / `Orchestrator(ABC)` 定义契约。

### 2.5.4 `@property` / `@staticmethod` / `@classmethod`

```python
class User:
    def __init__(self, first: str, last: str) -> None:
        self.first = first
        self.last = last

    @property
    def full_name(self) -> str:     # 调用时不用加 () —— 像访问字段，实际是方法
        return f"{self.first}{self.last}"

user = User("张", "三")
print(user.full_name)               # "张三"


class MathUtil:
    @staticmethod
    def add(x: int, y: int) -> int:     # 不依赖实例，≈ Java static
        return x + y

    @classmethod
    def create(cls) -> "MathUtil":       # 第一个参数是类本身，常用于"备用构造器"
        return cls()
```

> `@property` ≈ getter（Java 里写 `getFullName()`，Python 直接 `user.full_name`）；`@classmethod` 常用于工厂方法。

### 2.5.5 Protocol 与鸭子类型

Java 靠 `implements` 声明接口；Python 更宽松——**只要"长得像"就行**。`Protocol` 让这种"长得像"能被静态检查器识别：

```python
from typing import Protocol

class Logger(Protocol):          # 只要实现了 log 方法，就算 Logger，无需显式继承
    def log(self, msg: str) -> None: ...

class ConsoleLogger:
    def log(self, msg: str) -> None:
        print(msg)

def use(l: Logger) -> None:
    l.log("hi")

use(ConsoleLogger())             # ConsoleLogger 没继承 Logger，但"长得像"就能传
```

> 示例 `11_enterprise_arch.py` 用 `LLMService(Protocol)`、`MemoryService(Protocol)` 定义能力层接口——这是"面向接口编程"的 Python 写法。

### 2.5.6 `@dataclass`（示例代码绝对主力，必掌握）

`@dataclass` 自动生成 `__init__`、`__repr__`、`__eq__`，≈ Java 的 Lombok `@Data`。

```python
from dataclasses import dataclass, field

@dataclass
class Point:
    x: int
    y: int

p = Point(1, 2)          # 自动有了构造器、equals、toString
print(p)                 # Point(x=1, y=2)

@dataclass
class ChatSession:
    messages: list = field(default_factory=list)   # 可变默认值必须用工厂（见 1.2.6）
    name: str = "default"                          # 有默认值的字段必须排在后面
```

> 示例里 `01_llm_basics.py` 的 `ChatSession`、`07_a2a_demo.py` 的 `AgentMessage`、`13_case_dev_agent.py` 的 `Harness` 全是 `@dataclass`。**不会这个，等于看不懂示例。**
>
> 需要运行时校验时，用 Pydantic 的 `BaseModel` 替代（1.2.5 末尾）。

### 2.5.7 TypedDict（带类型的 dict）

```python
from typing import TypedDict

class AgentMessage(TypedDict):
    sender: str
    receiver: str
    content: str

msg: AgentMessage = {"sender": "A", "receiver": "B", "content": "hi"}
print(msg["content"])
```

> 示例 `03_langgraph_flow.py` 的 `AgentState(TypedDict)` 用它定义 LangGraph 节点间传递的共享状态。注意：**它是检查期结构，运行时仍是普通 dict**，不做校验。

### 2.5.8 装饰器

装饰器本质：**接收函数、返回函数的"高阶函数"**。理解这个，示例里的 `@tool`、`@contextmanager`、`@abstractmethod` 就都不神秘了。

```python
from collections.abc import Callable
from typing import Any

def log_call(func: Callable[..., Any]) -> Callable[..., Any]:
    def wrapper(*args, **kwargs):
        print(f"调用 {func.__name__}")
        return func(*args, **kwargs)
    return wrapper

@log_call                       # 等价于：add = log_call(add)
def add(a: int, b: int) -> int:
    return a + b
```

**带参数的装饰器**（多一层嵌套），这是 `@retry(times=3)`、`@app.get("/path")` 这类写法的原理：

```python
import time
from functools import wraps

def retry(times: int = 3, delay: float = 1.0):
    """失败自动重试"""
    def decorator(func):
        @wraps(func)                     # 保留原函数的名字/docstring
        def wrapper(*args, **kwargs):
            for attempt in range(1, times + 1):
                try:
                    return func(*args, **kwargs)
                except Exception:
                    if attempt == times:
                        raise            # 最后一次还失败，抛出去
                    time.sleep(delay)
        return wrapper
    return decorator

@retry(times=3, delay=0.5)
def fetch(url: str) -> str:
    ...

# 堆叠顺序：@timer 在最外层，调用时 timer -> retry -> 真正的函数
```

> **认知要点**：`@retry(times=3)` 是"先调用 `retry(times=3)` 得到一个装饰器，再用它装饰函数"——三层嵌套不是炫技，是带参装饰器的必然结构。
>
> Java 类比：装饰器 ≈ Spring AOP `@Around`，只是 Python 用函数而不是注解 + 代理实现。

### 2.5.9 生成器（惰性计算与 yield）

`yield` 让函数"产出一个值后暂停"，需要时才继续。**写脚本处理大文件时，它是避免内存爆炸的关键。**

```python
from collections.abc import Iterator

def fibonacci(n: int) -> Iterator[int]:
    a, b = 0, 1
    for _ in range(n):
        yield a              # 产出后暂停在这里
        a, b = b, a + b

for num in fibonacci(10):
    print(num, end=" ")      # 0 1 1 2 3 5 8 13 21 34

# 生成器 vs 列表的内存差距（100 万个数）
# 列表：一次性算完，约 8 MB；生成器：几乎不占内存（约 200 bytes）
```

**脚本里的标准用法——逐行读大文件**：

```python
def read_lines(path: str) -> Iterator[str]:
    with open(path, encoding="utf-8") as f:
        for line in f:
            yield line.rstrip("\n")

# 即使文件 10GB 也不会爆内存
for line in read_lines("huge.log"):
    if "ERROR" in line:
        print(line)
```

> 一句话区分：**列表推导 `[...]` 立刻算完；生成器表达式 `(...)` 和 `yield` 按需产出。**数据量大或只需遍历一次时用后者。

### 2.5.10 结构化模式匹配 match / case

> 对应 Java 21+ 的 switch 表达式 + 模式匹配。

```python
from enum import Enum

class MessageType(Enum):
    TEXT = "text"
    IMAGE = "image"

def handle_message(msg: dict) -> str:
    match msg:
        case {"type": MessageType.TEXT, "content": text}:
            return f"文本消息: {text}"
        case {"type": MessageType.IMAGE, "url": url, "width": w, "height": h}:
            return f"图片: {url} ({w}x{h})"
        case {"type": MessageType.IMAGE, "url": url} if url.endswith(".svg"):
            return "SVG 图片"            # 守卫子句
        case _:
            return "未知消息类型"          # 默认分支
```

> 处理"结构不固定的 JSON / 消息体"时，它比一串 `if isinstance(...)` 清爽得多。日常用 `if/elif` 也完全够，遇到多形态分支再上 `match`。

---

## 2.6 异步编程 async / await

### 2.6.1 心智模型

Java 工程师已经懂并发，对应关系如下：

| Java | Python |
| --- | --- |
| `CompletableFuture` | `async` / `await`（协程） |
| Spring WebFlux / Reactor | `asyncio` 事件循环 |
| `Thread` / 线程池 | 不常用，GIL 下单线程 + 协程通常更划算 |

核心区别：**Python 的 `async` 是单线程内的"协作式多任务"**，靠 `await` 主动让出控制权，适合 IO 密集（网络请求、调 LLM、读写文件）。它**不是**多线程并行，也不会加速纯 CPU 计算。

### 2.6.2 async def / await / asyncio.run

```python
import asyncio

async def fetch(name: str) -> str:      # async def 定义协程
    await asyncio.sleep(0.1)            # await 等待异步操作（让出控制权）
    return f"数据来自 {name}"

async def main() -> None:
    r1 = await fetch("A")               # await 顺序等待
    r2 = await fetch("B")
    print(r1, r2)

asyncio.run(main())                     # 启动事件循环（脚本里的固定入口）
```

> **写脚本记住三件事**：`async def` 定义、`await` 调用、`asyncio.run()` 启动。漏掉任何一环都会得到 "coroutine was never awaited" 警告。

### 2.6.3 async with / async for

```python
# 异步上下文管理器：进入/退出也要 await
async with aiohttp.ClientSession() as session:
    ...

# 异步迭代
async for item in stream:
    ...
```

> 示例 `06_mcp_server.py` 的 `async with stdio_client(...)` 就是 MCP 客户端连接——跨进程通信是 IO，天然异步。

### 2.6.4 并发执行与超时

串行 `await` 很慢，**能并发就并发**：

```python
async def main() -> None:
    # 并发跑三个任务（总耗时 ≈ 最慢的那个，而非三者之和）
    results = await asyncio.gather(
        fetch("A"), fetch("B"), fetch("C")
    )
    print(results)

    # 给单次调用设超时
    try:
        await asyncio.wait_for(fetch("slow"), timeout=2.0)
    except TimeoutError:
        print("超时了")
```

> `asyncio.gather` ≈ `CompletableFuture.allOf` **但更省心**：它按传入顺序返回结果列表，不用自己收集 Future。
>
> 更复杂的场景（限制并发数用 `Semaphore`、协程间通信 `asyncio.Queue`）等真需要时再查——脚本层面 `gather` + `wait_for` 覆盖九成需求。

### 2.6.5 何时用

- **用**：调 LLM API、HTTP 请求、数据库、MCP/A2A 通信（全是等网络）。
- **不用**：纯 CPU 计算（那用同步或多进程更合适）。

> 给 Java 工程师的定心丸：你**不必先精通 asyncio 才能读示例**。看到 `async/await` 知道"这是异步 IO、用 `asyncio.run` 驱动"即可；真正要并发调 LLM 时再深学。

---

## 2.7 模块、包与工程组织

### 2.7.1 模块 = 文件，包 = 目录

```
my_project/
├── pyproject.toml        # 现代项目的"pom.xml"（uv/poetry 用）
├── src/
│   └── mylib/
│       ├── __init__.py   # 标记为包（可为空）
│       ├── core.py       # 模块
│       └── utils.py      # 模块
└── tests/
```

`import mylib.core` 就是从 `mylib` 包的 `core.py` 导入。项目推荐 **src layout**（代码放 `src/` 下），避免测试时误 import 到源码目录。

> **脚本不需要这一套**——单文件就能跑。上面是"项目"的组织方式，见第三章。

### 2.7.2 绝对导入 vs 相对导入

```python
from mylib.core import Foo            # 绝对导入（推荐，清晰，脚本里也用这种）
from .utils import helper             # 相对导入：. 表示当前包
from ..core import Foo                # .. 表示上一级包
```

> 相对导入只在"包内"有效——直接 `python xxx.py` 跑一个用相对导入的文件会报 `ImportError`。脚本里一律用绝对导入。

### 2.7.3 项目结构建议

| 规模 | 组织方式 |
| --- | --- |
| 小工具、一次性任务 | 单个 `.py` 文件即可（配 1.8 节的骨架模板） |
| 多个脚本复用逻辑 | 拆成几个模块，用 `venv` 隔离依赖 |
| 库 / 服务 | `src/` 布局 + `pyproject.toml`，见第二章、第三章 |

> 判断标准很简单：**会被第二个文件 import 的代码，就值得抽成模块。**

---

## 2.8 写脚本的固定套路

前面是语法，这一节是**"怎么把它组装成一个能交给同事用的脚本"**。这一节的每个片段都可以直接抄。

### 2.8.1 脚本骨架：照抄这个模板

Java 写工具类会遵循一套结构（类 + main + 参数解析 + 日志）。Python 脚本同理，**固定骨架长这样**：

```python
#!/usr/bin/env python3
"""日志清理工具：删除指定目录下超过 N 天的 .log 文件。

用法:
    python clean_logs.py ./logs --days 30 --dry-run
"""
from __future__ import annotations      # 让类型注解在旧版本也能用（可选但推荐）

import argparse
import logging
import sys
from pathlib import Path

logger = logging.getLogger("clean_logs")


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    """解析命令行参数。"""
    parser = argparse.ArgumentParser(description="清理过期日志")
    parser.add_argument("directory", type=Path, help="目标目录")
    parser.add_argument("--days", type=int, default=30, help="保留天数（默认 30）")
    parser.add_argument("--dry-run", action="store_true", help="只打印不删除")
    parser.add_argument("-v", "--verbose", action="store_true", help="输出调试日志")
    return parser.parse_args(argv)


def run(directory: Path, days: int, dry_run: bool) -> int:
    """执行主逻辑，返回退出码。"""
    if not directory.is_dir():
        logger.error("目录不存在: %s", directory)
        return 2                                  # 约定：参数错误用 2

    logger.info("扫描目录 %s，保留 %d 天", directory, days)
    # ... 业务逻辑 ...
    return 0                                      # 0 表示成功


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)

    # 所有初始化都放在 main 里，而不是模块顶层 —— 这样测试 import 时无副作用
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    )

    try:
        return run(args.directory, args.days, args.dry_run)
    except KeyboardInterrupt:
        logger.warning("用户中断")
        return 130
    except Exception:
        logger.exception("未预期的错误")             # 自动带堆栈
        return 1


if __name__ == "__main__":
    sys.exit(main())        # 把退出码交给 shell（CI 里靠它判断成败）
```

**这个骨架的六个要点**（每个都对应一个真实的坑）：

| 要点 | 为什么 |
|---|---|
| `if __name__ == "__main__"` + `sys.exit(main())` | 能被 import 复用，同时给 shell 返回退出码 |
| 参数解析、日志配置放在 `main()` 里 | 模块顶层有副作用会让测试 import 时出意外 |
| `logging` 而不是 `print` | 分级、带时间戳、可开关、能落文件 |
| `except Exception: logger.exception(...)` | 脚本不怕出错，怕**出错后没有信息** |
| 返回 `int` 退出码（0 成功 / 1 异常 / 2 参数错） | 定时任务和 CI 靠它判断 |
| 函数接收参数而非读全局变量 | 可单测 |

### 2.8.2 argparse：命令行参数

```python
import argparse

parser = argparse.ArgumentParser(
    prog="report",                          # 程序名（默认取 sys.argv[0]）
    description="生成销售报表",
)

# 位置参数（必填）
parser.add_argument("input", type=Path, help="输入 CSV 路径")

# 可选参数：--output out.json 或 -o out.json
parser.add_argument("-o", "--output", type=Path, default=Path("out.json"), help="输出路径")

# 类型转换 + 默认值
parser.add_argument("--limit", type=int, default=100, help="最多处理多少行")

# 开关（出现即为 True）
parser.add_argument("--force", action="store_true", help="覆盖已存在的文件")

# 枚举取值（choices 自动校验并进 --help）
parser.add_argument("--format", choices=["json", "csv"], default="json")

# 让 --verbose 可重复：-vvv -> 3
parser.add_argument("-v", "--verbose", action="count", default=0)

args = parser.parse_args()

print(args.input, args.output, args.limit, args.force, args.format, args.verbose)
```

自动获得的能力：`-h/--help` 帮助、错误参数自动报错退出（退出码 2）、类型转换失败自动提示。

```bash
python report.py data.csv -o result.json --limit 50 --force -vv
python report.py --help
```

> **别忘了 argparse**：很多脚本用 `sys.argv[1]` 硬取参数，结果参数一多就崩。argparse 是标准库自带、零依赖的正确做法。
>
> 需要子命令（如 `git commit` / `git push` 那种）时用 `parser.add_subparsers()`。

### 2.8.3 pathlib：路径与文件

替代 Java 的 `java.nio.file.Path`，也替代老式的 `os.path` 字符串拼接（**跨平台**，Windows 上不用纠结 `\` 和 `/`）。

```python
from pathlib import Path

p = Path("data") / "reports" / "2026.csv"    # 用 / 拼路径，跨平台
p.name              # '2026.csv'
p.stem              # '2026'
p.suffix            # '.csv'
p.parent            # data/reports

p.exists()          # 是否存在
p.is_file()         # 是文件
p.is_dir()          # 是目录
p.stat().st_size    # 字节数
p.stat().st_mtime   # 修改时间戳

p.mkdir(parents=True, exist_ok=True)   # 建目录（含父目录，已存在不报错）
p.rename(p.with_suffix(".json"))       # 改名
p.unlink()                             # 删文件（missing_ok=True 可不报错）

# 遍历
list(Path(".").glob("*.py"))           # 当前目录 .py
list(Path(".").rglob("*.log"))         # 递归找 .log
# 按修改时间排序取最新
latest = max(Path("logs").glob("*.log"), key=lambda f: f.stat().st_mtime)

# 读写文本（一步到位，自动处理编码与关闭）
text = p.read_text(encoding="utf-8")
p.write_text("内容", encoding="utf-8")
```

> 以上每个方法都对应 Java 里的 NIO / `Files` 工具类调用。Python 里就是对象上的一个方法，写法短得多。
>
> **`os.path` 现在只需要知道怎么读旧代码**：`os.path.join(a, b)` → `Path(a) / b`。

### 2.8.4 json / csv：结构化数据

```python
import json, csv

# --- JSON ---
data = {"users": [{"id": 1, "name": "张三"}]}

# ensure_ascii=False 保留中文；indent=2 便于人读
text = json.dumps(data, ensure_ascii=False, indent=2)
Path("out.json").write_text(text, encoding="utf-8")

loaded = json.loads(Path("out.json").read_text(encoding="utf-8"))
loaded["users"][0]["name"]           # '张三'

# 直接读写文件对象
with open("out.json", "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)

# 读取 JSON 时的兜底（外部数据不可信）
try:
    cfg = json.loads(raw)
except json.JSONDecodeError as e:
    logger.error("JSON 解析失败: %s", e)
    return 2
```

```python
# --- CSV ---
# 读：DictReader 把每行变成 dict，按列名取值（比按 index 稳）
with open("sales.csv", encoding="utf-8-sig", newline="") as f:
    for row in csv.DictReader(f):
        print(row["product"], row["amount"])

# 写：DictWriter 需显式给列名
with open("out.csv", "w", encoding="utf-8-sig", newline="") as f:
    writer = csv.DictWriter(f, fieldnames=["product", "total"])
    writer.writeheader()
    writer.writerow({"product": "A", "total": 100})
```

> **两个编码坑**：读 Excel 导出的 CSV 用 `encoding="utf-8-sig"`（带 BOM，用 `utf-8` 会让第一个列名多出 `\ufeff`）；如果 CSV 是 GBK 编码，改 `encoding="gbk"`。
>
> `newline=""` 是官方要求的写法（否则 Windows 上会出现空行）。
>
> 要处理 `.xlsx` 就不在标准库范围内了，用 `pandas` 或 `openpyxl`。

### 2.8.5 re：正则

```python
import re

text = "错误发生在 2026-09-15 10:23:45，耗时 128ms"

# 搜索：找到第一个匹配
m = re.search(r"(\d{4})-(\d{2})-(\d{2})", text)
if m:
    print(m.group(0))        # 2026-09-15
    print(m.group(1))        # 2026     —— 按括号分组
    print(m.groups())        # ('2026', '09', '15')

# 查找全部
re.findall(r"\d+", text)              # ['2026', '09', '15', '10', '23', '45', '128']

# 命名分组（可读性好，推荐）
m = re.search(r"(?P<ms>\d+)ms", text)
m.group("ms")                          # '128'

# 替换
re.sub(r"\d+", "N", text)

# 预编译（循环里反复用同一正则时，性能更好）
PATTERN = re.compile(r"^(\S+) \S+ \S+ \[(?P<time>[^\]]+)\] \"(?P<method>\w+)")
```

> 写正则的注意点：
> - 字符串前面加 `r`（原始字符串），否则 `\d` 要先转义成 `\\d`。
> - `re.match` 只从**开头**匹配，`re.search` 任意位置搜索，**多数场景你要的是 `search`**。
> - 解析日志这类场景，正则和 `str.split()` 都能做——格式规整时 `split` 更快更简单，**别为了用正则而用正则**。

### 2.8.6 logging：替掉 print

```python
import logging

# 一次性配置（放 main 里）
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S",
    handlers=[
        logging.StreamHandler(),                      # 输出到控制台
        logging.FileHandler("app.log", encoding="utf-8"),   # 同时落文件
    ],
)

logger = logging.getLogger(__name__)      # 每个模块这样取名

logger.debug("调试细节")                    # 只有 level=DEBUG 才输出
logger.info("处理 %d 条记录", len(rows))     # 用 %s/%d 占位，不要提前拼字符串
logger.warning("跳过第 %d 行", i)
logger.error("文件不存在: %s", path)
logger.exception("出异常了")                # 自动附带堆栈，只能在 except 里用
```

**为什么不用 print**：

| | `print` | `logging` |
|---|---|---|
| 分级过滤 | 无 | `--verbose` 就能开 DEBUG |
| 时间戳/来源 | 要手写 | 格式化器自动加 |
| 落文件 | 要重定向 | `FileHandler` 一行 |
| 异常堆栈 | 得手拼 `traceback` | `logger.exception()` |

> 占位符用 `%s` 而不是 f-string：logging 是**惰性**的——日志级别不够时不会真的拼字符串，高频循环里省时间。

### 2.8.7 subprocess：调用外部命令

```python
import subprocess

# 方式一：run + capture_output（推荐，简单场景）
result = subprocess.run(
    ["git", "status", "--short"],     # 用 list 传参，别用 shell 字符串（更安全）
    capture_output=True,
    text=True,                        # 结果按文本返回（否则是 bytes）
    timeout=30,
    check=False,                      # True 则非零退出码抛 CalledProcessError
)
print(result.returncode)              # 0 表示成功
print(result.stdout)                  # 标准输出
print(result.stderr)                  # 标准错误

# 方式二：需要逐行读实时输出（如跑一个长时间任务）
proc = subprocess.Popen(
    ["ping", "-n", "3", "127.0.0.1"],
    stdout=subprocess.PIPE,
    text=True,
)
for line in proc.stdout:
    print(line.rstrip())
proc.wait()
```

> **不要用 `shell=True` 拼字符串**——那等于把命令注入的口子开着。用 list 传参，参数里有空格也不用担心转义。
>
> 需要更友好的跨平台命令封装时，社区库 `sh`、`plumbum` 是可选升级；标准库 `subprocess` 足够日常。

### 2.8.8 环境变量与 .env

```python
import os
from pathlib import Path

# 读环境变量（取不到时给默认值，别让它崩）
api_key = os.getenv("DEEPSEEK_API_KEY", "")
base_url = os.getenv("OPENAI_BASE_URL", "https://api.deepseek.com/v1")
debug = os.getenv("DEBUG", "false").lower() == "true"        # 字符串转 bool

# 设置（只影响当前进程，不影响系统）
os.environ["MY_VAR"] = "value"
```

**本地开发用 `.env` 文件**（已被 `.gitignore` 忽略，不会误提交）：

```bash
uv add python-dotenv        # 或 pip install python-dotenv
```

```python
from dotenv import load_dotenv
import os

load_dotenv()               # 默认读当前目录的 .env

cfg = {
    "api_key": os.getenv("DEEPSEEK_API_KEY"),
    "model": os.getenv("OPENAI_MODEL", "deepseek-chat"),
}
if not cfg["api_key"]:
    raise SystemExit("缺少 DEEPSEEK_API_KEY，请检查 .env 文件")   # 早失败，别等到调接口才报错
```

> **两条纪律**：① 密钥永远不进代码、不进 git，只从环境变量/`.env` 读；② 启动时校验必需配置，缺了立刻退出并说清楚缺什么。

### 2.8.9 一张表：什么时候用哪个

| 想做什么 | 用什么 |
|---|---|
| 读命令行参数 | `argparse` |
| 拼路径、遍历文件、读写文本 | `pathlib.Path` |
| JSON 读写 | `json`（中文要 `ensure_ascii=False`） |
| CSV 读写 | `csv.DictReader` / `DictWriter` |
| 正则匹配 | `re.search` / `findall` / `sub` |
| 输出日志 | `logging`（别用 print） |
| 调外部命令 | `subprocess.run` |
| 读环境变量/配置 | `os.getenv` + `python-dotenv` |
| 统计计数 | `collections.Counter` / `defaultdict` |
| 处理时间 | `datetime`（`strftime` 格式化、`fromisoformat` 解析） |
| 大文件逐行处理 | 生成器（1.5.9）+ `for line in f` |
| 打表输出 | f-string 对齐：`f"{name:<10}{score:>6.2f}"` |

---

## 2.9 脚本实战：三个递进案例

三个案例都在 `scripts_demo/` 下，可直接运行。复杂度递增，但用的语法都在前面讲过。

### 案例一：文本词频统计（最小可用脚本）

**需求**：统计一个文本文件里出现最多的词，输出前 N 个。

```python
#!/usr/bin/env python3
"""统计文本文件的词频，输出出现最多的 N 个词。

用法:
    python 01_wordcount.py README.md
    python 01_wordcount.py README.md -n 5 --ignore-case
"""
from __future__ import annotations

import argparse
import logging
import re
import sys
from collections import Counter
from pathlib import Path

logger = logging.getLogger("wordcount")

WORD_RE = re.compile(r"[A-Za-z']+")          # 只认英文单词；中文分词需要额外库


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="统计文本词频")
    parser.add_argument("path", type=Path, help="待统计的文本文件")
    parser.add_argument("-n", "--top", type=int, default=10, help="输出前几个（默认 10）")
    parser.add_argument("--ignore-case", action="store_true", help="忽略大小写")
    parser.add_argument("-v", "--verbose", action="store_true")
    return parser.parse_args(argv)


def count_words(text: str, ignore_case: bool = False) -> Counter[str]:
    """把文本切成词并计数。"""
    words = WORD_RE.findall(text)            # 推导式/内建函数做提取
    if ignore_case:
        words = [w.lower() for w in words]   # 1.3.3 列表推导式
    return Counter(words)                    # Counter 一行完成计数


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.WARNING,
        format="%(levelname)s: %(message)s",
    )

    if not args.path.is_file():                          # pathlib 判断
        logger.error("文件不存在: %s", args.path)
        return 2

    text = args.path.read_text(encoding="utf-8")         # 一步读文件
    counter = count_words(text, args.ignore_case)

    if not counter:
        print("没有找到任何单词")
        return 0

    total = sum(counter.values())
    print(f"{args.path.name}：共 {total} 个词，{len(counter)} 个不重复\n")

    for word, count in counter.most_common(args.top):    # 取前 N
        bar = "█" * min(count, 40)                       # 简单条形图
        print(f"{word:<12}{count:>5}  {bar}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
```

**运行效果**：

```bash
$ python 01_wordcount.py README.md -n 5 --ignore-case
README.md：共 109 个词，45 个不重复

ai              9  #########
chapters        9  #########
md              9  #########
python          8  ########
demo            5  #####
```

**这个案例用到**：argparse（1.8.2）、pathlib 读写（1.8.3）、`re`（1.8.5）、`Counter` 与 `most_common`（1.2.4）、列表推导式（1.3.3）、f-string 对齐、退出码、`__main__` 守卫（1.1.2）。

> 这是"最小可用脚本"的完整形态：**40 行内解决一个真实问题**。你会发现没有一处用到类——脚本不必面向对象。

### 案例二：CSV 转 JSON 报表（数据聚合）

**需求**：读销售明细 CSV，按产品聚合总销售额与订单数，输出 JSON 报表；支持只取前 N 名。

先看输入 `sales.csv`（`scripts_demo/` 下已提供）：

```csv
order_id,product,region,amount
1001,笔记本,华东,8999.00
1002,鼠标,华南,199.00
1003,笔记本,华南,8999.00
1004,键盘,华东,399.00
1005,显示器,华北,1299.00
1006,鼠标,华东,199.00
1007,键盘,华南,399.00
1008,显示器,华东,1299.00
```

```python
#!/usr/bin/env python3
"""读销售 CSV，按产品聚合，输出 JSON 报表。

用法:
    python 02_csv_report.py sales.csv -o report.json --top 3
"""
from __future__ import annotations

import argparse
import csv
import json
import logging
import sys
from collections import defaultdict
from pathlib import Path

logger = logging.getLogger("csv_report")


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="销售报表生成器")
    parser.add_argument("input", type=Path, help="输入 CSV")
    parser.add_argument("-o", "--output", type=Path, default=Path("report.json"))
    parser.add_argument("--top", type=int, default=0, help="只输出前 N 名（0 = 全部）")
    parser.add_argument("--group-by", default="product", choices=["product", "region"])
    return parser.parse_args(argv)


def read_rows(path: Path) -> list[dict]:
    """读 CSV，返回 dict 列表。"""
    with path.open(encoding="utf-8-sig", newline="") as f:   # utf-8-sig 兼容 Excel 导出的 BOM
        return list(csv.DictReader(f))


def aggregate(rows: list[dict], key: str) -> dict[str, dict]:
    """按 key 列聚合金额与订单数。"""
    stats: dict[str, dict] = defaultdict(lambda: {"total": 0.0, "orders": 0})

    for row in rows:
        name = row[key]
        stats[name]["total"] += float(row["amount"])   # 逐行累加
        stats[name]["orders"] += 1

    # 按总额降序排好再返回（字典推导式重排）
    ordered = sorted(stats.items(), key=lambda kv: kv[1]["total"], reverse=True)
    return {name: v for name, v in ordered}


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(levelname)s: %(message)s")

    if not args.input.is_file():
        logger.error("输入文件不存在: %s", args.input)
        return 2

    rows = read_rows(args.input)
    if not rows:
        logger.warning("CSV 没有数据行")
        return 1

    stats = aggregate(rows, args.group_by)
    ranked = list(stats.items())
    if args.top > 0:
        ranked = ranked[: args.top]

    report = {
        "source": args.input.name,
        "group_by": args.group_by,
        "row_count": len(rows),
        "grand_total": round(sum(r["total"] for r in stats.values()), 2),
        "items": [
            {"name": name, "total": round(v["total"], 2), "orders": v["orders"]}
            for name, v in ranked
        ],
    }

    args.output.write_text(
        json.dumps(report, ensure_ascii=False, indent=2),   # 中文不转义 + 缩进
        encoding="utf-8",
    )
    logger.info("已写入 %s（%d 组）", args.output, len(ranked))

    # 控制台也给一份简表
    print(f"\n{'项目':<10}{'总额':>12}{'订单数':>8}")
    for item in report["items"]:
        print(f"{item['name']:<10}{item['total']:>12,.2f}{item['orders']:>8}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
```

**运行效果**：

```bash
$ python 02_csv_report.py sales.csv -o report.json --top 3
INFO: 已写入 report.json（3 组）

项目                  总额     订单数
笔记本          17,998.00       2
显示器           2,598.00       2
键盘              798.00       2
```

输出的 `report.json`：

```json
{
  "source": "sales.csv",
  "group_by": "product",
  "row_count": 8,
  "grand_total": 21792.0,
  "items": [
    { "name": "笔记本", "total": 17998.0, "orders": 2 },
    { "name": "显示器", "total": 2598.0, "orders": 2 },
    { "name": "键盘", "total": 798.0, "orders": 2 }
  ]
}
```

**新增的知识点**：`csv.DictReader`（1.8.4）、`defaultdict` 做分组累加（1.2.4）、`sorted(key=..., reverse=True)`（1.3.3）、字典推导式重排、`choices` 限定取值（1.8.2）、`round` 与 `,.2f` 格式化。

> 这个案例的模式（**读结构化数据 → 分组聚合 → 输出结构化结果**）能覆盖绝大多数"数据小工具"需求。换成 Excel 只需把 `read_rows` 换成 pandas 两行。

### 案例三：日志分析器（正则 + 统计 + 门禁）

**需求**：解析 Nginx 风格访问日志，统计状态码分布、Top 路径、慢请求，并在错误率超阈值时返回非零退出码（供 CI / 定时任务判断）。

输入 `access.log`（`scripts_demo/` 下已提供，含 11 行有效记录 + 1 行故意写坏的，用来演示"坏行跳过"）：

```text
10.0.0.1 - - [15/Sep/2026:10:00:01 +0800] "GET /api/tasks HTTP/1.1" 200 512 0.023
10.0.0.2 - - [15/Sep/2026:10:00:02 +0800] "GET /api/tasks/9 HTTP/1.1" 404 128 0.011
10.0.0.3 - - [15/Sep/2026:10:00:03 +0800] "POST /api/tasks HTTP/1.1" 500 256 1.842
...
```

```python
#!/usr/bin/env python3
"""访问日志分析：状态码分布、Top 路径、慢请求、错误率门禁。

用法:
    python 03_log_analyzer.py access.log --slow-ms 1000 --max-error-rate 0.05
"""
from __future__ import annotations

import argparse
import logging
import re
import sys
from collections import Counter
from pathlib import Path

logger = logging.getLogger("log_analyzer")

# 预编译：命名分组让后续代码可读（1.8.5）
LOG_RE = re.compile(
    r'^(?P<ip>\S+) \S+ \S+ \[(?P<time>[^\]]+)\] '
    r'"(?P<method>[A-Z]+) (?P<path>\S+) [^"]*" '
    r"(?P<status>\d{3}) (?P<bytes>\d+) (?P<seconds>[\d.]+)$"
)


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="访问日志分析")
    parser.add_argument("path", type=Path, help="日志文件")
    parser.add_argument("--top", type=int, default=5, help="Top 路径数量")
    parser.add_argument("--slow-ms", type=int, default=1000, help="慢请求阈值（毫秒）")
    parser.add_argument(
        "--max-error-rate",
        type=float,
        default=0.05,
        help="错误率上限，超过则退出码为 1（供 CI 门禁）",
    )
    parser.add_argument("-v", "--verbose", action="store_true")
    return parser.parse_args(argv)


def parse_lines(path: Path):
    """生成器：逐行解析，坏行跳过（大日志不占内存，见 1.5.9）。"""
    bad = 0
    with path.open(encoding="utf-8", errors="replace") as f:
        for lineno, line in enumerate(f, 1):
            m = LOG_RE.match(line)
            if m is None:
                bad += 1
                logger.debug("第 %d 行无法解析，已跳过", lineno)
                continue
            rec = m.groupdict()
            yield {
                "ip": rec["ip"],
                "path": rec["path"],
                "status": int(rec["status"]),
                "seconds": float(rec["seconds"]),
            }
    if bad:
        logger.warning("共跳过 %d 行无法解析的内容", bad)


def analyze(records: list[dict], slow_ms: int, top: int) -> dict:
    status_counter = Counter(r["status"] for r in records)
    path_counter = Counter(r["path"] for r in records)
    slow = [r for r in records if r["seconds"] * 1000 >= slow_ms]

    total = len(records)
    errors = sum(c for s, c in status_counter.items() if s >= 400)
    durations = sorted(r["seconds"] for r in records)

    return {
        "total": total,
        "status": status_counter,
        "top_paths": path_counter.most_common(top),
        "slow": sorted(slow, key=lambda r: r["seconds"], reverse=True)[:top],
        "error_rate": errors / total if total else 0.0,
        "p95_ms": durations[int(len(durations) * 0.95) - 1] * 1000 if durations else 0.0,
    }


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.INFO,
        format="%(levelname)s: %(message)s",
    )

    if not args.path.is_file():
        logger.error("日志文件不存在: %s", args.path)
        return 2

    records = list(parse_lines(args.path))
    if not records:
        logger.error("没有解析出任何有效记录")
        return 1

    r = analyze(records, args.slow_ms, args.top)

    print(f"\n总请求数: {r['total']}    P95 耗时: {r['p95_ms']:.0f} ms")
    print(f"错误率:   {r['error_rate']:.2%}\n")

    print("状态码分布:")
    for status, count in sorted(r["status"].items()):
        print(f"  {status}  {count:>6}  {count / r['total']:>6.1%}")

    print(f"\nTop {args.top} 路径:")
    for path, count in r["top_paths"]:
        print(f"  {count:>6}  {path}")

    if r["slow"]:
        print(f"\n慢请求（≥ {args.slow_ms} ms）:")
        for rec in r["slow"]:
            print(f"  {rec['seconds'] * 1000:>8.0f} ms  {rec['status']}  {rec['path']}")

    if r["error_rate"] > args.max_error_rate:
        logger.error(
            "错误率 %.2f%% 超过阈值 %.2f%%", r["error_rate"] * 100, args.max_error_rate * 100
        )
        return 1                     # 门禁失败：非零退出码让 CI / 定时任务感知
    return 0


if __name__ == "__main__":
    sys.exit(main())
```

**运行效果**：

```bash
$ python 03_log_analyzer.py access.log --slow-ms 500 --verbose
DEBUG: 第 9 行无法解析，已跳过
WARNING: 共跳过 1 行无法解析的内容

总请求数: 11    P95 耗时: 640 ms
错误率:   36.36%

状态码分布:
  200       7   63.6%
  403       1    9.1%
  404       2   18.2%
  500       1    9.1%

Top 5 路径:
       5  /api/tasks
       2  /health
       1  /api/tasks/9
       1  /api/tasks/100
       1  /api/tasks/3

慢请求（>= 500 ms）:
      1842 ms  500  /api/tasks
       640 ms  200  /api/tasks/3

ERROR: 错误率 36.36% 超过阈值 5.00%
$ echo $?
1
```

> 最后一行是重点：错误率超过阈值时脚本返回 **1**，而不是 0。这样把它挂进 CI 或定时任务，就能用退出码直接判断"这次检查是否通过"。

**新增的知识点**：命名分组与预编译正则（1.8.5）、生成器逐行读大文件（1.5.9）、`Counter` 多维统计、`sorted` 取 Top、退出码做"门禁"、`errors="replace"` 容错读取。

> **这个模式值得记住**：脚本不只是"跑完打印一下"，还可以**用退出码表达结论**（0 = 达标，1 = 不达标）。这样它就能直接挂进 CI 或定时任务，成为自动化的一环。

### 三个案例的共同结构

把三个脚本叠在一起看，骨架完全一致——这就是 1.8.1 的模板：

```
#!/usr/bin/env python3 + docstring（写清用法）
    ↓
import（标准库为主）
    ↓
parse_args()      ← argparse，参数集中一处
    ↓
业务函数          ← 接收参数、返回结果，不读全局变量
    ↓
main()            ← 配置日志 → 校验输入 → 调业务 → 返回退出码
    ↓
if __name__ == "__main__": sys.exit(main())
```

**学完这一节，你应该能**：把任何一个"手工重复做"的任务，套进这个骨架写成一个脚本。

---

## 2.10 串起来读一段真实示例

前面每节散点讲了语法。现在读一段"合成但真实风格"的代码——它把 AI 示例里最常见的写法集中在一起，逐行标注。读完再翻 `examples/03_langgraph_demo.py` 这类文件就不会慌了。

```python
from typing import Annotated, TypedDict
from dataclasses import dataclass, field
import operator

# ① TypedDict：定义节点间传递的状态结构（≈ Java record）
class AgentState(TypedDict):
    # ② Annotated[list, operator.add]：框架看到这个元信息，
    #    节点输出时"累加"而非"覆盖" messages 列表
    messages: Annotated[list, operator.add]
    step: int

# ③ @dataclass：自动构造器，少写一堆 __init__
@dataclass
class Tool:
    name: str
    func: object = field(default_factory=lambda: None)   # ④ field(default_factory=...) 安全默认

# ⑤ 普通函数 + 类型提示（≈ Java 方法签名）
def should_continue(state: AgentState) -> str:
    last = state["messages"][-1]                 # ⑥ dict 取值 + list 取最后一个
    if hasattr(last, "tool_calls") and last.tool_calls:   # ⑦ hasattr 判断属性
        return "tools"                            # ⑧ 返回字符串当"下一跳"（条件边）
    return "end"

# ⑨ f-string 插值 + 推导式
def summarize(msgs: list) -> str:
    return "\n".join(f"- {m}" for m in msgs)     # ⑩ 生成器表达式，按需产出
```

逐条对应：① TypedDict（1.5.7）→ ② Annotated/operator.add（1.2.5）→ ③ @dataclass（1.5.6）→ ④ field（1.5.6 / 1.2.6）→ ⑤ def + 类型提示（1.2.1 / 1.4.1）→ ⑥ 容器取值（1.2.4）→ ⑦ hasattr（1.8.9）→ ⑧ 字符串返回（1.3）→ ⑨ f-string（1.2.3）→ ⑩ 推导式（1.3.3）。

> **自测**：打开 `examples/01_llm_basics.py`，只看 `@dataclass ChatSession` 和 `demo_tool_calling` 两段，确认你能说出每一行的语法点。卡住就回看对应小节。

---

## 2.11 下一步：从脚本到 AI 应用

到这里你已经能写出解决问题的脚本了。接下来要跨的坎是"从单文件脚本到真实项目"：

| 你的目标 | 去看 |
|---|---|
| 把代码组织成项目、管好依赖与配置 | 第三章《Python 工程化》 |
| 建立 AI 应用的整体认知（技术栈分层、八个术语、调用链路） | 第四章《AI 开发技术栈速览》 |
| 写 HTTP 服务、做工程分层 | 第五章《FastAPI》 |
| 用 LangChain / RAG 做 AI 应用 | 第六章《LangChain 与高阶 RAG》 |

> Python 生态各方向（Web、数据科学、深度学习、向量库、Agent 协议等）的完整地图与选型建议，统一放在**第四章 4.2 与 4.5**，本节不再重复。

> **别急着上框架**：本章 2.8 / 2.9 那套标准库脚本能解决八成"自动化小工具"的需求。框架是给"要长期运行、要多人维护、要接 LLM"的场景准备的。

---

## 2.12 速查表

### Java → Python 对照

| Java | Python | 备注 |
| --- | --- | --- |
| `System.out.println(x)` | `print(x)` | |
| `String.format("%s", x)` | `f"{x}"` | f-string 更短 |
| `List<String> list = new ArrayList<>()` | `list: list[str] = []` | |
| `Map<String, Integer> m = new HashMap<>()` | `m: dict[str, int] = {}` | |
| `Set<String> s = new HashSet<>()` | `s: set[str] = set()` | |
| `for (String s : list)` | `for s in list:` | |
| `for (int i = 0; i < n; i++)` | `for i in range(n):` | 左闭右开 |
| `list.stream().map(f).collect(...)` | `[f(x) for x in list]` | 推导式 |
| `list.stream().filter(p).collect(...)` | `[x for x in list if p(x)]` | |
| `try { } catch (E e) { }` | `try: ... except E as e: ...` | |
| `throw new X()` | `raise X()` | |
| `try (var r = open()) { }` | `with open() as r:` | 自动关闭 |
| `null` | `None` | 判断用 `is None` |
| `x == null` | `x is None` | |
| `interface` + `implements` | `Protocol`（结构化） | 不继承也算实现 |
| Lombok `@Data` | `@dataclass` | |
| `abstract class` | `ABC` + `@abstractmethod` | |
| `final int X = 3;` | `X: Final = 3` | 检查器强制 |
| `public static void main` | `if __name__ == "__main__":` | |
| `javac` 类型检查 | `mypy`（可选的静态检查） | 运行时仍不强制 |
| Maven `pom.xml` | `pyproject.toml` | |
| `mvn test` | `pytest` | |

### 本章最容易踩的十个坑

| # | 坑 | 正解 |
|---|---|---|
| 1 | 缩进混用 Tab 和空格 | 统一 4 空格（配置编辑器自动转换） |
| 2 | `def f(x=[])` 可变默认参数 | 用 `None` 哨兵 + 函数内新建（1.2.6） |
| 3 | 读文件没写 `encoding="utf-8"` | Windows 上中文必乱码（1.3.5） |
| 4 | 用 `==` 判断 None | 一律 `is None`（1.2.2） |
| 5 | `try/except:` 裸捕获吞掉一切 | 捕获具体异常类型（1.3.4） |
| 6 | 用 `sys.argv[1]` 硬取参数 | 用 argparse（1.8.2） |
| 7 | 用 print 打日志 | 用 logging + 退出码（1.8.6） |
| 8 | `json.dumps` 中文变 `\uXXXX` | 加 `ensure_ascii=False`（1.8.4） |
| 9 | CSV 首列名多出 `\ufeff` | 读 Excel 导出的 CSV 用 `utf-8-sig`（1.8.4） |
| 10 | `async def` 忘了 `await` / 忘了 `asyncio.run` | 三件套配齐（1.6.2） |

---

## 附录 · 语法点覆盖对照表

| 语法点 | 本章小节 | 在示例中的出现位置 |
| --- | --- | --- |
| `if __name__ == "__main__"` | 1.1.2 | 所有示例文件末尾 |
| docstring 与被工具读取 | 1.1.4 | `@tool` 函数的说明 |
| f-string / 原始字符串 / 三引号 | 1.2.3 | `01_llm_basics.py`、prompt 定义 |
| list / dict / set / tuple | 1.2.4 | 全部示例 |
| `Counter` / `defaultdict` | 1.2.4 | 1.9 节三个脚本 |
| 类型提示与 `X \| None` | 1.2.1 / 1.2.5 | 全部示例的函数签名 |
| `Annotated` | 1.2.5 | `03_langgraph_demo.py`（reducer） |
| 可变默认参数坑 | 1.2.6 | `field(default_factory=list)` |
| 推导式 / 生成器表达式 | 1.3.3 | `04b_rag_advanced.py`、`08_harness_demo.py` |
| `sorted(key=lambda)` | 1.3.3 | `08_harness_demo.py` 按 score 排序 |
| try / except / raise | 1.3.4 | `08_harness_demo.py` 的 `raise PermissionError` |
| `with open(...)` | 1.3.5 | `04_rag_demo.py` 写模拟文档 |
| `@contextmanager` | 1.3.5 | 计时、资源包装 |
| `*args` / `**kwargs` 与解包 | 1.4.2 | `01_llm_basics.py` 的 `get_weather(**args)` |
| 函数是一等公民 / Callable | 1.4.4 | 工具注册给 LLM |
| `partial` / `lru_cache` | 1.4.5 | 缓存与参数固化 |
| `ABC` + `@abstractmethod` | 1.5.3 | `11_enterprise_arch.py` 的能力层接口 |
| `@property` | 1.5.4 | `09_skill_demo.py` 的 `tools` 属性 |
| `@staticmethod` | 1.5.4 | `13_case_dev_agent.py` 的 `CodingSkill.run` |
| `Protocol` | 1.5.5 | `11_enterprise_arch.py` 的 `LLMService` |
| `@dataclass` + `field` | 1.5.6 | `01_llm_basics.py` 的 `ChatSession` 等 |
| `TypedDict` | 1.5.7 | `03_langgraph_flow.py` 的 `AgentState` |
| 装饰器（含带参） | 1.5.8 | `@tool`、`@app.get(...)` |
| 生成器 / yield | 1.5.9 | 1.9 节案例三逐行读日志 |
| `match` / `case` | 1.5.10 | 消息分发、状态机分支 |
| `async` / `await` / `asyncio.run` | 1.6.2 | `06_mcp_server.py` |
| `async with` | 1.6.3 | MCP 的 `stdio_client` |
| `asyncio.gather` / `wait_for` | 1.6.4 | 并发调 LLM |
| 模块与包 / 导入 | 1.7.1–1.7.2 | 全部项目结构 |
| argparse | 1.8.2 | 1.9 节三个脚本 |
| pathlib | 1.8.3 | 1.9 节三个脚本 |
| json / csv | 1.8.4 | 1.9 节案例二 |
| re | 1.8.5 | 1.9 节案例一、三 |
| logging | 1.8.6 | 1.9 节三个脚本 |
| subprocess | 1.8.7 | 调外部命令的脚本 |
| 环境变量 / dotenv | 1.8.8 | 所有 AI 示例 |

---

## 本章小结

**三个核心问题回顾**：

1. **Python 和 Java 最反直觉的差别？** → 缩进即语法、动态类型（提示可选）、一切皆对象、无访问修饰符、鸭子类型（1.1 节）。
2. **示例里那些怪语法是什么？** → `@dataclass`（1.5.6）、`TypedDict`（1.5.7）、推导式（1.3.3）、`async/await`（1.6）、装饰器（1.5.8）——这五个是 AI 示例里的高频词。
3. **怎么写出一个能用的脚本？** → 抄 1.8.1 的骨架：`argparse` + `logging` + 业务函数 + `main()` + 退出码；然后照 1.9 节三个案例套。

**下一步**：

| 你的目标 | 去看 |
| --- | --- |
| 把脚本整理成项目、管好依赖 | 第二章《工程化环境》 |
| 写规范、可测试的项目结构 | 第三章《项目结构与开发规范》 |
| 把能力暴露成 HTTP 接口 | 第四章《FastAPI》 |
| 用 LangChain / RAG 做 AI 应用 | 第五章《AI 三大框架》 |
| 动手做一个完整项目 | 第六章《完整项目》 |
