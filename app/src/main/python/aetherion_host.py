"""Kotlin <-> Python bridge for the Aetherion Scripts prototype.

Loaded by Kotlin via ``Python.getInstance().getModule("aetherion_host")``.
All values crossing the boundary are JSON strings so the contract stays simple
and both sides stay testable without the other runtime.

Boundary objects supplied by Kotlin (Chaquopy represents them as Java objects):
  * ``bridge``    : has ``send(request_json: str) -> response_json: str``
  * ``log_sink``  : has ``log(message: str) -> None``
"""
import importlib
import json
from typing import Any, Dict

from aetherion import AetherionSDK
from aetherion.core.transport import BaseTransport


class _HostTransport(BaseTransport):
    """BaseTransport that forwards each SDK action envelope to the Kotlin host."""

    def __init__(self, bridge: Any):
        self._bridge = bridge

    def send(self, request: Dict[str, Any]) -> Dict[str, Any]:
        raw = self._bridge.send(json.dumps(request))
        if not isinstance(raw, str):
            raw = str(raw)
        response = json.loads(raw)
        if not isinstance(response, dict):
            raise ValueError("host transport response must be a JSON object")
        return response


def build_ui(module_name: str) -> str:
    """Call the script's ``build_ui()`` and return the UI schema as JSON."""
    module = importlib.import_module(module_name)
    ui = module.build_ui()
    schema = ui.to_schema() if hasattr(ui, "to_schema") else ui
    if not isinstance(schema, dict):
        raise ValueError("build_ui() must return UIBuilder or a schema dict")
    return json.dumps(schema)


def run(module_name: str, options_json: str, bridge: Any, log_sink: Any) -> str:
    """Call ``run(sdk, options, log)`` with a host-backed SDK and JSON options."""
    module = importlib.import_module(module_name)
    options = json.loads(options_json) if options_json else {}
    if not isinstance(options, dict):
        raise ValueError("options must be a JSON object")
    sdk = AetherionSDK(transport=_HostTransport(bridge))

    def log_callback(message: Any) -> None:
        if log_sink is not None:
            try:
                log_sink.log(str(message))
            except Exception:
                # A failing UI log sink must never abort the script.
                pass

    result = module.run(sdk, options, log_callback)
    if isinstance(result, (dict, list, str, int, float, bool)) or result is None:
        return json.dumps(result)
    return json.dumps(str(result))
