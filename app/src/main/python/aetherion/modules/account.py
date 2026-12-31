from typing import Optional, Dict
from .base import BaseModule

class AccountModule(BaseModule):
    def block(self, username: str):
        return self._sdk.execute_action(action="account.block", action_type="WRITE", username=username)

    def restrict(self, username: str):
        return self._sdk.execute_action(action="account.restrict", action_type="WRITE", username=username)

    def add_close_friend(self, username: Optional[str] = None, thread_id: Optional[str] = None):
        return self._sdk.execute_action(action="account.add_close_friend", action_type="WRITE", username=username, thread_id=thread_id)

    def set_presence(self, is_online: bool):
        return self._sdk.execute_action(action="account.set_presence", action_type="WRITE", is_online=is_online)

    def mute(self, username: str, notes: bool = True, stories: bool = True):
        return self._sdk.execute_action(action="account.mute", action_type="WRITE", username=username, notes=notes, stories=stories)

    def set_request_spacing(self, enabled: bool, intensity: str = "MEDIUM"):
        return self._sdk.execute_action(action="account.set_request_spacing", action_type="WRITE", enabled=enabled, intensity=intensity)

    def configure_rate_limit(self, limit_config: Dict):
        return self._sdk.execute_action(action="account.configure_rate_limit", action_type="WRITE", limit_config=limit_config)

    def set_pagination(self, fetch_type: str, pagination_config: Dict):
        return self._sdk.execute_action(action="account.set_pagination", action_type="WRITE", fetch_type=fetch_type, pagination_config=pagination_config)

    def set_simulation_ping(self, cold_launch_ms: int, background_ms: int):
        return self._sdk.execute_action(action="account.set_simulation_ping", action_type="WRITE", cold_launch_ms=cold_launch_ms, background_ms=background_ms)

    def flag_local(self, reason: str):
        return self._sdk.execute_action(action="account.flag_local", action_type="WRITE", reason=reason)

    def flag_instagram(self, reason: str, target_id: str):
        return self._sdk.execute_action(action="account.flag_instagram", action_type="WRITE", reason=reason, target_id=target_id)