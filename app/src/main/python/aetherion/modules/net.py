from .base import BaseModule


class NetModule(BaseModule):
    """Allowlisted external JSON/text reads through the host network policy."""

    def get_json(self, url: str):
        return self._sdk.execute_action(
            action="net.get_json",
            action_type="READ",
            url=url,
        )

    def get_text(self, url: str):
        """Fetch an allowlisted HTTPS plain-text/XML response (never logged)."""
        return self._sdk.execute_action(
            action="net.get_text",
            action_type="READ",
            url=url,
        )
