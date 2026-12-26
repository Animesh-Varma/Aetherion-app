"""Plugin metadata and compilation helpers for Aetherion plugins.

A plugin is a standalone Python module exposing:

- ``PLUGIN_ID``, ``PLUGIN_TITLE``, ``PLUGIN_DESCRIPTION``, ``PLUGIN_VERSION``
- optional UI metadata: ``PLUGIN_ACTION_LABEL``, ``PLUGIN_CONFIRM_RUN``,
  ``PLUGIN_CONFIRM_TITLE``, ``PLUGIN_CONFIRM_MESSAGE``
- ``build_ui()`` and ``run(sdk, options, log)``

Command line::

    python -m aetherion.plugin_tools compile <plugins_dir> <out_dir>

compiles every plugin ``.py`` to a source-less ``.pyc`` in ``<out_dir>`` and
writes a ``manifest.json`` with each plugin's declared metadata. The app can
load either bundled ``.py`` plugins or precompiled plugin bundles.
"""
import argparse
import importlib.util
import json
import py_compile
from pathlib import Path
from typing import Any, Dict, List, Optional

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


def load_plugin_file(path: Path):
    """Load a plugin file by path without requiring it to be on sys.path."""
    spec = importlib.util.spec_from_file_location("aetherion_plugin_" + path.stem, str(path))
    if spec is None or spec.loader is None:
        raise ValueError(f"Cannot load plugin: {path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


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
            "actions": [str(item) for item in raw_permissions.get("actions", []) if str(item)],
            "network_domains": [str(item) for item in raw_permissions.get("network_domains", []) if str(item)],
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
        module = load_plugin_file(path)
        info = metadata_from_module(module, path.stem)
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
    args = parser.parse_args(argv)
    if args.command == "compile":
        manifest = compile_plugins(Path(args.src_dir), Path(args.out_dir))
        print(f"compiled {len(manifest['plugins'])} plugins to {args.out_dir}")
        return 0
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
