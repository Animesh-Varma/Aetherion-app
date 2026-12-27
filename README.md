# Aetherion

**A local-first Android host for native Instagram protocol work and Python plugins.**

> **Status:** public **v0.0.1 (Hedgehog)** preview. Aetherion is an early proof of concept for a
> device you own and a test account you control. It is not production-ready and not a general
> automation platform. No guarantee against detection, account enforcement, or platform
> changes; use a test account and comply with applicable terms.

## What it is

Aetherion is an Android app that signs in to Instagram with native protocol requests (no web
login), keeps the session and device keys on-device, runs read-only session warm-up traffic,
supports native Notes, and hosts Python plugins through Chaquopy. It is the first real PoC of
this approach: native login → warm session → native Notes with real composer pickers →
Hub-installed plugins. "Native" here means on-device protocol requests designed to mirror the observed official
client flow; Python plugins run in the embedded Chaquopy runtime and no guarantee is made about
detectability or platform enforcement.

Repositories:

- **Aetherion-app** (this repo) — Android host, UI, native transport/protocol, plugin manager.
- **Aetherion-SDK** — Python SDK, UI schema, action contract, plugin tooling
  (https://github.com/Animesh-Varma/Aetherion-SDK).
- **Aetherion-hub** — public authoritative plugin metadata/bundle repository
  (https://github.com/Animesh-Varma/Aetherion-hub, branch `master`) and web storefront
  (https://animesh-varma.github.io/Aetherion-hub/); each app release bundles a metadata snapshot
  and can sync newer manifests + READMEs without downloading plugin code. All three v0.0.1
  plugins are installed from the Hub on explicit request.

## Included in the v0.0.1 public preview

The v0.0.1 preview includes:

- Native v460 CAA login with Android Keystore attestation and embedded Cronet transport.
- Native Notes read/create/delete, including text, custom styles, music, location, GIF and
  Close Friends, live-tested against a test account.
- Read-only normal session warm-up after profile load.
- Original Scripts tab with embedded Python 3.14 (Chaquopy) and the `notes_test` form.
- Plugin manager, Hub metadata snapshot/sync, Euterpe and native Notes composer updates described below.
- See the build output for the current JVM test count.

## Plugin, Hub and Notes details in v0.0.1

- **Plugins manager** replacing the Scripts tab:
  - **Installed** tab with plugin cards (monogram, quiet source badge, publisher, description),
    an enable/disable switch, a clickable Enabled/Disabled status control, **Settings** and
    **Delete**. All plugins start disabled by default and become enabled only after the user
    consents and turns them on.
  - **Logs tab** shows plugin activity only (sanitized messages from plugin runs, including
    background auto-updates), not network traffic logs.
  - **Automatic native preparation**: before each plugin SDK call the host performs the relevant
    read-only native preparation itself (composer preloads before `notes.create`, music shelf /
    filter reads before `notes.find_music`, profile/viewer refreshes before profile and Notes
    read actions), unless the plugin opts out with `no_step: true`. Plugin developers do not
    script these steps.
  - **Hub** tab lists the metadata snapshot of the public Aetherion-hub repository (manifest +
    README per plugin, no `.py` files) and provides **Sync** / pull-to-refresh to fetch updated
    manifests and READMEs into a local cache; plugin code is never downloaded by metadata sync.
    The header is a clean status line (no snapshot tag). Hub cards show only the short
    description; tap a plugin to open its page with the full README rendered as Markdown
    (headings, bullets, inline code, code blocks, links). A `.py` bundle is downloaded only when
    the user explicitly taps **Install** and completes the **10-second warning/consent**; the
    host verifies the manifest SHA-256 and declared static scopes before installing. Nothing
    installs silently. All three v0.0.1 plugins (Profile Viewer, Set Note, Euterpe) start **not
    installed / available in Hub** — the app ships no bundled plugin `.py` code.
  - **Settings** opens each plugin's hosted UI; system Back and the top-bar Back behave the
    same, including nested Profile Viewer and picker dialogs.
  - **Add plugin** imports a local `.py` plugin file into app-private storage after a warning
    and a consent sheet; custom plugins are not sandboxed. Compiled `.pyc` bundles require an
    authoritative Hub manifest and are not accepted by local Add plugin.
- **Plugin metadata authority and labels**:
  - **Reviewed** plugins are described only by the authoritative manifests from the public
    Aetherion Hub (metadata snapshot or synced cache), requiring `source: "hub"`,
    `hub_reviewed: true`, a matching `custom.<id>` module, bundle SHA-256 and an ID that does not
    collide with Included app plugins or other installed plugins. Signature or allowlist
    verification is **not implemented yet**; a matching SHA-256 is an integrity binding, not a
    security audit. Hub entries display **Reviewed**; plugins cannot claim a label by editing
    Python constants.
  - **Included** is reserved for a future app-owned plugin described by the app-owned manifest
    (`app/src/main/assets/plugins_manifest.json`); none ship in v0.0.1. If an app-owned plugin
    is added later it uses the **Included** label.
  - **Unofficial/custom** plugins show `Unofficial — at your own risk`, no publisher/version
    from Python constants, and the imported file's SHA-256 hash.
  - Labels are quiet inline text with accessibility descriptions, not colour-only ticks or
    bright verification badges. `Reviewed` is a curation/listing label, **not a security audit
    or security guarantee**.
  - Python `PLUGIN_TITLE` / `PLUGIN_VERSION` / `PLUGIN_AUTHOR` / `PLUGIN_ID` values are never
    trusted by the app for display, authorship, versioning or verification. The authoritative
    manifest `publisher` is both the display name and the unique publisher ID; existing
    publisher `Animesh Varma` stays, and future/new publishers must use a unique publisher ID.
- **Install/enable consent and scopes**:
  - Before enabling or installing a plugin, a consent sheet lists title, version (or
    Unverified), publisher (or Unverified), source, bundle SHA-256, and declared scopes
    (host actions, network domains, storage, secrets), with the in-process Python/no-sandbox
    warning and an unofficial-at-your-own-risk warning for non-Hub plugins.
  - Only **Reviewed** plugins offer the persisted **"Don't show this again for this plugin's
    updates while its scopes and background sync interval stay unchanged"** checkbox. It is
    stored **per plugin ID**: repeat update consent is skipped only for that plugin's updates when
    scopes and `background_sync_seconds` are unchanged; brand-new Hub installs, any scope change,
    and any background-sync interval change always re-prompt. Unofficial/custom plugins never
    offer that opt-out.
  - The host enforces declared actions (`notes.read`, `notes.create`, `notes.delete`,
    `profile.read`, `media.read`) and exact HTTPS network domains (`net.get_json`, `net.get_text`,
    plus host-internal `raw.githubusercontent.com` reads for Hub metadata sync only).
    `net.get_text` reads capped plain-text/XML responses (used for the public Last.fm RSS feed).
    `background_work` is an
    explicit boolean scope (default `false`): without it, plugin runs and host actions are
    blocked whenever Aetherion is not in the foreground. `background_work: true` is shown in
    the consent sheet as a background-work request. Background auto-sync (Euterpe) is
    **experimental** and requires a **separate explicit opt-in** checkbox on the consent sheet
    (or the per-plugin switch in Settings); enabling a plugin does not silently enable background
    auto-updates. Background auto-run uses an internal approved run, and the per-plugin opt-in is
    cleared when the plugin is disabled, its consent changes, or scopes/interval change. Eligible
    background plugins keep a foreground service + notification so updates can continue while
    Aetherion is not in the foreground; fallback polling uses adaptive exponential backoff
    (doubling up to 12× the base interval when idle/skipped, reset on a real update/local media
    event). On Android 15+ the `dataSync` foreground service is limited to 6 hours per 24 hours
    and stops cleanly when the system timeout fires, restarting on the next foreground
    interaction. Device battery optimizations can still stop it. Manual runs still use the
    per-run write confirmation where applicable.
  - Discovery and import inspection never execute custom plugin code: module names come from
    file listing, and scopes are read statically from the literal `PLUGIN_PERMISSIONS` in a
    `.py` file with top-level `build_ui()`/`run()` definitions. A custom module is imported
    only after explicit consent and while enabled; disabling it or changing its file/hash or
    scopes requires fresh consent. For custom plugins the host enforces the consented scope
    snapshot, not live self-reported scopes. Dynamic/non-literal `PLUGIN_PERMISSIONS` is
    rejected.
  - Disabling a plugin revokes its consent/grant and removes its stored secrets; deleting it
    also clears its saved settings (see below for Included app plugins). Declared plugin
    secrets use encrypted storage backed by Android Keystore (AES-GCM), excluded from backup,
    and are pruned when a manifest stops declaring them; declared secret fields are masked.
    Obvious credential field names that are not declared as secrets are masked and never
    persisted in plain preferences.
  - Deleting a Hub-installed plugin removes its `.py` from app-private storage and clears its
    consent/settings so it can be freshly installed from the Hub again. Deleting a future
    Included app plugin hides it until **Restore hidden included plugins** is used or app data
    is cleared; there are none in v0.0.1.
- **Euterpe** (`euterpe` v0.0.1): the Last.fm Notes plugin named for the Greek Muse of music
  and lyric poetry. It first reads the device's currently playing media session through the host
  (`media.read`) — event-driven via notification-listener active media sessions and
  `MediaController.Callback` events (metadata, playback-state, session-destroyed) plus
  notification posted/removed and listener connect/disconnect fallbacks, so the note updates
  immediately when a track starts, changes automatically, or resumes without network polling or
  waiting for a Last.fm scrobble. When notification-listener access is granted and the host
  confirms nothing is playing (`media_access: true`, `playing: false`), Euterpe writes the
  **idle** Note instead of showing a stale last-listened track. An optional **`lastfm_fallback`** setting (off by default)
  reads the public community Last.fm recent-tracks feed at `lfm.xiffy.nl` with only a username
  when local media access is unavailable (no API key/secret; official Last.fm API reads now
  require Pro). That community feed has no now-playing field and lists the latest **scrobbled**
  track, so enabled fallback updates appear only after Last.fm scrobbles; live now-playing comes
  from the device media session. The manifest declares a **300-second (5-minute)** base fallback
  interval; the host backs off adaptively (doubling up to 12× the base — 1 hour for the default 5-minute base) when runs are idle/skipped
  and resets on a real update or local media event. It updates a Note with a text template,
  optional matching Instagram music (title + artist fuzzy matching), animated themes or normal
  colors, and idle text/GIF fallbacks including Text + GIF + theme. The idle GIF choice is stored
  only as `gif_media_id`/`is_sticker` (title/preview URL stripped by the host) so automatic idle
  notes keep GIF + theme + text (Set Note per-note pickers remain ephemeral). Permissions are
  `media.read`, `notes.read`,
  `notes.create`, `lfm.xiffy.nl`, settings storage, `background_work: true`, `no_step: false` and
  `background_sync_seconds: 300`. Local media events (playing metadata changes / automatic song
  changes) trigger updates immediately and Euterpe skips duplicate auto-sync Note writes until
  source/track/text/style/username changes. Pause, stop, null refreshes (including listener
  disconnect/destroy or media-session loss) after local playback start the two-minute grace
  timer once before switching to the idle note; resuming playback inside that window cancels
  the timer and updates the playing note immediately. During the grace the fallback feed does
  not override local playback state, and after the idle check fallback polling resumes while
  Euterpe ignores the stale recent local scrobble until a different track appears. The two-minute
  grace remains fixed (`MediaSyncPolicy.IDLE_GRACE_MS = 120000`) and the path is fully
  event-driven with no polling. Background auto-sync is experimental and requires separate explicit
  opt-in consent. A foreground service with a low-importance notification keeps eligible
  background plugins alive when the app leaves the foreground. A plugin settings card opens
  Android notification-access settings needed for local now-playing detection; on Android 13+
  the app also requests POST_NOTIFICATIONS once for the service notification.
  `aetherion.plugin_tools check` is the SDK plugin self-check (metadata, literal permissions,
  `build_ui()`, `run()`); Euterpe's SDK tests cover every idle mode including GIF + theme + text.
  Euterpe is installed from the Hub on request like the other two v0.0.1 plugins.

  `playing_text` supports `{title}`, `{artist}`, `{album}`. `idle_text` supports:

| Variable | Examples | Meaning |
|---|---|---|
| `{last_listened_hm}` | `2 hours 15 mins`, `45 mins`, `1 hour 1 min`, `1 min` | Hours + minutes since last listened (singular-aware; under one hour shows minutes only). Unknown/no recorded timestamp → `never`. |
| `{last_listened_mins}` | `135 mins`, `60 mins`, `1 min` | Total whole minutes since last listened. Unknown/no recorded timestamp → `never`. |
| `{last_listened_at}` | `3 dec at 4:54 AM`, `3 dec at 12:05 AM`, `3 dec at 12:07 PM` | Wall-clock last-listened day/month + 12-hour local time (`h:mm AM/PM`, uppercase; zero-padded minutes). Unknown/no recorded timestamp → `never`. |
| `{last_listened_at_24}` | `3 dec at 16:54`, `3 dec at 00:05`, `3 dec at 12:07` | Wall-clock last-listened day/month + 24-hour local time (`HH:MM`, zero-padded 00–23). Unknown/no recorded timestamp → `never`. |

  "Last listened" is persisted across plugin runs and app restarts via plugin-scoped `sdk.misc.memory_save`/`sdk.misc.memory_retrieve` (existing storage scope, capped, never logged). It updates when Euterpe observes a playing device track (observation time), uses the host's `media.now_playing` `last_played_at_ms` when local playback stops (actual stop time rather than track start), and uses the Last.fm feed `<pubDate>` when a recent track is found, else the current time. Unknown/no recorded timestamp renders `never`; text is recomputed on each run so auto-sync updates the Note when the rendered text changes.

  `poll_minutes` (1 / 5 / 10 / 15 / 30 / 60 min dropdown, default **5 min**) controls only the Last.fm fallback network polling interval when live now-playing is unavailable and background auto-sync is opted in. The host reads the persisted setting as the fallback base interval, clamps it to 60–3600 seconds, and preserves adaptive exponential backoff (up to 12× base); the manifest's `background_sync_seconds: 300` stays the default base and consent-signature input. Local now-playing remains event-driven with **zero network polling**.
  The host supports plugin-scoped `misc.memory_save`/`misc.memory_retrieve` under the existing
  storage scope (keys/values capped, never logged, cleared on delete) and adds
  `media.now_playing` fields `media_access` and `last_played_at_ms` (null/absent when unknown).

- **Profile Viewer** (`profile_viewer`): username lookup and in-app profile viewer with avatar,
  bio, links, highlights and posts grid. Private profiles are viewable when the account is a
  mutual; the app does not block private data that Instagram returns to a mutual follower.
- **Set Note** (`set_note`): fuller composer with note text, native music suggestions and live
  song search, location search, GIF search, color style swatches, audience and comments.
  Per-note pickers are ephemeral and never persisted.
- **Composer activity**: before an approved note create, the host performs real read-only
  composer preload calls with varied subsets/order and jittered delays and logs each step in
  the plugin Activity log, followed by "Composer ready." and the note result.
- **Native flow polish**: request ordering and captured form shapes are kept; composer preloads
  vary order/subset and delays, and useful read-only warm-up steps are jittered/ordered
  differently across sessions. Profile/logs/plugins navigation preserves drafts and uses
  system Back.
- **Android 17 / 16 KB page compatibility**: its APK uses `zstd-jni` 1.5.7-11 with
  16 KB-aligned LOAD segments (no misaligned RELRO end), avoiding the Android 17
  "16 KB compatible / RELRO alignment" launch warning seen with 1.5.7-10 on Pixel 9.
- **Tests:** see current suite count in the build output; run `./gradlew testDebugUnitTest`.
- **App versions:** `versionName 0.0.1` (codename **Hedgehog**), `versionCode 3` (monotonic
  above earlier test builds).

## Verified live vs limitations

Live verification is intentionally narrow: physical Android test devices, test accounts, and
temporary package clones. Verified areas include native login/session hydration, Notes variants
and cleanup (text/custom colour, music, visibility/Close Friends, GIF, location), profile
viewing, music suggestions/search, location search, GIF search, style selection, composer
activity logging, note create + verified delete, Hub metadata browsing and plugin detail pages,
Reviewed label, enable consent/re-prompt, per-plugin update opt-out, background auto-update
opt-in, custom file import/delete, masked secret fields, on-device encrypted secret storage and
removal, Euterpe local now-playing updates from
notification-listener media sessions (including backgrounded, app-restart, and the two-minute
idle check). Music matching and Last.fm RSS parsing are covered by unit tests/host checks; a
live Last.fm username lookup was checked against `lfm.xiffy.nl` and the feed was confirmed to
show recent scrobbles only (no now-playing field). Hub bundle install is covered by host tests
and requires the Hub repository to be publicly reachable for live download.

Known limitations:

- Only Notes writes are exposed (no DMs, follows, comments on posts, publishing posts/reels or
  Stories).
- 2FA login is not supported.
- In-process Python plugins are **not sandboxed** and run with the app process's access;
  custom/unofficial plugins are used entirely at your own risk. Only add plugin files you
  trust.
- The Aetherion Hub metadata is listed from the metadata snapshot or synced cache. Hub bundle
  install is explicit per plugin (plugin page → README → Install → 10-second warning/consent →
  SHA-256 and static-scope verified `.py` download); metadata sync never downloads `.py` code.
  Signature/allowlist verification is not implemented, and **Reviewed is a curation label, not
  a security audit**. No plugins are bundled in the app; all three v0.0.1 plugins are available
  from the Hub. There is no cloud backend or MQTT integration in v0.0.1.
- Euterpe's optional `lastfm_fallback` (off by default) depends on the community public Last.fm
  recent-tracks feed (`lfm.xiffy.nl`), which may change or go offline, lists scrobbled tracks
  rather than live now-playing, and Last.fm's official API now requires Pro for new keys/read
  methods. With notification access granted and nothing playing, Euterpe stays on the idle Note
  and does not poll Last.fm. Network allowlists are narrow (`ws.audioscrobbler.com` for JSON,
  `lfm.xiffy.nl` for text/XML, `raw.githubusercontent.com` only for Hub metadata sync and
  explicit bundle install).
- Background sync is experimental, requires separate explicit opt-in, uses an in-process
  foreground service + notification with adaptive polling backoff, and is subject to Android
  background/battery restrictions and the Android 15+ `dataSync` timeout; local now-playing
  detection requires notification access. No scheduled multi-account automation or broad device
  coverage.
- Release APK is 64-bit (`arm64-v8a` + `x86_64`), signed with the external release keystore
  configuration (no secrets in the repo). Debug builds remain available for development.
- Protocol behaviour can change; no guarantee against detection, account enforcement, or
  platform changes.

## Architecture

```
Aetherion-app
├─ Kotlin / Compose UI (Login, Profile, Logs, Plugins)
├─ Native transport: Cronet first-party path + OkHttp/Retrofit, signature/header stack
├─ Protocol packages: network/, notes/, profile/, plugins/
├─ Plugin manager: module discovery, Hub metadata snapshot + cache/sync, explicit reviewed
│  bundle install, authoritative manifests, consent/scope enforcement, custom plugins,
│  enable/disable/delete, Keystore secrets, NativeStepRunner, media now-playing, FGS auto-sync
└─ Embedded Python 3.14 runtime (Chaquopy) + vendored Aetherion-SDK package (no bundled plugins)

Aetherion-SDK
├─ UI schema fields/pickers, action envelope contract
├─ Notes/Profile/Net modules, plugin metadata + PluginLogger
└─ plugin_tools compile command → .pyc + local manifest (Hub bundles)

Aetherion-hub (public)
└─ plugins/<id>/{README.md, manifest.json, <id>.py} + plugins/index.json (metadata sync + bundles)
```

The app is the authority for metadata, permissions and approval: plugin-supplied action
types and Python metadata constants are ignored; scopes come from the authoritative manifest
(for Hub plugins) or are enforced as declared for unofficial plugins; Notes writes need a
fresh per-run grant; and plugin logs are sanitized. Plugin Python runs in-process today, so
treat custom plugins as trusted code — there is no sandbox.

## Build and run

Requirements:

- JDK 17+ and Android SDK (`compileSdk 35`, `targetSdk 36`, `minSdk 29`).
- Python 3.14 for Chaquopy (`python3.14` on PATH, or set `AETHERION_PYTHON=/path/to/python3.14`).
- A connected Android device/emulator (debug builds use 64-bit ABIs: `arm64-v8a`, `x86_64`).

```bash
./gradlew testDebugUnitTest --offline
./gradlew assembleDebug --offline
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APKs are large (~90 MB) because they embed the Python 3.14 runtime (Chaquopy) and Cronet.
Signed release builds read the keystore and passwords from outside the repo: set
`AETHERION_RELEASE_STORE_FILE`, `AETHERION_RELEASE_STORE_PASSWORD`,
`AETHERION_RELEASE_KEY_ALIAS`, and `AETHERION_RELEASE_KEY_PASSWORD`, or place them in
`~/.config/aetherion/release.properties` (or point `AETHERION_RELEASE_PROPERTIES` at another
properties file). Never commit the keystore or passwords. Build and verify with:

```bash
./gradlew assembleRelease --offline
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk   # sha256 on macOS
```

The v0.0.1 release uses the `aetherion-release` key alias stored outside the repository. Attach
the signed release APK and its SHA-256 checksum when publishing.

### First run / demo path

1. Install and open the app; only normal install-time network permissions are declared.
2. Log in with a test account (or use Preview demo mode offline).
3. Profile/Logs/Plugins tabs appear. Open **Plugins → Installed**.
4. Open **Profile Viewer → Settings**, enter a username, tap **Open profile**. System Back
   returns to Settings and then to Installed; the list/draft is preserved.
5. Open the **Hub** tab (or pull down / press **Sync** to refresh manifests and READMEs only).
   Tap a plugin card to open its page and read the Markdown README, then tap **Install** and
   wait through the 10-second warning/consent; the verified `.py` bundle is downloaded and
   installed. Repeat for Profile Viewer, Set Note and Euterpe as needed.
6. Open **Set Note → Settings**; write text, pick music/search, location, GIF, style, audience
   and comments, then **Share note**. The confirmation uses the real action label; Activity
   shows real read-only composer preloads before the note result.
7. Toggle a plugin with the switch or by tapping the Enabled/Disabled status. Newly installed
   plugins start disabled/limited until consent; the consent sheet lists publisher, bundle
   SHA-256, scopes and the separate background auto-update opt-in checkbox (experimental;
   unchecked by default). Only **Reviewed** plugins offer the persisted per-plugin update
   opt-out, which skips repeat consent for that plugin's updates only while scopes and
   background sync interval are unchanged. Delete/uninstall removes a plugin after confirmation
   and clears consent/secrets/settings; it can be installed again from the Hub. Add plugin shows
   the trust warning, lets you pick a local `.py`, then shows the unofficial-plugin consent
   sheet before install; the file is only imported after confirm.

## Security and privacy

- Session cookies, device keys, and plugin settings are kept in app-private storage and excluded
  from backup/data extraction where applicable. Any plugin-declared secrets are encrypted with
  an Android Keystore AES-GCM key in a separate prefs file, pruned when a manifest stops
  declaring them, and removed when the plugin is disabled or uninstalled; they are never logged.
  Euterpe needs no secret field (local now-playing + username-only public RSS fallback).
- Network logs redact usernames in profile lookup paths, IDs, tokens, cookies and long secrets;
  plugin activity is sanitized. Plugin-visible field values are never written to Activity.
- External plugin JSON requests are restricted to HTTPS hosts declared in the plugin's
  authoritative scopes (allowlists `ws.audioscrobbler.com`/`lfm.xiffy.nl` in this build), with
  response-size limits, no redirects, no credentials in URL, and no logging of URLs/query
  keys/bodies.
- Login credentials are fail-closed: the app never sends a plaintext password. If the password
  encryption key is unavailable or `#PWD_INSTAGRAM:4` encryption fails, login aborts with a
  clear error; if AndroidKeyStore attestation key generation fails, login aborts instead of
  synthesizing a software EC key.
- Plugins run in-process and are not sandboxed; review custom plugin files before importing.

## License and third-party components

Aetherion-app is licensed under **GPL-3.0-or-later**. Copyright (C) 2026 Animesh Varma. See
[LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for bundled third-party
components; include the notices with redistributed binaries. The vendored Aetherion-SDK snapshot
is GPL-3.0-or-later and pinned in `app/src/main/python/VENDORED_SDK.txt`.

## Disclaimer

This is a research/PoC tool for a device and account you own. Protocol behaviour may change and
carries account/platform risk; use a test account and comply with applicable platform terms.
