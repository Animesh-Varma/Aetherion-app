# Third-party notices and licenses

Aetherion-app is distributed under the GNU General Public License v3.0 (see [LICENSE](LICENSE)).
The pre-release `v0.0.2-poc` binary also contains the third-party components listed below.
Full license texts are available from the referenced upstream projects; include this file with
any binary redistribution and preserve upstream notices.

## Aetherion-SDK (vendored snapshot)

- Source: https://github.com/Animesh-Varma/Aetherion-SDK
- Snapshot: `2d2c59f` under `app/src/main/python/aetherion/` and
  `app/src/main/python/scripts/notes_test.py`
- License: GPL-3.0-or-later (compatible with this app's GPL-3.0 license)
- Copyright: Animesh Varma and contributors

## Chromium / Cronet

- Component: `org.chromium.net:cronet-embedded:143.7445.0`
- Copyright: The Chromium Authors
- License: BSD-style Chromium license and third-party licenses bundled by Chromium.
  See https://chromium.googlesource.com/chromium/src/+/main/LICENSE and the Chromium
  `about:credits`/third-party notices at the matching revision. Cronet includes Chromium
  networking components (BoringSSL, QUIC/HTTP/2/HTTP/3, Brotli, and related libraries).

## Chaquopy and Python

- Components: `com.chaquo.python` Gradle plugin/runtime 17.2.0; Python 3.14 runtime
- Chaquopy: MIT License — Copyright (c) Chaquo Ltd — https://github.com/chaquo/chaquopy
- Python: Python Software Foundation License Version 2 — Copyright (c) Python Software
  Foundation — https://docs.python.org/3/license.html

## Compression

- `com.github.luben:zstd-jni:1.5.7-10` — BSD-2-Clause (zstd-jni) and BSD-3-Clause (Zstandard)
  — https://github.com/luben/zstd-jni — Copyright (c) Luben Karavelov and Meta Platforms,
  Inc. / contributors.
- `io.airlift:aircompressor:2.0.3` (test scope only) — Apache License 2.0 — Copyright
  Airlift / contributors.

## Cryptography

- BouncyCastle (`bcprov-jdk18on` 1.78.1) — Bouncy Castle License (MIT-style) —
  https://www.bouncycastle.org/licence.html — Copyright (c) The Legion of the Bouncy Castle.

## Networking and serialization

- OkHttp 4.12.0, Okio, Retrofit 2.11.0 — Apache License 2.0 — Copyright Square, Inc.
- kotlinx.serialization, kotlinx.coroutines, Kotlin standard library — Apache License 2.0 —
  Copyright JetBrains s.r.o. and contributors.

## Android libraries

- AndroidX, Jetpack Compose, Material Components, Lifecycle, Activity, Navigation — Apache
  License 2.0 — Copyright The Android Open Source Project / Google LLC.
- Hilt and Dagger — Apache License 2.0 — Copyright Google LLC.

## Notes

This file summarizes the principal bundled dependencies for the pre-release binary. The Gradle
dependency graph is the authoritative list for any specific build; before a production release,
regenerate and include complete upstream license texts and notices for every redistributed
component.
