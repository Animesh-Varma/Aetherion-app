# AETHERION

**Local-first Android automation host for native protocol research, Notes automation, and embedded Python scripts.**

> [!NOTE]
> **Pre-release `v0.0.2-poc`**
>
> Aetherion is an early Proof-of-Concept (PoC) alpha. This README documents the `v0.0.2-poc` pre-release: native login using the captured v460 CAA flow with embedded Cronet, native Notes read/create/delete, normal session warm-up traffic, and an app-hosted Python Scripts tab powered by Chaquopy.
>
> It is **not production-ready**. Protocol behaviour is inferred from observed client traffic and can change without notice. Use it only on a device and test account you own, for security research and protocol analysis, in accordance with applicable platform terms. Read [Known limitations](#known-limitations) before building or running it.
>
> **Development after `v0.0.2-poc`:** `master` now ships two user-facing Scripts tab scripts — **View profile** (look up a username and open the profile in an in-app viewer) and **Set note** (share a note with text, audience, and a native music picker). These are not in the published `v0.0.2-poc` APK; they are queued for the next pre-release. Current unit tests: 163.

[![Version](https://img.shields.io/badge/Version-v0.0.2--poc-blue?style=flat-square&logo=android)](#)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-green.svg?style=flat-square)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0+-purple.svg?style=flat-square&logo=kotlin)](#)
[![Jetpack Compose](https://img.shields.io/badge/UI-Material_3-4285F4?style=flat-square&logo=jetpackcompose)](#)

Aetherion explores an on-device alternative to browser automation and static API wrappers: a native Android host that derives device telemetry from the runtime, keeps cryptographic material in Android Keystore, performs the observed Instagram login handshake locally, and exposes typed actions to an embedded Python SDK. The long-term direction is a local automation host with a plugin/SDK layer; the current release is a focused PoC covering login, Notes, read-only session warm-up, and the Scripts runtime.

---

<h3 align="center">Contents</h3>

<p align="center">
  <a href="#current-release">Current release</a> •
  <a href="#architecture">Architecture</a> •
  <a href="#features">Features</a> •
  <a href="#how-it-works">How it works</a> •
  <a href="#build-and-run">Build and run</a> •
  <a href="#known-limitations">Known limitations</a> •
  <a href="#technical-stack">Tech stack</a> •
  <a href="#license-and-third-party-components">License</a> •
  <a href="#disclaimer">Disclaimer</a>
</p>

---

## Current release

`v0.0.2-poc` is a pre-release PoC. The release notes are in
[RELEASE-NOTES-v0.0.2-poc.md](RELEASE-NOTES-v0.0.2-poc.md).

The following has been exercised against a live test account on one rooted physical Android test
device, with unit tests in this repository:

- **Native v460 CAA login** — completed on-device using the captured login flow, Keystore-backed
  attestation material, and embedded Cronet. Resulting session cookies and profile data persisted
  on-device; profile hydration succeeded.
- **Native Notes API** — read (profile note, inbox tray, own note), create (text, colour/custom
  style, visibility including Close Friends, music, location, GIF), and delete. Music, location,
  GIF, Close Friends, and delete flows were exercised live and cleaned up.
- **Normal session warm-up** — read-only follower/feed/DM-inbox-adjacent requests run after
  login/profile load so a fresh session is not only a login request. No mutations are sent by
  the warm-up, which stops on the first failure.
- **Scripts tab** — embedded Python 3.14 runtime via Chaquopy; the bundled `notes_test` script
  renders a dynamic 27-field schema (9 persistent fields), dispatches SDK actions to the Kotlin
  host, requires per-run approval for write actions, and shows logs/results.
- **Unit tests** — 146 tests covering login parsing/payloads, attestation, Notes parsing,
  warm-up sequencing, scripts schema/transport/persistence, and header/crypto utilities.

What was **not** verified broadly: behaviour across other devices, Android versions, regions,
accounts, or network conditions; all Notes variants (for example every custom emoji/theme
combination); 2FA login; and reliability under platform rate limiting or schema drift. See
[Known limitations](#known-limitations).

---

## Architecture

```
Aetherion-app (this repository)
├─ Kotlin / Jetpack Compose host
│  ├─ Native login flow + Android Keystore attestation
│  ├─ Cronet first-party transport + OkHttp/Retrofit stack
│  ├─ Native Notes API, payload builders, picker helpers, warm-up
│  ├─ Scripts runtime + approval gate + persistence
│  └─ Embedded Python 3.14 runtime (Chaquopy 17.2)
│
├─ Aetherion-SDK (vendored snapshot under app/src/main/python/aetherion/)
│  ├─ Typed action contract (READ / WRITE)
│  ├─ UI schema builder (fields, dropdowns, music picker, persistent values)
│  └─ Notes/profile modules + script contract
│
└─ Scripts (app/src/main/python/scripts/)
   └─ Allowlisted Python scripts: profile_viewer.py, set_note.py
```

- **`Aetherion-app` (this repository):** the Android host. It owns device telemetry, login,
  session persistence, network transport, host-side action classification/approval, Notes
  operations, warm-up, and the Compose UI.
- **`Aetherion-SDK`** ([Animesh-Varma/Aetherion-SDK](https://github.com/Animesh-Varma/Aetherion-SDK)):
  the Python SDK and action contract. A snapshot is bundled into the app at build time; the SDK
  validates and builds action envelopes, while the Kotlin host is authoritative for permissions,
  approvals, and execution.
- **`Aetherion-Hub` (planned):** the future plugin registry/ecosystem layer. Not part of this
  PoC release.

---

## Features

- **Dynamic device profile:** reads hardware/network/display capabilities from the Android
  runtime instead of relying on hardcoded fingerprints.
- **Native login transport:** captured v460 CAA login flow over embedded Cronet, with the
  observed pre-login bootstrap/attestation requests and session cookie persistence.
- **Android Keystore cryptography:** hardware-backed key generation and signing; USDID/ZCA
  attestation headers; `#PWD_INSTAGRAM:4` password payload encryption via BouncyCastle.
- **Normal session warm-up:** best-effort read-only requests after profile load (reels tray,
  feed timeline, latest reel media, icebreakers, pending-request preview, Notes inbox tray,
  optional news inbox) with jitter and fail-stop behaviour.
- **Native Notes API:**
  - Read: `notes.parse` (profile, inbox tray, own scope); profile-note data and inbox-tray
    parsing, sparse-tray merge, and cached own-note ID.
  - Create: text and attachments (music, location, GIF), colours/custom themes, visibility
    (`ALL`, `FRIENDS`, `CLOSE_FRIENDS`), comments toggle, and captured enum/constants.
  - Delete: own note by ID.
  - Picker/search helpers for music, location, GIF, and Close Friends list reading (Close Friends
    membership mutations are intentionally not exposed).
  - Host-side action registry marks Notes writes `SIDE_EFFECT_WRITE`/`DELETE`; a valid approval
    grant for that exact action is required before the handler executes a write.
- **Scripts tab (current `master`):** the app hosts Python scripts inside a 64-bit Chaquopy
  runtime. A script declares its UI fields via `build_ui()` and its behaviour via
  `run(sdk, options, log)`. The app renders those fields as a clean per-script form with a single
  primary action, persists only fields marked `persistent=True`, asks for confirmation before
  write scripts run, dispatches actions through a host transport, and shows a short status and
  activity log. The allowlist contains **View profile** (`profile_viewer.py`) and **Set note**
  (`set_note.py`, with a native music picker). The published `v0.0.2-poc` APK has the earlier
  single `notes_test` 27-field form.
- **Protocol inspection:** Material 3 Login/Profile/Logs/Scripts UI, integrated network log
  drawer with filtering/copy/clear, live sequence progress, Preview demo mode, and a local
  Saved Secrets viewer for auditing device/session material stored on the device.

---

## How it works

### 1. Native login

The app reproduces the observed Instagram v460 direct login sequence on-device. In outline:

1. **Pre-login bootstrap:** device/config and integrity/attestation setup, including Android
   Keystore challenge/key operations and server-issued attestation material.
2. **Login request:** password payload formatted for `#PWD_INSTAGRAM:4`, signed/attested
   headers attached, and the request sent through the embedded Cronet transport.
3. **Session hydration:** session cookies are stored locally; account profile and normal
   read-only session traffic follow.

Attestation material, service tokens, and session cookies stay on the device. Detailed protocol
research and capture notes are maintained in the project's private workbench repository and are
not part of this repository.

### 2. Notes API

Notes use the captured v460 GraphQL/REST operation shapes. The Kotlin `notes/` package provides
typed models, payload builders, response/error mapping, and an action handler. The SDK exposes
`notes.parse`, `notes.create`, and `notes.delete`; `examples/scripts/notes_test.py` in the SDK
remains a developer fixture covering the captured Notes options. The Scripts tab ships
`set_note.py` for user-facing note sharing. Writes require explicit per-run approval from the
Scripts UI.

The `profile/` package adds read-only username lookup (`users/{username}/usernameinfo/`),
profile info, highlights, and feed helpers for the in-app **View profile** viewer. The SDK
`profile.get` action returns only the display fields needed by that viewer and is classified
READ by the host dispatcher.

### 3. Embedded Python / Scripts

`app/src/main/python/` contains the vendored Aetherion SDK snapshot (pinned in
`app/src/main/python/VENDORED_SDK.txt`), `aetherion_host.py` (Kotlin↔Python bridge), and the
allowlisted user scripts `profile_viewer.py` and `set_note.py`. Kotlin renders each script's
declared schema and invokes `build_ui()`/`run()` through Chaquopy. Only app-bundled scripts from
the registry can run; scripts call the SDK, and actions are dispatched to Kotlin handlers that
classify READ/WRITE operations and enforce approval. Script options marked persistent are saved
in app-private SharedPreferences; non-persistent values reset on each run. The native music
picker loads suggested tracks from the host and stores only the selected track's session fields
for that run; no music IDs are typed by the user or persisted.

### 4. Local-only storage

Device/account secrets required for the session are stored in app-private storage on the device
and excluded from Android backup/data extraction. No cloud service is part of Aetherion; the app
only talks directly to first-party Instagram endpoints and the network is used for that purpose.

---

## Build and run

### Requirements

- JDK 17+
- Android SDK with `compileSdk 35` / `targetSdk 36` (Android Studio Ladybug or newer)
- A Python 3.14 interpreter for Chaquopy. By default the build invokes `python3.14` on `PATH`;
  set `AETHERION_PYTHON=/path/to/python3.14` to override it
- An Android device or emulator with API 29+; a real device is required for meaningful
  protocol/login testing

### Commands

```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build the debug APK (arm64-v8a + x86_64; includes embedded Python + Cronet)
./gradlew assembleDebug

# Install on a connected device (replace serial if needed)
adb -s <device-serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is large because it embeds the Python 3.14 runtime (Chaquopy) and Cronet. The
current debug build is 64-bit only (`arm64-v8a`, `x86_64`). Release signing and final ABI
packaging are pending (see Known limitations).

### First run

1. Open the app. Only normal install-time permissions are declared (internet/network state/Wi-Fi
   state), so no runtime permission dialog is expected.
2. Enter a test account's credentials and tap **Log in** (or use **Preview demo UI** for an
   offline UI preview).
3. After login completes, profile data, logs, and the Scripts tab become available.
4. Open **Scripts** and choose **View profile** (enter a username and open the profile in
   Aetherion) or **Set note** (write a note, optionally pick a song, choose the audience, then
   confirm **Share note**).

---

## Known limitations

- **Pre-release / upstream drift:** this is a `poc` release. Instagram/Meta can change headers,
  attestation, GraphQL doc IDs, or risk rules at any time. Login and Notes flows are not
  guaranteed to work on future app versions or accounts.
- **Platform enforcement:** native requests may be rate-limited, challenged, or rejected
  (including empty-body HTTP 429 responses observed during development). There is no claim that
  Aetherion prevents or avoids account flags, checkpoints, or enforcement; use a test account you
  control and comply with applicable terms.
- **Device coverage:** live verification was performed on one rooted physical Android test device. Other
  Android versions, OEM builds, regions, network conditions, and unrooted devices are untested.
- **2FA:** two-factor authentication challenges (SMS/TOTP) are not automated; accounts with 2FA
  enabled cannot complete login through this PoC.
- **Write scope:** the only exposed write actions are Notes create and delete. DMs, comments,
  follows, feed posts, Stories, media uploads, and other automation actions are not implemented
  in this release.
- **Notes coverage:** core Notes variants are implemented and tested, but some captured
  combinations remain unverified (for example certain custom emoji/theme variants and CTA
  read-back). Close Friends membership add/remove is intentionally not exposed; only list
  reading is available.
- **Scripts runtime:** only the bundled `profile_viewer` and `set_note` scripts are allowlisted;
  there is no script upload, arbitrary pip package installer, or general Python sandbox
  management UI yet. Live device verification of the new scripts covers profile lookup/viewer
  and music-picker loading; the note-share write path is covered by unit/contract tests and the
  existing Notes live verification.
- **Packaging:** the current artifact is a debug-signed, 64-bit-only APK containing debug
  symbols/runtime. Release signing, release-build packaging, and the final ABI strategy remain
  pending; third-party notices are included in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
- **No background automation:** warm-up runs in the app process after login/profile load; there
  is no background daemon, push receiver, or scheduled job runner in this PoC.

---

## Technical stack

- **Platform:** Android 10+ (`minSdk 29`, `targetSdk 36`, `compileSdk 35`)
- **Language:** Kotlin 2.0, Java 17 toolchain
- **UI:** Jetpack Compose + Material 3
- **DI / state:** Hilt, ViewModel, Coroutines/Flow
- **Networking:** embedded Cronet 143.7445.0 (first-party hosts), OkHttp/Retrofit + kotlinx
  serialization (other calls), zstd-jni
- **Crypto:** Android Keystore, BouncyCastle 1.78.1
- **Storage:** SharedPreferences with Android backup/data-extraction exclusions
- **Embedded runtime:** Chaquopy 17.2.0 + Python 3.14, bundled Aetherion SDK snapshot

---

## License and third-party components

The project is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).
A single Aetherion-wide license choice is intended for future releases.

The app bundles third-party components including Chromium Cronet, Chaquopy/Python, zstd-jni,
BouncyCastle, AndroidX/Kotlin libraries, Hilt, Retrofit/OkHttp, and kotlinx.serialization.
The principal third-party notices for the `v0.0.2-poc` pre-release are collected in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md); include that file with redistributed binaries
and regenerate it for any new dependency or production release.

---

## Disclaimer

Aetherion is an independent educational/security-research project for protocol analysis and
local-first automation. It is not affiliated with, authorized, maintained, or endorsed by Meta
Platforms, Inc. or Instagram. Use it responsibly, on accounts and devices you are authorized to
test, and in accordance with applicable platform policies and terms of service.

---

## Contact

Questions, corrections, and pull requests are welcome.

- Email: `202616449+Animesh-Varma@users.noreply.github.com`
