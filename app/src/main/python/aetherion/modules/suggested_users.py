from .base import BaseModule

class SuggestedUsersModule(BaseModule):
    def parse(self):
        return self._sdk.execute_action(action="suggested_users.parse", action_type="READ")

    def refresh(self):
        return self._sdk.execute_action(action="suggested_users.refresh", action_type="READ")