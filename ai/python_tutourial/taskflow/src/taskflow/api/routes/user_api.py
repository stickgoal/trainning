"""
用户管理API
- 用户注册
- 用户登录

"""
from fastapi import APIRouter
from taskflow.models.common.result import Result
from taskflow.core.logger import logger
from taskflow.models.user import UserForm
from taskflow.api.deps import UserServiceDep


router = APIRouter(prefix="/user", tags=["用户管理"])

class UserAPI:
    
    @router.post("/register")
    async def register(userForm: UserForm,user_service: UserServiceDep) -> Result:
        """
        用户注册
        :param username: 用户名
        :param password: 密码
        :return: Result对象，包含注册结果,result.success表示注册是否成功，result.message包含注册结果信息
        """
        logger.info(f"用户注册请求：{userForm}") # Pydantic提供的类似toString效果
        await user_service.register_user(userForm)
        return Result(success=True, message="注册成功") #pydantic提供的全参构造器方法