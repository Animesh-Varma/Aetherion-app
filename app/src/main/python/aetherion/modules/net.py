from .base import BaseModule


class NetModule(BaseModule):
    """Allowlisted external JSON reads through the host network policy."""

    def get_json(self, url: str):
        return self._sdk.execute_action(
            action="net.get_json",
            action_type="READ",
            url=url,
        )
