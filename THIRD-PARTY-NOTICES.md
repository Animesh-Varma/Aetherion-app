# Third-party notices and licenses

Aetherion-app is distributed under the **GNU General Public License v3.0 or later**
(see [LICENSE](LICENSE)). Release binaries include the third-party components listed below;
include this file, the upstream license texts, and any required notices with every binary
redistribution. Full license texts are available from the referenced upstream projects and
should be bundled with release artifacts.

This file is a summary for the Aetherion v0.0.1 release line. The Gradle dependency graph is the
authoritative list for a specific build; regenerate/verify this notice when dependencies change.

## Aetherion SDK (vendored snapshot)

- Source: <https://github.com/Animesh-Varma/Aetherion-SDK>
- Location: `app/src/main/python/aetherion/` (snapshot version recorded in
  `app/src/main/python/VENDORED_SDK.txt`)
- License: GNU General Public License v3.0 or later (GPL-3.0-or-later; see SDK repository `LICENSE`)
- Copyright: Animesh Varma

## Chromium / Cronet

- Component: `org.chromium.net:cronet-embedded:143.7445.0` (includes `cronet-api`,
  `cronet-shared`, `cronet-common`, and native Cronet libraries)
- Copyright: The Chromium Authors
- License: BSD-style Chromium license plus third-party licenses bundled by Chromium
  (including BoringSSL and related networking components). See
  <https://chromium.googlesource.com/chromium/src/+/main/LICENSE> and the Chromium
  `about:credits` / third-party notices for the matching revision.

## Chaquopy and Python

- `com.chaquo.python` Gradle plugin/runtime 17.2.0 — MIT License — Copyright (c) Chaquo Ltd —
  <https://github.com/chaquo/chaquopy>
- Python 3.14 runtime — Python Software Foundation License Version 2 — Copyright (c) Python
  Software Foundation — <https://docs.python.org/3/license.html>

## Compression

- `com.github.luben:zstd-jni:1.5.7-11` — BSD-2-Clause (zstd-jni) and BSD-3-Clause (Zstandard) —
  <https://github.com/luben/zstd-jni> — Copyright (c) Luben Karavelov, Meta Platforms, Inc. /
  contributors, and the Zstandard authors.
- `io.airlift:aircompressor:2.0.3` (test scope only; not bundled in release APK) — Apache
  License 2.0 — Copyright Airlift / contributors.

## Cryptography

- BouncyCastle (`org.bouncycastle:bcprov-jdk18on:1.78.1`) — Bouncy Castle Licence (MIT-style) —
  <https://www.bouncycastle.org/licence.html> — Copyright (c) The Legion of the Bouncy Castle.

## Networking and serialization

- OkHttp 4.12.0, OkHttp Logging Interceptor, Okio 3.9.0 — Apache License 2.0 — Copyright
  Square, Inc. — <https://square.github.io/okhttp/> / <https://square.github.io/okio/>
- Retrofit 2.11.0 and converter-kotlinx-serialization — Apache License 2.0 — Copyright Square,
  Inc. — <https://square.github.io/retrofit/>
- kotlinx.serialization 1.6.3, kotlinx.coroutines 1.8.1, Kotlin standard library 2.0.20 —
  Apache License 2.0 — Copyright JetBrains s.r.o. and contributors — <https://kotlinlang.org/>

## Android libraries

- AndroidX Core KTX 1.13.1, Lifecycle 2.8.6, Activity 1.9.3, Navigation 2.8.4, Compose BOM
  2024.10.00 (UI, Foundation, Material3 and related Compose artifacts), Room 2.6.1, AndroidX
  Hilt Navigation Compose 1.2.0 — Apache License 2.0 — Copyright The Android Open Source
  Project / Google LLC — <https://developer.android.com/jetpack/androidx>
- Material Components for Android 1.12.0 — Apache License 2.0 — Copyright The Android Open
  Source Project / Google LLC
- Hilt / Dagger 2.51.1 — Apache License 2.0 — Copyright Google LLC
- javax.inject and transitives (including JSR-305/Guava listenablefuture as applicable) —
  Apache License 2.0 — respective copyright holders

## Plugin/service dependencies (not bundled in the app)

- The Hub-installed **Euterpe** plugin (not bundled in the app) can read the public community
  Last.fm RSS feed at `lfm.xiffy.nl` when its fallback is used with a configured Last.fm
  username. Last.fm is a trademark of its respective owner; this project is not affiliated with
  or endorsed by Last.fm or `lfm.xiffy.nl`. The feed is a third-party service outside
  Aetherion's control.

## Notes

Include complete upstream license/notice texts with any distributed APK or source bundle. This
summary covers the main runtime components; transitive dependencies retain their own licenses
and notices as listed in their artifacts. Before any production binary release, regenerate
this notice from the locked dependency graph and verify Chromium's `about:credits`/NOTICE
requirements for the exact Cronet revision.
