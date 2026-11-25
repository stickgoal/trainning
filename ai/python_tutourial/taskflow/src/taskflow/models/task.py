from datetime import date

from pydantic import BaseModel,Field

class TaskForm(BaseModel):
    """ 定义task表单模型 """
    title: str = Field(..., description="任务标题",min_length=1,max_length=200,example=["任务标题"])  
    description: str | None = Field(default=None, description="任务描述",max_length=2000,example=["任务描述"])
    schedule: date |None = Field(default=None, description="任务计划时间",example=["2023-01-01"])
    