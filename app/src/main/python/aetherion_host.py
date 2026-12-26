"""Kotlin <-> Python bridge for app-hosted Aetherion plugins.

Loaded by Kotlin via ``Python.getInstance().getModule("aetherion_host")``.
All values crossing the boundary are JSON strings so the contract stays simple
and both sides stay testable without the other runtime.

Boundary objects supplied by Kotlin (Chaquopy represents them as Java objects):
  * ``bridge``    : has ``send(request_json: str) -> response_json: str``
  * ``log_sink``  : has ``log(message: str) -> None``
"""
import importlib
import json
import os
import pkgutil
import re
from typing import Any, Dict, List

from aetherion import AetherionSDK
from aetherion.core.transport import BaseTransport

PLUGIN_PACKAGE = "plugins"
_MODULE_NAME = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")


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


def _iter_plugin_names() -> List[str]:
    names = set()
    try:
        package = importlib.import_module(PLUGIN_PACKAGE)
    except Exception:
        return []
    try:
        for info in pkgutil.iter_modules(package.__path__):
            if not info.name.startswith("_") and _MODULE_NAME.match(info.name):
                names.add(info.name)
    except Exception:
        pass
    try:
        package_file = getattr(package, "__file__", None)
        if package_file:
            manifest_path = os.path.join(os.path.dirname(package_file), "manifest.json")
            if os.path.isfile(manifest_path):
                data = json.loads(open(manifest_path, encoding="utf-8").read())
                for entry in data.get("plugins", []):
                    module_name = str(
                        entry.get("module")
                        or str(entry.get("file", "")).removesuffix(".pyc")
                    )
                    if _MODULE_NAME.match(module_name):
                        names.add(module_name)
    except Exception:
        pass
    return sorted(names)


def _plugin_metadata(module_name: str, module: Any) -> Dict[str, Any]:
    default_name = module_name.split(".")[-1]
    return {
        "module": module_name,
        "id": str(getattr(module, "PLUGIN_ID", default_name)),
        "title": str(getattr(module, "PLUGIN_TITLE", default_name)),
        "description": str(getattr(module, "PLUGIN_DESCRIPTION", "")),
        "version": str(getattr(module, "PLUGIN_VERSION", "0.0.0")),
        "action_label": str(getattr(module, "PLUGIN_ACTION_LABEL", "Run")),
        "confirm_run": bool(getattr(module, "PLUGIN_CONFIRM_RUN", False)),
        "confirm_title": str(getattr(module, "PLUGIN_CONFIRM_TITLE", "")),
        "confirm_message": str(getattr(module, "PLUGIN_CONFIRM_MESSAGE", "")),
    }


def list_plugins() -> str:
    """Return metadata for every discoverable bundled plugin as JSON."""
    plugins: List[Dict[str, Any]] = []
    seen = set()
    for short_name in _iter_plugin_names():
        module_name = PLUGIN_PACKAGE + "." + short_name
        try:
            module = importlib.import_module(module_name)
            info = _plugin_metadata(module_name, module)
        except Exception:
            continue
        plugin_id = info["id"]
        if not plugin_id or plugin_id in seen:
            continue
        seen.add(plugin_id)
        plugins.append(info)
    return json.dumps(plugins)


def build_ui(module_name: str) -> str:
    """Call the plugin's ``build_ui()`` and return the UI schema as JSON."""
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
                # A failing UI log sink must never abort the plugin.
                pass

    result = module.run(sdk, options, log_callback)
    if isinstance(result, (dict, list, str, int, float, bool)) or result is None:
        return json.dumps(result)
    return json.dumps(str(result))
