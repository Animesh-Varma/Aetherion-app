# Vendored Aetherion-SDK snapshot

This app bundles a snapshot of `Aetherion-SDK` for the Scripts tab and Notes action contract.

- Source repository: `Animesh-Varma/Aetherion-SDK`
- Pinned commit: `2d2c59f` (tree at commit `2d2c59f17e650bff13469154352c5b99719f9d03`)
- Synced files:
  - `app/src/main/python/aetherion/**` (Python package, excluding `__pycache__`)
  - `app/src/main/python/scripts/notes_test.py` (from `examples/scripts/notes_test.py`)

To update the snapshot, copy the files from the pinned SDK commit, update `VENDORED_SDK.txt`
(commit and combined SHA-256 digest), and run the unit tests. `VendoredSdkSyncTest` verifies the
recorded commit and digest against the working tree so the app and SDK cannot silently diverge.

Digest inputs are sorted `.py` files under `aetherion/` plus `scripts/notes_test.py` (relative
paths starting at `app/src/main/python`); for each file the test hashes `relative_path + "\n" +
sha256(file bytes) + "\n"` and compares the combined SHA-256 with `VENDORED_SDK.txt`.
