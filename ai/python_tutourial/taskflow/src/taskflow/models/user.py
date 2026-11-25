"""
用户模型定义
"""

from pydantic import BaseModel,Field


class UserForm(BaseModel):
    """ 定义用户模型 """
    username: str = Field(..., description="用户名",min_length=1,max_length=200,example=["用户名"])  
    password: str = Field(..., description="密码",min_length=6,max_length=200,example=["密码"])