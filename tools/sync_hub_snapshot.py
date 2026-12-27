#!/usr/bin/env python3
"""Build app/src/main/assets/hub_snapshot.json from the sibling Aetherion-hub repo.

Only manifests, plugin READMEs and optional logos are bundled in the app snapshot; .py bundles
are never downloaded or cached by the app's metadata sync.
"""
import argparse
import json
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--hub", default=str(Path(__file__).resolve().parents[2] / "Aetherion-hub"))
    parser.add_argument(
        "--out",
        default=str(Path(__file__).resolve().parents[1] / "app/src/main/assets/hub_snapshot.json"),
    )
    args = parser.parse_args()
    hub = Path(args.hub)
    index = json.loads((hub / "plugins/index.json").read_text(encoding="utf-8"))
    plugins = []
    for entry in index.get("plugins", []):
        manifest = json.loads((hub / entry["manifest"]).read_text(encoding="utf-8"))
        readme = (hub / entry["readme"]).read_text(encoding="utf-8")
        item = {"id": entry["id"], "manifest": manifest, "readme": readme}
        logo_path = manifest.get("logo", "")
        if logo_path:
            expected = f"plugins/{entry['id']}/logo.svg"
            if not isinstance(logo_path, str) or logo_path != expected:
                raise SystemExit(f"unsafe logo path for {entry['id']}: {logo_path!r}")
            logo_file = hub / logo_path
            if not logo_file.is_file():
                raise SystemExit(f"missing logo for {entry['id']}: {logo_path}")
            item["logo"] = logo_file.read_text(encoding="utf-8")
        plugins.append(item)
    snapshot = {
        "schema": 1,
        "updated": index.get("updated", ""),
        "plugins": plugins,
    }
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(snapshot, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"wrote {out} ({len(plugins)} plugins, manifests/README/logos only)")


if __name__ == "__main__":
    main()
