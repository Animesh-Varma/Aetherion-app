# Aetherion v0.0.2-poc — Pre-release notes

**Status:** Pre-release / Proof-of-Concept (alpha)  
**Previous release:** v0.0.1-poc  
**Date:** 26 December 2026

> **PoC alpha notice:** `v0.0.2-poc` is an experimental pre-release. It is not production software and is not affiliated with or endorsed by Meta Platforms, Inc. or Instagram. Use it only on an account and device you are authorized to test, and comply with applicable platform terms. Upstream protocol behaviour can change at any time.

## Highlights

- **Native Instagram login now works on-device.** The captured v460 CAA login flow completes using the host's key material and embedded **Cronet** transport, then hydrates the account profile and persists the session locally. Earlier native-login attempts hit empty-body HTTP 429 responses; the Cronet-backed path was verified end-to-end on the test device.
- **Native Notes API.** Read profile/inbox-tray/own notes, create notes (text, colours/custom themes, visibility including Close Friends, music, location, GIF attachments), and delete own notes from Kotlin through a typed, approval-gated action handler.
- **Normal read-only session warm-up.** After login/profile load, the app runs the captured normal first-session read traffic (reels tray, feed timeline, latest reel media, icebreakers, pending-request preview, Notes inbox tray, optional news inbox) with jitter, fail-stop behaviour, and no mutations.
- **Scripts tab with embedded Python.** A Chaquopy-hosted Python 3.14 runtime runs an allowlisted SDK script. The app renders the script's declared schema (dropdowns, fields, persistent options), shows logs/results, and asks for per-run approval before write actions execute.
- **Protocol tooling retained and refreshed:** dynamic device profiling, Keystore-backed attestation, the Material 3 Profile/Logs/UI, Preview demo mode, and the on-device Saved Secrets audit sheet.

## Verified in this release

Tested live on one rooted physical Android test device against a test account, with the JVM unit suite green:

- Native v460 CAA login with Cronet transport, including Keystore/attestation headers, session persistence, and profile hydration.
- Notes parse, create, and delete, including text, music, location, GIF, Close Friends visibility, custom styles, and clean-up of test notes.
- Normal read-only session warm-up sequence.
- Scripts tab: dynamic schema rendering, read/write dispatch, write approval dialog, persistence of marked fields, logs, and a create → verify → delete Notes run through `notes_test.py`.
- **146 unit tests** passing (`testDebugUnitTest`); live paths did not retry failed logins or leave test Notes behind.

## Changes since v0.0.1-poc

- Added native v460 CAA login with embedded Cronet first-party transport and attestation/session handling.
- Added the native Notes API, payload builders, error mapping, action registry/approval guard, and content picker helpers.
- Added normal session warm-up traffic after authenticated profile load.
- Added the Scripts tab and embedded Python runtime (Chaquopy 17.2.0, Python 3.14), with the bundled Aetherion SDK snapshot and allowlisted `notes_test` script.
- Updated the app README for the current release and feature set.

## Installation

- Artifact: debug APK, 64-bit ABIs (`arm64-v8a`, `x86_64`), approximately 94 MB (sideload only).
- Minimum Android version: 10 (API 29); targetSdk 36.
- Sideload with `adb install -r <apk>` or copy to the device and open it. The build is debug-signed; a future properly signed release will require an uninstall before installation.

## Known limitations

- **Pre-release only.** Behaviour was verified on one rooted test device and account. Other devices, OEM builds, Android versions, regions, accounts, and network conditions are not broadly verified.
- **Platform enforcement and drift:** rate limits, empty-body rejections, checkpoints, and schema changes remain possible. No guarantee is made that Aetherion avoids detection or enforcement. Accounts must have 2FA disabled; SMS/TOTP challenges are not automated.
- **Write scope is Notes only:** other write actions (DMs, comments, follows, posts, Stories, media upload, etc.) are not implemented in this release.
- **Notes edge cases:** some captured variants remain unverified (e.g., every custom emoji/theme combination and CTA read-back). Close Friends membership add/remove is intentionally not exposed; list reading is retained.
- **Scripts runtime is restricted:** only the bundled `notes_test` script is allowlisted; arbitrary script upload, package installation, and a general plugin marketplace are not included. The runtime currently supports 64-bit ABIs only and adds significant APK size.
- **Packaging and notices:** this is a debug-signed artifact; release signing and the final ABI strategy remain pending, while the principal third-party notices are now collected in `THIRD-PARTY-NOTICES.md` (to be regenerated/expanded for a production binary).

## SDK and third-party notes

This app bundles a snapshot of `Aetherion-SDK` for the Scripts runtime and notes module. The app is licensed under GPL-3.0. Bundled third-party components include Chromium Cronet, Chaquopy/Python 3.14, zstd-jni, BouncyCastle, AndroidX/Kotlin libraries, Hilt, Retrofit/OkHttp, and kotlinx.serialization; see `THIRD-PARTY-NOTICES.md` and include it with any redistributed binary.

## Feedback

Please report reproducible findings on a test account with logs/screenshots cleaned of credentials, cookies, tokens, internal IDs, and personal data.
