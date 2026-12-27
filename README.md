<img src="docs/logo.svg" width="72" height="72" alt="Aetherion logo">

# Aetherion

**A local-first Android host for Notes, profiles and Python plugins.**

Repositories:

- **Aetherion-app** (this repo) — Android app, Notes, profiles and plugin manager.
- **Aetherion-SDK** — Python SDK, UI schema and plugin contract:
  <https://github.com/Animesh-Varma/Aetherion-SDK>
- **Aetherion-hub** — public plugin registry and storefront:
  <https://github.com/Animesh-Varma/Aetherion-hub> · <https://animesh-varma.github.io/Aetherion-hub/>

Contact: <animesh_varma@protonmail.com>

> **Status:** public v0.0.1 (Hedgehog) preview. An early proof of concept for devices and test
> accounts you control. Use a test account and comply with applicable platform terms.

Aetherion is an independent project, not affiliated with, authorized by, or endorsed by Meta
Platforms, Inc. or Instagram.

## Screenshots

| Profile (demo data) | Plugin Hub | Euterpe details | Install consent |
|---|---|---|---|
| <img src="docs/screenshots/profile.png" width="220" alt="Profile screen with demo data"> | <img src="docs/screenshots/hub.png" width="220" alt="Plugin Hub list"> | <img src="docs/screenshots/euterpe.png" width="220" alt="Euterpe plugin detail with harp logo"> | <img src="docs/screenshots/consent.png" width="220" alt="Install consent permissions page"> |

## Quick start

Requirements: JDK 17+, Android SDK, Python 3.14 (`python3.14`, or set `AETHERION_PYTHON`), and
a 64-bit Android device/emulator.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug --offline
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app, sign in with a test account, or choose **Preview demo UI** to inspect the screens
offline. **Accounts with 2FA are not currently supported.** Signed release builds read the
keystore configuration from environment variables or
`~/.config/aetherion/release.properties`; never commit keystores or passwords.

## Features

- **On-device session**: protected sign-in with Android Keystore support; session, device keys
  and settings stay on-device. Login is fail-closed and never falls back to plaintext or a
  software key.
- **Notes**: read, create/replace and delete Notes with text, styles or colors, music,
  location, GIF, audience and comments. Only Notes writes are exposed (no DMs, follows,
  posts or stories).
- **Profile viewer**: open profiles your signed-in account can view, including private mutuals.
- **Plugin manager**: the app ships no plugin `.py` files. Profile Viewer, Set Note and Euterpe
  are listed in the public Hub and installed only on explicit request. Installed Hub plugins
  show **Update available** when the latest Hub snapshot has a different version or bundle hash;
  updates always run the multi-page consent flow with hash and scope checks. Unofficial local
  files are unaffected.
  - Metadata sync fetches manifests, READMEs and optional logos only; pull-to-refresh or
    **Sync** updates the local cache.
  - Installing/updating shows plugin details and bundle SHA-256, requested scopes, then a final
    warning and explicit action. The host verifies the bundle hash and declared permissions
    before loading a plugin.
  - **Reviewed** means listed in the Aetherion Hub and reviewed by Aetherion maintainers;
    it is not a security audit. **Add plugin** imports local `.py` files as Unofficial after a
    warning and consent, even when the file matches a Hub bundle; local imports are not updated
    through the Hub.
  - Declared scopes are enforced by the host (actions, exact HTTPS hosts, storage, encrypted
    secrets, background work, `no_step`). Notes writes require per-run approval.
- **Plugin logs**: plugin activity appears in the Logs tab and plugin Activity panel with
  sensitive values redacted. Host preparation steps are grouped under a collapsible
  **Aetherion warm up** section.
- **Euterpe**: local now-playing is limited to user-selected **music apps** (default none) and
  updates from selected-app media sessions without network waiting; unselected local media is
  ignored. When no selected app is playing, the **on-by-default** username-only Last.fm fallback
  reads `lfm.xiffy.nl` best-effort (throttled >=8s): the live now-playing row when present, else
  the latest scrobbled track. When a track is found, **Attach music** (on by default) searches
  the music catalog and may attach an approximate match; matching can attach an unintended or
  close match, so it can be disabled for text-only Notes. Idle Notes never attach music. Idle
  text and themes/colors are configurable; after selected playback stops, the host waits a
  fixed two-minute idle grace before switching to the idle Note. Background auto-sync is
  experimental and requires separate explicit opt-in.
- **Set Note**: compose a Note with multi-line text, music/location/GIF pickers, styles,
  audience and comments.
- **Profile Viewer**: username lookup and in-app profile viewer.

## Security and limits

- Session cookies, device keys and settings are app-private and excluded from backup where
  applicable. Plugin secrets use Android Keystore encryption, are masked and are removed when
  a plugin is disabled or uninstalled. Logs redact usernames, tokens, cookies and secrets.
- Plugins run in a **restricted in-process Python sandbox** (not OS-process isolation), so only
  install plugins you trust.
- Accounts with 2FA (two-factor authentication) are not currently supported. Protocol
  behaviour and platform terms can change.
- Euterpe's fallback feed is a community service (not an official Last.fm API), reports live
  now-playing only when the user's scrobbler sends it and otherwise the latest scrobbled track,
  and may change or go offline. Local detection requires notification access and selected music
  apps.
- Background auto-sync is experimental; it uses a foreground service and notification, is
  subject to Android background limits and requires explicit opt-in.
- No cloud backend or broad device coverage.

## Licensing and notices

Copyright (C) 2026 Animesh Varma. Aetherion-app is licensed under **GPL-3.0-or-later**; see
[LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for bundled third-party
components (include notices with redistributed binaries). Contributions are accepted
inbound=outbound under GPL-3.0-or-later with a DCO `Signed-off-by:`; contact
<animesh_varma@protonmail.com>.
