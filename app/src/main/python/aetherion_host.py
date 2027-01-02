"""Kotlin <-> Python bridge for app-hosted Aetherion plugins.

Loaded by Kotlin via ``Python.getInstance().getModule("aetherion_host")``.
All values crossing the boundary are JSON strings so the contract stays simple
and both sides stay testable without the other runtime.

Discovery and import inspection are **static** (file names + AST) and never import or execute
custom plugin code. Plugin modules are imported only by ``build_ui``/``run`` after the host has
obtained consent and the plugin is enabled.

Boundary objects supplied by Kotlin (Chaquopy represents them as Java objects):
  * ``bridge``    : has ``send(request_json: str) -> response_json: str``
  * ``log_sink``  : has ``log(message: str) -> None``
"""
import ast
import importlib
import importlib.util
import json
import os
import pkgutil
import re
from typing import Any, Dict, List, Optional

from aetherion import AetherionSDK, sandbox
from aetherion.core.transport import BaseTransport
from aetherion.plugin_tools import normalize_action_scopes, normalize_network_domains

PLUGIN_PACKAGE = "plugins"
CUSTOM_PREFIX = "custom."
_MODULE_NAME = re.compile(r"^[A-Za-z_][A-Za-z0-9_]{0,63}$")
_CUSTOM_DIR: Optional[str] = None
_LOADED_MODULES: Dict[tuple, Any] = {}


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


def _empty_permissions() -> Dict[str, Any]:
    return {
        "actions": [],
        "network_domains": [],
        "storage": False,
        "secrets": [],
        "background_work": False,
        "no_step": False,
    }


def _normalize_permissions(raw: Any) -> Dict[str, Any]:
    if not isinstance(raw, dict):
        raise ValueError("PLUGIN_PERMISSIONS must be a dict")

    def string_list(key: str) -> List[str]:
        value = raw.get(key, [])
        if not isinstance(value, list):
            raise ValueError(f"PLUGIN_PERMISSIONS.{key} must be a list")
        result: List[str] = []
        for item in value:
            if not isinstance(item, str):
                raise ValueError(f"PLUGIN_PERMISSIONS.{key} entries must be strings")
            text = item.strip()
            if text and text not in result:
                result.append(text)
        return result

    storage = raw.get("storage", False)
    if not isinstance(storage, bool):
        raise ValueError("PLUGIN_PERMISSIONS.storage must be a bool")
    background_work = raw.get("background_work", False)
    if not isinstance(background_work, bool):
        raise ValueError("PLUGIN_PERMISSIONS.background_work must be a bool")
    no_step = raw.get("no_step", False)
    if not isinstance(no_step, bool):
        raise ValueError("PLUGIN_PERMISSIONS.no_step must be a bool")
    return {
        "actions": normalize_action_scopes(
            raw.get("actions", []), field="PLUGIN_PERMISSIONS.actions"
        ),
        "network_domains": normalize_network_domains(
            raw.get("network_domains", []),
            field="PLUGIN_PERMISSIONS.network_domains",
        ),
        "storage": storage,
        "secrets": string_list("secrets"),
        "background_work": background_work,
        "no_step": no_step,
    }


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


def _custom_plugin_path(module_name: str) -> Optional[str]:
    if not module_name.startswith(CUSTOM_PREFIX) or not _CUSTOM_DIR:
        return None
    short = module_name.split(".", 1)[1]
    if not _MODULE_NAME.match(short):
        return None
    for extension in (".py", ".pyc"):
        path = os.path.join(_CUSTOM_DIR, short + extension)
        if os.path.isfile(path):
            return path
    return None


def _load_module(module_name: str) -> Any:
    """Load a plugin module in the restricted sandbox for build_ui()/run() only.

    Callers must only invoke this after consent and while the plugin is enabled. Discovery and
    inspection never call this; compiled .pyc modules are rejected because they cannot be
    statically sandbox-validated.
    """
    if module_name.startswith(PLUGIN_PACKAGE + "."):
        short = module_name.split(".", 1)[1]
        if not _MODULE_NAME.match(short):
            raise ValueError("invalid plugin module name")
        try:
            spec = importlib.util.find_spec(module_name)
        except Exception:
            spec = None
        origin = getattr(spec, "origin", None) if spec is not None else None
        if not isinstance(origin, str) or not origin.endswith(".py"):
            raise ValueError("bundled plugin must be a sandboxable .py module")
        return _load_cached_module(module_name, origin)
    if module_name.startswith(CUSTOM_PREFIX):
        if not _CUSTOM_DIR:
            raise ValueError("custom plugin directory is not configured")
        short = module_name.split(".", 1)[1]
        if not _MODULE_NAME.match(short):
            raise ValueError("invalid plugin module name")
        path = _custom_plugin_path(module_name)
        if not path:
            raise ValueError("custom plugin not found")
        if not path.endswith(".py"):
            raise ValueError("compiled plugin bundles cannot be loaded by the sandbox; use a .py file")
        return _load_cached_module(module_name, path)
    raise ValueError("invalid plugin module name")


def _load_cached_module(module_name: str, path: str) -> Any:
    """Keep plugin module globals across build_ui/run calls, invalidating on file changes."""
    stat = os.stat(path)
    key = (module_name, os.path.abspath(path), stat.st_mtime_ns, stat.st_size)
    cached = _LOADED_MODULES.get(key)
    if cached is not None:
        return cached
    for old_key in [k for k in _LOADED_MODULES if k[0] == module_name]:
        _LOADED_MODULES.pop(old_key, None)
    module = sandbox.load_plugin_module(module_name, path)
    _LOADED_MODULES[key] = module
    return module


def forget_plugin(module_name: Optional[str] = None) -> None:
    """Drop cached module state for one plugin (disable/delete/update) or all plugins."""
    if module_name is None:
        _LOADED_MODULES.clear()
        return
    for key in [k for k in _LOADED_MODULES if k[0] == module_name]:
        _LOADED_MODULES.pop(key, None)


def _parse_plugin_source(path: str) -> ast.Module:
    if not path.endswith(".py"):
        raise ValueError("custom plugin inspection requires a .py source file")
    try:
        source = open(path, encoding="utf-8").read()
    except Exception:
        raise ValueError("cannot read plugin source")
    try:
        return ast.parse(source, filename=os.path.basename(path))
    except Exception:
        raise ValueError("plugin source could not be parsed")


def _validate_plugin_ast(tree: ast.Module, filename: str = "<plugin>") -> None:
    sandbox.validate_ast(tree, filename)
    functions = {
        node.name
        for node in tree.body
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))
    }
    if "build_ui" not in functions:
        raise ValueError("plugin must define a top-level build_ui() function")
    if "run" not in functions:
        raise ValueError("plugin must define a top-level run(sdk, options, log) function")


def _static_permissions(tree: ast.Module) -> Dict[str, Any]:
    """Extract a literal top-level PLUGIN_PERMISSIONS without executing plugin code."""
    permissions: Dict[str, Any] = _empty_permissions()
    for node in tree.body:
        if isinstance(node, ast.Assign):
            targets = node.targets
            value = node.value
        elif isinstance(node, ast.AnnAssign) and node.value is not None:
            targets = [node.target]
            value = node.value
        else:
            continue
        if not any(
            isinstance(target, ast.Name) and target.id == "PLUGIN_PERMISSIONS"
            for target in targets
        ):
            continue
        try:
            raw = ast.literal_eval(value)
        except Exception:
            raise ValueError("PLUGIN_PERMISSIONS must be a static literal")
        permissions = _normalize_permissions(raw)
    return permissions


def _inspect_python_file(path: str) -> Dict[str, Any]:
    tree = _parse_plugin_source(path)
    _validate_plugin_ast(tree, path)
    return _static_permissions(tree)


def list_plugins() -> str:
    """Return discovered plugin modules without importing or executing plugin code.

    Declared scopes for custom ``.py`` files come from static AST extraction of the literal
    ``PLUGIN_PERMISSIONS`` assignment. Bundled plugin metadata/scopes come from the app-owned
    manifest; their Python modules are imported only when opened/run after consent.
    """
    plugins: List[Dict[str, Any]] = []
    seen = set()
    for module_name in _bundled_plugin_modules():
        if module_name in seen:
            continue
        seen.add(module_name)
        plugins.append(
            {"module": module_name, "declared_permissions": _empty_permissions()}
        )
    for module_name in _custom_plugin_modules():
        if module_name in seen:
            continue
        path = _custom_plugin_path(module_name)
        if not path:
            continue
        try:
            if path.endswith(".py"):
                permissions = _inspect_python_file(path)
            else:
                # Compiled custom modules need a sidecar/Hub manifest; never execute them
                # for discovery. Scope-less until then.
                permissions = _empty_permissions()
        except Exception:
            continue
        seen.add(module_name)
        plugins.append(
            {"module": module_name, "declared_permissions": permissions}
        )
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
    """Validate a staged .py plugin statically and return only declared permissions.

    Never imports or executes the plugin file; Python metadata constants are not read/trusted.
    Returns ``{"ok": False, "error": "..."}`` for unsafe/invalid files so the app can show a
    clear user-facing rejection message.
    """
    try:
        if not path or not os.path.isfile(path):
            raise ValueError("plugin file not found")
        if not str(path).endswith(".py"):
            raise ValueError("custom plugin inspection requires a .py source file")
        permissions = _inspect_python_file(path)
        return json.dumps({"ok": True, "declared_permissions": permissions})
    except Exception as exc:
        message = str(exc).strip() or "plugin failed sandbox validation"
        return json.dumps({"ok": False, "error": message})
