"""所有表模型的聚合点（多表场景的关键）。

约定：**一张表一个模块**（task.py / user.py / project.py ...），
      模块里定义 `XxxTable(SQLModel, table=True)`。

每新增一张表，做两件事：
1. 在 tables/ 下新建 <表名>.py，定义表类；
2. 在下面 import 进来并加进 __all__。

为什么必须在这里聚合？
SQLModel 靠 `SQLModel.metadata` 收集表定义，而"收集"发生在
**表模块被 import 的那一刻**。如果某个表模块从没被 import 过，
`create_all()` 就看不到它，建表时会漏掉——这是新手最容易踩的坑。
db/session.py 会 import 本模块，从而保证所有表都在建表前注册完毕。

（表特别多时，可把 tables/ 再按领域分包，只要 __init__ 里逐级 import 即可。）
"""
from taskflow.db.tables.task import TaskTable

__all__ = ["TaskTable"]
