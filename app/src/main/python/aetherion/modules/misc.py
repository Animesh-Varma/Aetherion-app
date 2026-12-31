from typing import Any, Dict, Optional
from .base import BaseModule

class MiscModule(BaseModule):
    def safely_stop(self, custom_action_payload: Optional[Dict] = None):
        return self._sdk.execute_action(action="misc.safely_stop", action_type="WRITE", custom_action_payload=custom_action_payload)

    def schedule_action(self, target_action: str, execution_time_unix: int, payload: Dict):
        """Schedules an action to be executed by the device at a specific UNIX timestamp."""
        return self._sdk.execute_action(action="misc.schedule", action_type="WRITE", target_action=target_action, execution_time_unix=execution_time_unix, payload=payload)

    def memory_save(self, key: str, value: Any):
        return self._sdk.execute_action(action="misc.memory_save", action_type="WRITE", key=key, value=value)

    def memory_retrieve(self, key: str):
        return self._sdk.execute_action(action="misc.memory_retrieve", action_type="READ", key=key)

    def emit_intent(self, intent_name: str, payload: Dict):
        return self._sdk.execute_action(action="misc.emit_intent", action_type="WRITE", intent_name=intent_name, payload=payload)

    def emit_exception(self, exception_name: str, message: str):
        return self._sdk.execute_action(action="misc.emit_exception", action_type="WRITE", exception_name=exception_name, message=message)

    def manage_exception(self, exception_id: str, resolution_action: str):
        """Tells the framework how to handle/resolve a caught exception."""
        return self._sdk.execute_action(action="misc.manage_exception", action_type="WRITE", exception_id=exception_id, resolution_action=resolution_action)

    def url_to_media_id(self, url: str):
        return self._sdk.execute_action(action="misc.url_to_media_id", action_type="READ", url=url)

    def shortcode_to_media_id(self, shortcode: str):
        return self._sdk.execute_action(action="misc.shortcode_to_media_id", action_type="READ", shortcode=shortcode)

    def session_pacing(self, enabled: bool):
        return self._sdk.execute_action(action="misc.session_pacing", action_type="WRITE", enabled=enabled)

    def log_info(self, message: str):
        return self._sdk.execute_action(action="misc.log_info", action_type="WRITE", message=message)

    def log_error(self, message: str):
        return self._sdk.execute_action(action="misc.log_error", action_type="WRITE", message=message)