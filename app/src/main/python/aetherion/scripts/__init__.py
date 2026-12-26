"""Helpers for app-hosted Aetherion scripts.

Scripts are plain Python modules that expose ``build_ui()`` and
``run(sdk, options, log=None)``. The host app loads the module, renders the
schema returned by ``build_ui()``, collects option values, and injects an
``AetherionSDK`` instance wired to its transport when calling ``run``.
"""
from typing import Any, Callable, Optional


class ScriptLogger:
    """Callable logger for scripts.

    Forwards each message to the host-provided ``log`` callback (for the
    in-app log view) and to ``sdk.misc.log_info`` (for the host log stream).
    Failures in either sink never interrupt the script.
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


__all__ = ["ScriptLogger"]
