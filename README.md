# Aetherion

**A local-first Android host for Notes, native session work and Python plugins.**

Repositories:

- **Aetherion-app** (this repo) — Android host, native transport, Notes and plugin manager.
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

Requirements: JDK 17+, Android SDK (`minSdk 29`, `targetSdk 36`), Python 3.14 for the embedded
Chaquopy runtime, and a 64-bit Android device/emulator.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug --offline
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app, sign in with a test account, or choose **Preview demo UI** to inspect the screens
offline. Debug builds use `arm64-v8a` + `x86_64`. Signed release builds read the keystore
configuration from environment variables or `~/.config/aetherion/release.properties`; never
commit keystores or passwords.

## Features

- **Native session**: v460-style CAA login flow with Android Keystore attestation and an
  embedded Cronet transport; session, device keys and settings stay on-device. Login is
  fail-closed: missing encryption/attestation material aborts instead of falling back to
  plaintext or a software key.
- **Native Notes**: read, create/replace and delete Notes with text, custom styles or normal
  colors, music, location, GIF, visibility (Friends/Close Friends) and comments. Only Notes
  writes are exposed (no DMs, follows, post/story publishing).
- **Profile viewer**: open profiles your signed-in account can view, including private mutuals.
- **Plugin manager**: the app ships no plugin `.py` files. All three v0.0.1 plugins (Profile
  Viewer, Set Note, Euterpe) are listed in the public Hub and installed on explicit request.
  Installed Hub plugins show **Update available** when the latest Hub snapshot has a different
  manifest version or bundle hash; updating always runs the explicit multi-page consent flow
  (hash/scope verification). Unofficial local files are unaffected.
  - Metadata sync fetches manifests, READMEs and optional logos only (never `.py` code);
    pull-to-refresh or **Sync** updates the local cache.
  - Installing/updating uses a multi-page consent flow: plugin details and bundle SHA-256,
    requested scopes, then the final warning and explicit action. A short read timer gates Hub
    installs; the host verifies the bundle hash and statically declared permissions before
    loading a plugin.
  - **Reviewed in Hub** means listed in the Aetherion Hub and reviewed by Aetherion
    maintainers; it is not a security audit. Local **Add plugin** imports `.py` files as
    Unofficial after a warning and consent.
  - Declared scopes are enforced by the host (actions, exact HTTPS network hosts, storage,
    encrypted secrets, background work, `no_step`). Notes writes require per-run approval.
  - Plugins run in the embedded Python runtime under a **restricted in-process sandbox**
    (AST import/builtin/attribute validation + runtime allowlist; not OS-process isolation).
- **Plugin logs**: plugin activity is shown in the Logs tab and plugin Activity panel with
  sensitive values redacted. Host-performed native preparation steps are grouped under a
  collapsible **Aetherion warm up** section.
- **Euterpe**: local now-playing is limited to user-selected **music apps** (app picker,
  default none) and updates event-driven from selected-app media sessions without network
  waiting; unselected local media is ignored. When no selected app is playing, the
  **on-by-default** username-only Last.fm fallback reads `lfm.xiffy.nl` best-effort (throttled
  >=8s): live now-playing row when present, else the latest scrobbled track. No Instagram music
  attachment is performed. Idle Notes, themes/colors and two-minute idle grace remain.
  Background auto-sync is experimental and requires separate explicit opt-in.
- **Set Note**: composer with multi-line text, music/location/GIF pickers, styles, audience and
  comments.
- **Profile Viewer**: username lookup and in-app profile viewer.

## Security and limits

- Session cookies, device keys and settings are app-private and excluded from backup where
  applicable. Plugin secrets use Android Keystore AES-GCM storage, are masked and are removed
  when a plugin is disabled/uninstalled. Logs redact usernames, tokens, cookies and secrets.
- External plugin network reads are limited to exact HTTPS hosts declared in the manifest and
  consent snapshot. Plugin code is validated by the restricted sandbox at inspect, load and
  run; dynamic permissions and disallowed imports/builtins/private attributes are rejected.
  This is in-process Python restriction, not OS-process isolation, so only install plugins you
  trust.
- 2FA login is not supported. Protocol behaviour and platform terms can change.
- Euterpe's fallback feed is a community service (not an official Last.fm API), reports live
  now-playing only when the user's scrobbler sends it and otherwise the latest scrobbled track,
  and may change or go offline. Local detection requires notification access and selected music
  apps. Euterpe deliberately does not attach Instagram music to Notes.
- Background auto-sync is experimental; it uses a foreground service and notification, is
  subject to Android background limits and requires explicit opt-in.
- No cloud backend or broad device coverage. The APK embeds Chaquopy/Python and Cronet, so it
  is large (~90 MB); `zstd-jni` 1.5.7-11 provides 16 KB page-aligned native libraries.

## Licensing and notices

Copyright (C) 2026 Animesh Varma. Aetherion-app is licensed under **GPL-3.0-or-later**; see
[LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for bundled third-party
components (include notices with redistributed binaries). The vendored Aetherion-SDK snapshot
is GPL-3.0-or-later and pinned in `app/src/main/python/VENDORED_SDK.txt`. Contributions are
accepted inbound=outbound under GPL-3.0-or-later with a DCO `Signed-off-by:`; contact
<animesh_varma@protonmail.com>.
