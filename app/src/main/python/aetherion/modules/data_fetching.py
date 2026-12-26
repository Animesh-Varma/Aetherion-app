from typing import Optional
from .base import BaseModule

class DataFetchingModule(BaseModule):
    def get_recent_messages(self, limit: int = 50):
        return self._sdk.execute_action(action="data.get_recent_messages", action_type="READ", limit=limit)

    def get_username_to_thread_id(self, username: str):
        return self._sdk.execute_action(action="data.get_username_to_thread_id", action_type="READ", username=username)

    def get_user_story(self, username: str):
        return self._sdk.execute_action(action="data.get_user_story", action_type="READ", username=username)

    def get_user_latest_post(self, username: str):
        return self._sdk.execute_action(action="data.get_user_latest_post", action_type="READ", username=username)