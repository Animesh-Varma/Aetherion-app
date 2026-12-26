"""Kotlin <-> Python bridge for app-hosted Aetherion plugins.

Loaded by Kotlin via ``Python.getInstance().getModule("aetherion_host")``.
All values crossing the boundary are JSON strings so the contract stays simple
and both sides stay testable without the other runtime.

Boundary objects supplied by Kotlin (Chaquopy represents them as Java objects):
  * ``bridge``    : has ``send(request_json: str) -> response_json: str``
  * ``log_sink``  : has ``log(message: str) -> None``
"""
import importlib
import importlib.util
import json
import os
import pkgutil
import re
from typing import Any, Dict, List, Optional

from aetherion import AetherionSDK
from aetherion.core.transport import BaseTransport

PLUGIN_PACKAGE = "plugins"
CUSTOM_PREFIX = "custom."
_MODULE_NAME = re.compile(r"^[A-Za-z_][A-Za-z0-9_]{0,63}$")
_CUSTOM_DIR: Optional[str] = None


def configure(custom_dir: str) -> None:
    """Set the app-private directory used for imported custom plugins."""
    global _CUSTOM_DIR
    _CUSTOM_DIR = str(custom_dir) if custom_dir else None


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


def _bundled_plugin_modules() -> List[str]:
    names = set()
    try:
        package = importlib.import_module(PLUGIN_PACKAGE)
    except Exception:
        return []
    try:
        for info in pkgutil.iter_modules(package.__path__):
            if not info.name.startswith("_") and _MODULE_NAME.match(info.name):
                names.add(PLUGIN_PACKAGE + "." + info.name)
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
                        names.add(PLUGIN_PACKAGE + "." + module_name)
    except Exception:
        pass
    return sorted(names)


def _custom_plugin_modules() -> List[str]:
    if not _CUSTOM_DIR or not os.path.isdir(_CUSTOM_DIR):
        return []
    stems = set()
    try:
        for file_name in os.listdir(_CUSTOM_DIR):
            if file_name.endswith(".py"):
                stem = file_name[:-3]
            elif file_name.endswith(".pyc"):
                stem = file_name[:-4]
            else:
                continue
            if stem.startswith("_") or not _MODULE_NAME.match(stem):
                continue
            stems.add(stem)
    except Exception:
        return []
    return sorted(CUSTOM_PREFIX + stem for stem in stems)


def _load_module(module_name: str) -> Any:
    if module_name.startswith(PLUGIN_PACKAGE + "."):
        short = module_name.split(".", 1)[1]
        if not _MODULE_NAME.match(short):
            raise ValueError("invalid plugin module name")
        return importlib.import_module(module_name)
    if module_name.startswith(CUSTOM_PREFIX):
        if not _CUSTOM_DIR:
            raise ValueError("custom plugin directory is not configured")
        short = module_name.split(".", 1)[1]
        if not _MODULE_NAME.match(short):
            raise ValueError("invalid plugin module name")
        for extension in (".py", ".pyc"):
            path = os.path.join(_CUSTOM_DIR, short + extension)
            if os.path.isfile(path):
                spec = importlib.util.spec_from_file_location(module_name, path)
                if spec is None or spec.loader is None:
                    raise ValueError("cannot load custom plugin")
                module = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(module)
                return module
        raise ValueError("custom plugin not found")
    raise ValueError("invalid plugin module name")


def _declared_permissions(module: Any) -> Dict[str, Any]:
    raw = getattr(module, "PLUGIN_PERMISSIONS", None)
    if not isinstance(raw, dict):
        raw = {}

    def string_list(key: str) -> List[str]:
        value = raw.get(key, [])
        if not isinstance(value, list):
            return []
        result = []
        for item in value:
            text = str(item).strip()
            if text and text not in result:
                result.append(text)
        return result

    return {
        "actions": string_list("actions"),
        "network_domains": [item.lower() for item in string_list("network_domains")],
        "storage": bool(raw.get("storage", False)),
        "secrets": string_list("secrets"),
    }


def _plugin_entry(module_name: str, module: Any) -> Dict[str, Any]:
    """Return only host-relevant discovery fields.

    Python module constants such as ``PLUGIN_TITLE``/``PLUGIN_AUTHOR``/``PLUGIN_VERSION`` are
    never trusted by the app for display or verification. Authoritative metadata comes from the
    app-owned bundled manifest or the Aetherion Hub manifest for that plugin bundle.
    """
    return {
        "module": module_name,
        "declared_permissions": _declared_permissions(module),
    }


def list_plugins() -> str:
    """Return discovered bundled and imported custom plugin modules as JSON."""
    plugins: List[Dict[str, Any]] = []
    seen = set()
    for module_name in _bundled_plugin_modules() + _custom_plugin_modules():
        if module_name in seen:
            continue
        try:
            module = _load_module(module_name)
            info = _plugin_entry(module_name, module)
        except Exception:
            continue
        seen.add(module_name)
        plugins.append(info)
    return json.dumps(plugins)


def build_ui(module_name: str) -> str:
    """Call the plugin's ``build_ui()`` and return the UI schema as JSON."""
    module = _load_module(module_name)
    ui = module.build_ui()
    schema = ui.to_schema() if hasattr(ui, "to_schema") else ui
    if not isinstance(schema, dict):
        raise ValueError("build_ui() must return UIBuilder or a schema dict")
    return json.dumps(schema)


def run(module_name: str, options_json: str, bridge: Any, log_sink: Any) -> str:
    """Call ``run(sdk, options, log)`` with a host-backed SDK and JSON options."""
    module = _load_module(module_name)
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


def inspect_plugin_file(path: str) -> str:
    """Validate a staged plugin file and return only declared permissions (not trusted metadata)."""
    if not path or not os.path.isfile(path):
        raise ValueError("plugin file not found")
    spec = importlib.util.spec_from_file_location("custom_inspect", path)
    if spec is None or spec.loader is None:
        raise ValueError("cannot load plugin file")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    if not callable(getattr(module, "build_ui", None)):
        raise ValueError("plugin must define build_ui()")
    if not callable(getattr(module, "run", None)):
        raise ValueError("plugin must define run(sdk, options, log)")
    return json.dumps({"ok": True, "declared_permissions": _declared_permissions(module)})
