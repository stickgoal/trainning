import asyncio
from datetime import datetime 

async def task(name,delay):
    print(f"{datetime.now()} 任务 {name} 开始")
    await asyncio.sleep(delay)
    print(f"{datetime.now()} 任务 {name} 完成")

async def main():

    await asyncio.gather(
        task("A", 2),
        task("B", 1),
        task("C", 3)
    )

asyncio.run(main())