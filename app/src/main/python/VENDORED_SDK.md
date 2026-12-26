# Vendored Aetherion-SDK snapshot

This app bundles a snapshot of `Aetherion-SDK` for the Plugins UI and native action contract.

- Source repository: `Animesh-Varma/Aetherion-SDK`
- Pinned commit: `951bcff`
- Synced files:
  - `app/src/main/python/aetherion/**` (Python package, excluding `__pycache__`)
  - `app/src/main/python/plugins/profile_viewer.py`, `plugins/set_note.py`,
    `plugins/euterpe.py` (from `examples/plugins/`) plus the `plugins/__init__.py`
    package marker
  - `app/src/main/python/aetherion_host.py` is app-owned and not part of the SDK snapshot
    digest

To update the snapshot, commit the SDK change first, copy the files from the pinned SDK commit,
update `VENDORED_SDK.txt` (commit and combined SHA-256 digest), and run the unit tests.
`VendoredSdkSyncTest` verifies the recorded commit and digest against the working tree so the app
and SDK cannot silently diverge.

Digest inputs are sorted `.py` files under `aetherion/` and `plugins/` (relative paths starting at
`app/src/main/python`); for each file the test hashes `relative_path + "\n" +
sha256(file bytes) + "\n"` and compares the combined SHA-256 with `VENDORED_SDK.txt`.
