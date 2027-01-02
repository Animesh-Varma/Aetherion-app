"""Plugin metadata and compilation helpers for Aetherion plugins.

A plugin is a standalone Python module exposing:

- ``PLUGIN_ID``, ``PLUGIN_TITLE``, ``PLUGIN_DESCRIPTION``, ``PLUGIN_VERSION``
- a top-level literal ``PLUGIN_PERMISSIONS`` dict
- optional UI metadata: ``PLUGIN_ACTION_LABEL``, ``PLUGIN_CONFIRM_RUN``,
  ``PLUGIN_CONFIRM_TITLE``, ``PLUGIN_CONFIRM_MESSAGE``
- ``build_ui()`` and ``run(sdk, options, log)``

Command line::

    python -m aetherion.plugin_tools compile <plugins_dir> <out_dir>
    python -m aetherion.plugin_tools check <plugins_dir>

``compile`` compiles every plugin ``.py`` to a source-less ``.pyc`` in
``<out_dir>`` and writes a ``manifest.json`` with each plugin's declared
metadata. ``check`` loads each plugin, validates its metadata, literal
``PLUGIN_PERMISSIONS`` and ``build_ui()`` schema, and reports the count. The
app can load either bundled ``.py`` plugins or precompiled plugin bundles.
"""
import argparse
import ast
import importlib.util
import json
import py_compile
import re
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional

from . import sandbox

# Permission scopes understood by the app host. Plugins declare these names (not raw action
# names); the host rejects calls whose scope is not granted.
ALLOWED_ACTION_SCOPES = frozenset({
    "profile.read",
    "media.read",
    "notes.read",
    "notes.create",
    "notes.delete",
})
_HOSTNAME_LABEL = re.compile(r"^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

METADATA_FIELDS = (
    "PLUGIN_ID",
    "PLUGIN_TITLE",
    "PLUGIN_DESCRIPTION",
    "PLUGIN_VERSION",
    "PLUGIN_AUTHOR",
)
OPTIONAL_METADATA_FIELDS = (
    "PLUGIN_ACTION_LABEL",
    "PLUGIN_CONFIRM_RUN",
    "PLUGIN_CONFIRM_TITLE",
    "PLUGIN_CONFIRM_MESSAGE",
)
PERMISSION_KEYS = ("actions", "network_domains", "storage", "secrets", "background_work")


def load_plugin_file(path: Path):
    """Validate and load a plugin file in the restricted sandbox runtime."""
    try:
        return sandbox.load_plugin_module("aetherion_plugin_" + path.stem, str(path))
    except sandbox.SandboxViolation:
        raise
    except Exception as exc:
        raise ValueError(f"Cannot load plugin {path.name}: {exc}") from exc


def literal_permissions_from_source(path: Path) -> Dict[str, Any]:
    """Read the top-level literal ``PLUGIN_PERMISSIONS`` from source without importing it."""
    source = Path(path).read_text(encoding="utf-8")
    try:
        tree = sandbox.validate_source(source, filename=str(path))
    except sandbox.SandboxViolation as exc:
        raise ValueError(f"Plugin {path.name} failed sandbox validation: {exc}") from exc
    for node in tree.body:
        value_node = None
        names = []
        if isinstance(node, ast.Assign):
            value_node = node.value
            for target in node.targets:
                if isinstance(target, ast.Name):
                    names.append(target.id)
        elif isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
            value_node = node.value
            names.append(node.target.id)
        if "PLUGIN_PERMISSIONS" not in names:
            continue
        if value_node is None:
            raise ValueError(f"Plugin {path.name} has no PLUGIN_PERMISSIONS value")
        try:
            value = ast.literal_eval(value_node)
        except (ValueError, SyntaxError) as exc:
            raise ValueError(
                f"Plugin {path.name} PLUGIN_PERMISSIONS must be a static literal"
            ) from exc
        if not isinstance(value, dict):
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS must be a dict literal")
        return value
    raise ValueError(f"Plugin {path.name} is missing PLUGIN_PERMISSIONS")


def normalize_network_domains(value: Any, field: str = "network_domains") -> List[str]:
    """Validate exact HTTPS hostnames and return lowercase, de-duplicated entries.

    Accepted entries are canonical multi-label hostnames. Schemes, paths, ports, userinfo,
    wildcards, surrounding whitespace, leading/trailing dots, IP literals and invalid labels
    are rejected with a clear error instead of being silently repaired.
    """
    if not isinstance(value, list):
        raise ValueError(f"{field} must be a list of strings")
    result: List[str] = []
    for item in value:
        if not isinstance(item, str):
            raise ValueError(f"{field} entries must be strings")
        if not item:
            raise ValueError(f"{field} entry must not be empty; expected an exact hostname")
        if item != item.strip() or any(ch.isspace() for ch in item):
            raise ValueError(
                f"{field} entry must not contain whitespace; expected an exact hostname: {item!r}"
            )
        lower = item.lower()
        if any(token in lower for token in ("://", "/", "@", ":", "*", "?", "#")):
            raise ValueError(
                f"{field} entry must be an exact hostname without scheme, path, port, "
                f"userinfo, or wildcard: {item!r}"
            )
        if lower.startswith(".") or lower.endswith(".") or ".." in lower:
            raise ValueError(
                f"{field} entry is not a valid exact hostname (leading/trailing dot or empty "
                f"label): {item!r}"
            )
        if len(lower) > 253:
            raise ValueError(f"{field} entry is not a valid exact hostname (too long): {item!r}")
        labels = lower.split(".")
        if len(labels) < 2:
            raise ValueError(f"{field} entry must be a multi-label hostname: {item!r}")
        if any(not _HOSTNAME_LABEL.fullmatch(label) for label in labels):
            raise ValueError(f"{field} entry has an invalid hostname label: {item!r}")
        if labels[-1].isdigit():
            raise ValueError(
                f"{field} entry must be a hostname, not an IP address: {item!r}"
            )
        if lower not in result:
            result.append(lower)
    return result


def normalize_action_scopes(value: Any, field: str = "actions") -> List[str]:
    """Validate declared permission scopes and return lowercase, de-duplicated entries."""
    if not isinstance(value, list):
        raise ValueError(f"{field} must be a list of strings")
    result: List[str] = []
    for item in value:
        if not isinstance(item, str):
            raise ValueError(f"{field} entries must be strings")
        if not item:
            raise ValueError(f"{field} entry must not be empty")
        if item != item.strip() or any(ch.isspace() for ch in item):
            raise ValueError(f"{field} entry must not contain whitespace: {item!r}")
        lower = item.lower()
        if lower not in ALLOWED_ACTION_SCOPES:
            raise ValueError(
                f"{field} entry is not a supported permission scope: {item!r} "
                f"(expected one of: {', '.join(sorted(ALLOWED_ACTION_SCOPES))})"
            )
        if lower not in result:
            result.append(lower)
    return result


def _validate_permissions(path: Path, raw: Dict[str, Any]) -> Dict[str, Any]:
    for key in ("actions", "network_domains", "secrets"):
        if key not in raw:
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS missing {key}")
        value = raw[key]
        if not isinstance(value, list) or not all(isinstance(item, str) for item in value):
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS.{key} must be a list of strings")
    for key in ("storage", "background_work"):
        if key not in raw:
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS missing {key}")
        if not isinstance(raw[key], bool):
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS.{key} must be a bool")
    if "no_step" in raw and not isinstance(raw["no_step"], bool):
        raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS.no_step must be a bool")
    try:
        actions = normalize_action_scopes(
            raw["actions"], field="PLUGIN_PERMISSIONS.actions"
        )
    except ValueError as exc:
        raise ValueError(f"Plugin {path.name} {exc}") from exc
    try:
        domains = normalize_network_domains(
            raw["network_domains"], field="PLUGIN_PERMISSIONS.network_domains"
        )
    except ValueError as exc:
        raise ValueError(f"Plugin {path.name} {exc}") from exc
    return {
        "actions": actions,
        "network_domains": domains,
        "storage": raw["storage"],
        "secrets": list(raw["secrets"]),
        "background_work": raw["background_work"],
    }


def build_ui_schema(module: Any, plugin_name: str = "") -> Dict[str, Any]:
    """Call ``build_ui()`` and return a validated JSON-serializable UI schema."""
    build_ui = getattr(module, "build_ui", None)
    if not callable(build_ui):
        raise ValueError("Plugin " + (plugin_name or "?") + " missing callable build_ui()")
    built = build_ui()
    if hasattr(built, "to_schema") and callable(built.to_schema):
        schema = built.to_schema()
    elif isinstance(built, dict):
        schema = dict(built)
    else:
        raise ValueError(
            "Plugin " + (plugin_name or "?") + " build_ui() must return UIBuilder or a schema dict"
        )
    if not isinstance(schema, dict):
        raise ValueError("Plugin " + (plugin_name or "?") + " build_ui() schema must be a dict")
    settings = schema.get("settings")
    if not isinstance(settings, dict):
        raise ValueError("Plugin " + (plugin_name or "?") + " build_ui() schema missing settings dict")
    for key, field in settings.items():
        if not isinstance(key, str) or not isinstance(field, dict):
            raise ValueError(
                "Plugin " + (plugin_name or "?") + " build_ui() settings must map names to field dicts"
            )
        if "type" not in field or "label" not in field:
            raise ValueError(
                "Plugin " + (plugin_name or "?") + f" build_ui() field {key!r} missing type/label"
            )
    try:
        json.dumps(schema)
    except (TypeError, ValueError) as exc:
        raise ValueError(
            "Plugin " + (plugin_name or "?") + " build_ui() schema is not JSON-serializable"
        ) from exc
    return schema


def check_plugin_file(path: Path) -> Dict[str, Any]:
    """Validate sandbox safety, load and validate one plugin without running ``run()``."""
    sandbox.validate_file(str(path))
    literal_permissions = literal_permissions_from_source(path)
    module = load_plugin_file(path)
    info = metadata_from_module(module, path.stem)
    permissions = _validate_permissions(path, literal_permissions)
    declared = getattr(module, "PLUGIN_PERMISSIONS", None)
    if declared != literal_permissions:
        raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS is not a static top-level literal")
    schema = build_ui_schema(module, path.stem)
    if not callable(getattr(module, "run", None)):
        raise ValueError(f"Plugin {path.name} missing callable run(sdk, options, log)")
    info["permissions"] = permissions
    info["settings"] = sorted(schema["settings"].keys())
    info["module"] = path.stem
    return info


def check_plugins(src_dir: Path) -> List[Dict[str, Any]]:
    """Load each plugin in ``src_dir`` and validate metadata, permissions and UI schema."""
    src = Path(src_dir)
    if not src.is_dir():
        raise ValueError(f"Plugin directory does not exist: {src}")
    entries: List[Dict[str, Any]] = []
    seen_ids = set()
    for path in sorted(src.glob("*.py")):
        if path.name.startswith("_"):
            continue
        info = check_plugin_file(path)
        plugin_id = info["id"]
        if plugin_id in seen_ids:
            raise ValueError(f"Duplicate plugin id: {plugin_id}")
        seen_ids.add(plugin_id)
        entries.append(info)
    return entries


def metadata_from_module(module: Any, fallback_name: str = "") -> Dict[str, Any]:
    missing = [name for name in METADATA_FIELDS if not getattr(module, name, None)]
    if missing:
        raise ValueError(
            "Plugin " + (fallback_name or "?") + " missing metadata: " + ", ".join(missing)
        )
    info: Dict[str, Any] = {
        "id": str(getattr(module, "PLUGIN_ID")),
        "title": str(getattr(module, "PLUGIN_TITLE")),
        "description": str(getattr(module, "PLUGIN_DESCRIPTION")),
        "version": str(getattr(module, "PLUGIN_VERSION")),
        "author": str(getattr(module, "PLUGIN_AUTHOR")),
    }
    raw_permissions = getattr(module, "PLUGIN_PERMISSIONS", None)
    if isinstance(raw_permissions, dict):
        info["permissions"] = {
            "actions": normalize_action_scopes(
                raw_permissions.get("actions", []), field="PLUGIN_PERMISSIONS.actions"
            ),
            "network_domains": normalize_network_domains(
                raw_permissions.get("network_domains", []),
                field="PLUGIN_PERMISSIONS.network_domains",
            ),
            "storage": bool(raw_permissions.get("storage", False)),
            "secrets": [str(item) for item in raw_permissions.get("secrets", []) if str(item)],
            "background_work": bool(raw_permissions.get("background_work", False)),
        }
    for name, key in (
        ("PLUGIN_ACTION_LABEL", "action_label"),
        ("PLUGIN_CONFIRM_RUN", "confirm_run"),
        ("PLUGIN_CONFIRM_TITLE", "confirm_title"),
        ("PLUGIN_CONFIRM_MESSAGE", "confirm_message"),
    ):
        if hasattr(module, name):
            info[key] = getattr(module, name)
    return info


def compile_plugins(src_dir: Path, out_dir: Path) -> Dict[str, Any]:
    """Compile plugin .py files to .pyc files and write manifest.json."""
    src = Path(src_dir)
    out = Path(out_dir)
    if not src.is_dir():
        raise ValueError(f"Plugin source directory does not exist: {src}")
    out.mkdir(parents=True, exist_ok=True)
    entries: List[Dict[str, Any]] = []
    seen_ids = set()
    for path in sorted(src.glob("*.py")):
        if path.name.startswith("_"):
            continue
        sandbox.validate_file(str(path))
        literal_permissions = literal_permissions_from_source(path)
        permissions = _validate_permissions(path, literal_permissions)
        module = load_plugin_file(path)
        info = metadata_from_module(module, path.stem)
        declared = getattr(module, "PLUGIN_PERMISSIONS", None)
        if declared != literal_permissions:
            raise ValueError(f"Plugin {path.name} PLUGIN_PERMISSIONS is not a static top-level literal")
        info["permissions"] = permissions
        plugin_id = info["id"]
        if plugin_id in seen_ids:
            raise ValueError(f"Duplicate plugin id: {plugin_id}")
        seen_ids.add(plugin_id)
        pyc = out / f"{path.stem}.pyc"
        py_compile.compile(str(path), cfile=str(pyc), doraise=True)
        entry = dict(info)
        entry["module"] = path.stem
        entry["file"] = pyc.name
        entries.append(entry)
    manifest = {"format": 1, "plugins": entries}
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n")
    return manifest


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Aetherion plugin tooling")
    sub = parser.add_subparsers(dest="command", required=True)
    compile_cmd = sub.add_parser("compile", help="compile .py plugins to .pyc + manifest")
    compile_cmd.add_argument("src_dir")
    compile_cmd.add_argument("out_dir")
    check_cmd = sub.add_parser(
        "check", help="validate plugin metadata, permissions and build_ui() schema"
    )
    check_cmd.add_argument("src_dir")
    args = parser.parse_args(argv)
    if args.command == "compile":
        manifest = compile_plugins(Path(args.src_dir), Path(args.out_dir))
        print(f"compiled {len(manifest['plugins'])} plugins to {args.out_dir}")
        return 0
    if args.command == "check":
        try:
            entries = check_plugins(Path(args.src_dir))
        except ValueError as exc:
            print(f"plugin check failed: {exc}", file=sys.stderr)
            return 1
        print(f"checked {len(entries)} plugins in {args.src_dir}")
        return 0
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
