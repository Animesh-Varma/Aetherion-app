"""Helpers for Aetherion plugins.

Plugins are standalone Python modules that expose metadata constants
(``PLUGIN_ID``, ``PLUGIN_TITLE``, ``PLUGIN_DESCRIPTION``, ``PLUGIN_VERSION``),
``build_ui()`` and ``run(sdk, options, log=None)``. The host app loads them,
renders the declared UI schema, and calls ``run`` with the collected options.
"""
from typing import Any, Callable, Optional


class PluginLogger:
    """Callable logger for plugins.

    Forwards each message to the host-provided ``log`` callback (the in-app
    activity view) and to ``sdk.misc.log_info``. Failures in either sink never
    interrupt the plugin.
    """

    def __init__(self, sdk: Any = None, callback: Optional[Callable[[str], None]] = None):
        self._sdk = sdk
        self._callback = callback

    def __call__(self, message: Any) -> None:
        text = str(message)
        if self._callback is not None:
            try:
                self._callback(text)
            except Exception:
                pass
        if self._sdk is not None:
            try:
                self._sdk.misc.log_info(text)
            except Exception:
                pass


ScriptLogger = PluginLogger

__all__ = ["PluginLogger", "ScriptLogger"]
