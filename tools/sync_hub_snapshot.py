#!/usr/bin/env python3
"""Build app/src/main/assets/hub_snapshot.json from the sibling Aetherion-hub repo.

Only manifests and plugin READMEs are bundled in the app snapshot; .py bundles are never
downloaded or cached by the app's metadata sync.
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
        plugins.append({"id": entry["id"], "manifest": manifest, "readme": readme})
    snapshot = {
        "schema": 1,
        "updated": index.get("updated", ""),
        "plugins": plugins,
    }
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(snapshot, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"wrote {out} ({len(plugins)} plugins, manifests/README only)")


if __name__ == "__main__":
    main()
