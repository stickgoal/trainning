"""路由注册顺序实验：固定路径 vs 动态路径，谁先注册谁生效。

FastAPI / Starlette 的路由匹配是**严格按注册顺序**的，没有 Spring MVC 那种
"更具体的路径优先"的自动排序。这个脚本用两个最小应用把差异跑给你看：

    python scripts/demo_route_order.py

输出：
    dynamic_first    GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的详情"}
    fixed_first      GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的统计结果"}

结论：先注册固定路径，再注册 /{task_id}。
"""
from __future__ import annotations

from fastapi import FastAPI
from fastapi.testclient import TestClient


def build_app(*, dynamic_first: bool) -> FastAPI:
    """两种注册顺序，内容完全一样，只有顺序不同。"""
    app = FastAPI()

    def stats() -> dict[str, object]:
        return {"code": 0, "data": "这是 /stats 的统计结果"}

    def detail(task_id: str) -> dict[str, object]:
        return {"code": 0, "data": f"这是 /{task_id} 的详情"}

    if dynamic_first:
        app.get("/tasks/{task_id}")(detail)
        app.get("/tasks/stats")(stats)
    else:
        app.get("/tasks/stats")(stats)
        app.get("/tasks/{task_id}")(detail)
    return app


def main() -> None:
    from loguru import logger

    logger.remove()  # 只看实验结论

    for label, dynamic_first in [("dynamic_first", True), ("fixed_first", False)]:
        client = TestClient(build_app(dynamic_first=dynamic_first))
        resp = client.get("/tasks/stats")
        print(f"{label:16s} GET /tasks/stats -> {resp.status_code} {resp.text}")


if __name__ == "__main__":
    main()
