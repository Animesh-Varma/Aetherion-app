from .base import BaseModule


class MediaModule(BaseModule):
    """Device now-playing metadata exposed by the host (requires media.read scope)."""

    def now_playing(self):
        return self._sdk.execute_action(
            action="media.now_playing",
            action_type="READ",
        )
