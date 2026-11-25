"""本地假用户服务：演示"调用外部服务"时用，不依赖任何外部环境。

为什么要它？
    taskflow 的 `UserService` 会在创建/更新任务时校验负责人是否存在，
    校验方式是 HTTP 调用 `TASKFLOW_USER_SERVICE_URL`（默认 http://127.0.0.1:9999）。
    `TASKFLOW_USER_SERVICE_ENABLED=true` 打开校验后，如果没有这个服务在跑，
    请求会因为连不上而走"失败放行"，你依然看不到 422 —— 这正是很多同学
    "代码写了却没法验证"的原因。跑起这个假服务，校验链路就是真的了。

启动：
    python scripts/fake_user_service.py            # 监听 127.0.0.1:9999
    python scripts/fake_user_service.py --port 9999 --users alice,bob,carol

接口：
    GET /users/{username}  →  {"exists": true, "username": "alice"}
    GET /health            →  {"status": "ok"}
"""
from __future__ import annotations

import argparse
from collections.abc import Sequence

from fastapi import FastAPI
from pydantic import BaseModel

app = FastAPI(title="Fake User Service", description="taskflow 教学用的外部依赖")

# 已知用户名单，由命令行参数覆盖
KNOWN_USERS: set[str] = {"alice", "bob", "carol"}


class UserLookup(BaseModel):
    username: str
    exists: bool


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@app.get("/users/{username}", response_model=UserLookup)
async def get_user(username: str) -> UserLookup:
    """只做一件事：告诉你这个用户名在不在名单里。"""
    return UserLookup(username=username, exists=username in KNOWN_USERS)


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description="本地假用户服务")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=9999)
    parser.add_argument("--users", default="alice,bob,carol", help="已知用户，逗号分隔")
    args = parser.parse_args(argv)

    global KNOWN_USERS
    KNOWN_USERS = {u.strip() for u in args.users.split(",") if u.strip()}

    import uvicorn

    print(f"已知用户: {sorted(KNOWN_USERS)}")
    uvicorn.run(app, host=args.host, port=args.port, log_level="warning")


if __name__ == "__main__":
    main()
