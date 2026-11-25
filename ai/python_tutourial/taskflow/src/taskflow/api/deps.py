from fastapi import Depends, Request
from taskflow.respositories.user_repo import UserRepository
from taskflow.services.user_service import UserService
from typing import Annotated

def get_user_repository(request: Request) -> UserRepository:
    """
    获取UserRepository实例
    :return: UserRepository实例
    """
    return request.app.state.repository


def get_user_service(user_repo: UserRepository = Depends(get_user_repository)) -> UserService:
    """
    获取UserService实例
    :param user_repo: UserRepository实例，通过依赖注入获取
    :return: UserService实例
    """
    return UserService(user_repo)

UserServiceDep = Annotated[UserService, Depends(get_user_service)]