# Aetherion

**A local-first Android host for native Instagram protocol work and Python plugins.**

> **Status:** pre-release `v0.0.2-poc` is published; `master` also contains unreleased
> Plugin Manager and detailed Note composer work queued for the next pre-release.
> Aetherion is an early proof of concept for a device you own and a test account you control.
> It is not production-ready, not undetectable, and not a general automation platform.

## What it is

Aetherion is an Android app that signs in to Instagram with native protocol requests (no web
login), keeps the session and device keys on-device, runs read-only session warm-up traffic,
supports native Notes, and hosts Python plugins through Chaquopy. It is the first real PoC of
this approach: native login → warm session → native Notes with real composer pickers → built-in
plugins.

Repositories:

- **Aetherion-app** (this repo) — Android host, UI, native transport/protocol, plugin manager.
- **Aetherion-SDK** — Python SDK, UI schema, action contract, plugin tooling
  (https://github.com/Animesh-Varma/Aetherion-SDK).
- **Aetherion-hub** — planned plugin repository; currently empty/not online
  (https://github.com/Animesh-Varma/Aetherion-hub).

## Released in `v0.0.2-poc`

The published `v0.0.2-poc` pre-release (`RELEASE-NOTES-v0.0.2-poc.md` is frozen) included:

- Native v460 CAA login with Android Keystore attestation and embedded Cronet transport.
- Native Notes read/create/delete, including text, custom styles, music, location, GIF and
  Close Friends, live-tested against a test account.
- Read-only normal session warm-up after profile load.
- Original Scripts tab with embedded Python 3.14 (Chaquopy) and the `notes_test` form.
- 146 unit tests at that release.

## Unreleased on `master` (next pre-release)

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
  - **Hub** tab is present but the Hub repository is not online; it shows a neutral "not
    available in this build" panel.
  - **Settings** opens each plugin's hosted UI; system Back and the top-bar Back behave the
    same, including nested Profile Viewer and picker dialogs.
  - **Add plugin** imports a local `.py` plugin file into app-private storage after a warning
    and a consent sheet; custom plugins are not sandboxed. Compiled `.pyc` bundles require an
    authoritative Hub manifest and are not accepted by local Add plugin.
- **Plugin metadata authority and labels**:
  - **Built-in** plugins are described only by the app-owned manifest
    (`app/src/main/assets/plugins_manifest.json`), including title, version, publisher,
    description, action labels and scopes.
  - **Hub-reviewed** plugins would use the authoritative manifest fetched from the Aetherion
    Hub registry, requiring `source: "hub"`, `hub_reviewed: true`, matching module, bundle
    SHA-256 and a unique ID that does not collide with built-ins. Signature/allowlist
    verification is **not implemented yet**. The Hub is not online in this build, so no plugin
    currently receives this label or can claim it by editing Python constants.
  - **Unofficial/custom** plugins show `Unofficial — at your own risk`, no publisher/version
    from Python constants, and the imported file's SHA-256 hash.
  - Labels are quiet inline text with accessibility descriptions, not colour-only ticks or
    bright verification badges. `Hub reviewed` means "listed in the authoritative Aetherion
    Hub manifest", not a security guarantee.
  - Python `PLUGIN_TITLE` / `PLUGIN_VERSION` / `PLUGIN_AUTHOR` / `PLUGIN_ID` values are never
    trusted by the app for display, authorship, versioning or verification.
- **Install/enable consent and scopes**:
  - Before enabling or installing a plugin, a consent sheet lists title, version (or
    Unverified), publisher (or Unverified), source, bundle SHA-256, and declared scopes
    (host actions, network domains, storage, secrets), with the in-process Python/no-sandbox
    warning and an unofficial-at-your-own-risk warning for non-Hub plugins.
  - Only Hub-reviewed plugins offer the persisted **"Don't show this again for already-consented
    Hub plugin updates while their scopes stay the same"** checkbox. It is a global preference:
    once checked, repeat consent is skipped for already-consented Hub plugins whose scopes are
    unchanged; brand-new Hub installs always require consent and any update that expands
    permissions re-prompts. Unofficial/custom plugins never offer that opt-out.
  - The host enforces declared actions (`notes.read`, `notes.create`, `notes.delete`,
    `profile.read`) and exact HTTPS network domains (`net.get_json`, `net.get_text`).
    `net.get_text` reads capped plain-text/XML responses (used for the public Last.fm RSS feed).
    `background_work` is an
    explicit boolean scope (default `false`): without it, plugin runs and host actions are
    blocked whenever Aetherion is not in the foreground. `background_work: true` is shown in
    the consent sheet as a background-work request. Manual runs still use the per-run write
    confirmation where applicable; manifest-declared background auto-sync (Euterpe, every 7s)
    is covered by the standing background/auto-update consent shown before enabling the plugin,
    and uses an internal approved run. This is an in-process loop, not a persistent foreground
    service surviving process death.
  - Discovery and import inspection never execute custom plugin code: module names come from
    file listing, and scopes are read statically from the literal `PLUGIN_PERMISSIONS` in a
    `.py` file with top-level `build_ui()`/`run()` definitions. A custom module is imported
    only after explicit consent and while enabled; disabling it or changing its file/hash or
    scopes requires fresh consent. For custom plugins the host enforces the consented scope
    snapshot, not live self-reported scopes. Dynamic/non-literal `PLUGIN_PERMISSIONS` is
    rejected.
  - Disabling a plugin revokes its consent/grant and removes its stored secrets; deleting it
    also clears its saved settings (built-ins can be hidden/restored as above). Declared plugin
    secrets use encrypted storage backed by Android Keystore (AES-GCM), excluded from backup,
    and are pruned when a manifest stops declaring them; declared secret fields are masked.
    Obvious credential field names that are not declared as secrets are masked and never
    persisted in plain preferences.
  - Deleting a built-in plugin hides it until **Restore hidden built-ins** is used or app data
    is cleared; reinstalling over existing data does not restore it.
- **Euterpe** (`euterpe` v1.2.0): the Last.fm Notes plugin named for the Greek Muse of music
  and lyric poetry. Because Last.fm now requires Pro to create API keys (and for read methods),
  Euterpe asks only for a Last.fm username and reads the public Last.fm RSS feed at
  `lfm.xiffy.nl` through `net.get_text`; no API key or secret is stored. It updates a Note
  using a text template, optional Instagram music attachment matched by title + artist
  (fuzzy normalization for obscure tracks; album is forwarded but not used in ranking),
  animated themes or normal note
  colors (plain `user_led_customization` colors work with text, GIF and music notes), and idle
  text + GIF fallbacks including combined Text + GIF modes. Permissions are `notes.read`,
  `notes.create`, `lfm.xiffy.nl`, settings storage, `background_work: true` and `no_step: false`.
  The host auto-runs Euterpe every **7 seconds** while it is enabled, consented and the app
  process is alive; Euterpe skips duplicate Note writes until the track/text/style/username
  changes (and refreshes at least every 6 hours); automatic idle runs fall back to text when no
  ephemeral idle GIF is available. This is an in-process loop, not a persistent foreground
  service surviving process death. The idle GIF/mode descriptions explain when each fallback
  applies.
- **Profile Viewer** (`profile_viewer`): username lookup and in-app profile viewer with avatar,
  bio, links, highlights and posts grid. Private profiles are viewable when the account is a
  mutual; the app does not block private data that Instagram returns to a mutual follower.
- **Set Note** (`set_note`): fuller composer with note text, native music suggestions and live
  song search, location search, GIF search, color style swatches, audience and comments.
  Selected pickers are ephemeral and never persisted.
- **Composer activity**: before an approved note create, the host performs real read-only
  composer preload calls with varied subsets/order and jittered delays and logs each step in
  the plugin Activity log, followed by "Composer ready." and the note result.
- **Native flow polish**: request ordering and captured form shapes are kept; composer preloads
  vary order/subset and delays, and useful read-only warm-up steps are jittered/ordered
  differently across sessions. Profile/logs/plugins navigation preserves drafts and uses
  system Back.
- **Android 17 / 16 KB page compatibility**: its debug APK uses `zstd-jni` 1.5.7-11 with
  16 KB-aligned LOAD segments (no misaligned RELRO end), avoiding the Android 17
  "16 KB compatible / RELRO alignment" launch warning seen with 1.5.7-10 on Pixel 9.
- **Tests:** see current suite count in the build output; run `./gradlew testDebugUnitTest`.

## Verified live vs limitations

Live verification is intentionally narrow: one rooted physical Android test device, one test
account for login/profile/note tests and a spare account in temporary package clones. Verified
areas include native login/session hydration, Notes variants and cleanup, profile viewing,
music suggestions/search, location search, GIF search, style selection, composer activity
logging, note create + verified delete, plugin discovery/settings, built-in metadata labels,
enable consent/re-prompt, custom file import/delete, masked secret fields, and on-device
encrypted secret storage/removal in the temp package. Music matching and Last.fm RSS parsing
are covered by unit tests/host checks; no live Last.fm username lookup was performed.

Known limitations:

- Only Notes writes are exposed (no DMs, follows, comments on posts, publishing posts/reels or
  Stories).
- 2FA login is not supported.
- In-process Python plugins are **not sandboxed** and run with the app process's access;
  custom/unofficial plugins are used entirely at your own risk. Only add plugin files you
  trust.
- The Aetherion Hub is empty/offline. There is no live Hub manifest fetch, and no signature or
  allowlist verification is implemented yet; only the interface, manifest sanity checks and
  bundle hash check are in place for when the Hub/verification method is provided. All
  bundled plugins are labelled **Built-in**, never **Hub reviewed**.
- Euterpe's username-only source depends on the community public Last.fm RSS feed
  (`lfm.xiffy.nl`), which may change or go offline; Last.fm's official API now requires Pro
  for new keys/read methods. Network allowlists in this build are narrow
  (`ws.audioscrobbler.com` for JSON, `lfm.xiffy.nl` for text/XML).
- No persistent background foreground-service/daemon surviving process death; Euterpe's 7s
  auto-update loop runs only while the app process is alive. No scheduled automation,
  multi-account switching, or broad device coverage.
- Debug-only 64-bit APK (arm64-v8a + x86_64); release signing/ABI packaging pending.
- Protocol behaviour can change; no claim of avoiding platform enforcement or account risk.

## Architecture

```
Aetherion-app
├─ Kotlin / Compose UI (Login, Profile, Logs, Plugins)
├─ Native transport: Cronet first-party path + OkHttp/Retrofit, signature/header stack
├─ Protocol packages: network/, notes/, profile/, plugins/
├─ Plugin manager: module discovery, authoritative manifests (app-owned / Hub),
│  consent + scope enforcement, bundled + private custom plugins, enable/disable,
│  delete, Keystore-encrypted secrets, settings host, per-run approval gate
└─ Embedded Python 3.14 runtime (Chaquopy) + vendored Aetherion-SDK snapshot

Aetherion-SDK
├─ UI schema fields/pickers, action envelope contract
├─ Notes/Profile/Net modules, plugin metadata + PluginLogger
└─ plugin_tools compile command → .pyc + local manifest (Hub bundles)

Aetherion-hub (future)
└─ Authoritative plugin manifests + bundles for Hub-reviewed plugins (offline/empty)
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

The debug APK is large (~95 MB) because it embeds the Python 3.14 runtime (Chaquopy) and
Cronet. Signing/packaging for release remains pending.

### First run / demo path

1. Install and open the app; only normal install-time network permissions are declared.
2. Log in with a test account (or use Preview demo mode offline).
3. Profile/Logs/Plugins tabs appear. Open **Plugins → Installed**.
4. Open **Profile Viewer → Settings**, enter a username, tap **Open profile**. System Back
   returns to Settings and then to Installed; the list/draft is preserved.
5. Open **Set Note → Settings**; write text, pick music/search, location, GIF, style, audience
   and comments, then **Share note**. The confirmation uses the real action label; Activity
   shows real read-only composer preloads before the note result.
6. Toggle a plugin with the switch or by tapping the Enabled/Disabled status. First enable (or
   first plugin install) shows the consent sheet listing publisher, bundle SHA-256 and scopes;
   only Hub-reviewed plugins offer the persisted update opt-out. Delete removes it from
   Installed after confirmation and clears its consent/secrets; use **Restore hidden built-ins**
   to bring deleted built-ins back without clearing app data. Add plugin shows the trust
   warning, lets you pick a local `.py`, then shows the unofficial-plugin consent sheet before
   install; the file is only imported after you confirm.

## Security and privacy

- Session cookies, device keys, and plugin settings are kept in app-private storage and excluded
  from backup/data extraction where applicable. Any plugin-declared secrets are encrypted with
  an Android Keystore AES-GCM key in a separate prefs file, pruned when a manifest stops
  declaring them, and removed when the plugin is disabled or uninstalled; they are never logged.
  Euterpe no longer needs a secret field (username-only public RSS feed).
- Network logs redact usernames in profile lookup paths, IDs, tokens, cookies and long secrets;
  plugin activity is sanitized. Plugin-visible field values are never written to Activity.
- External plugin JSON requests are restricted to HTTPS hosts declared in the plugin's
  authoritative scopes (allowlists `ws.audioscrobbler.com`/`lfm.xiffy.nl` in this build), with
  response-size limits, no redirects, no credentials in URL, and no logging of URLs/query
  keys/bodies.
- Plugins run in-process and are not sandboxed; review custom plugin files before importing.

## License and third-party components

Aetherion-app is licensed under GPL-3.0. See [LICENSE](LICENSE) and
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for bundled third-party components; include the
notices with redistributed binaries. The vendored Aetherion-SDK snapshot is pinned in
`app/src/main/python/VENDORED_SDK.txt`.

## Disclaimer

This is a research/PoC tool for a device and account you own. Protocol behaviour may change and
carries account/platform risk; use a test account and comply with applicable platform terms.
