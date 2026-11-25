



from taskflow.core.logger import logger
from taskflow.models.user import UserForm
from taskflow.respositories.user_repo import UserRepository


class UserService:

    def __init__(self,user_repo:UserRepository ):
        self.user_repo = user_repo

    async def register_user(self, userForm: UserForm) -> bool:
        # Implement user registration logic here
        logger.info(f"Registering user: {userForm.username}")
        if await self.user_repo.get_user_by_username(userForm.username):
            return False  # User already exists
        await self.user_repo.create_user(userForm)
        return True