from .base import BaseModule

class SearchModule(BaseModule):
    def query(self, search_text: str):
        return self._sdk.execute_action(action="search.query", action_type="READ", search_text=search_text)

    def select_username(self, username: str):
        return self._sdk.execute_action(action="search.select_username", action_type="READ", username=username)

    def select_media(self, media_id: str):
        return self._sdk.execute_action(action="search.select_media", action_type="READ", media_id=media_id)