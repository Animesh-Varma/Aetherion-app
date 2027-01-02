<img src="docs/logo.svg" width="72" height="72" alt="Aetherion logo">

# AETHERION

**Open-source, local-first Instagram client for Android.**

[![Version](https://img.shields.io/badge/Version-v0.0.1%20Preview-blue?style=flat-square&logo=android)](https://github.com/Animesh-Varma/Aetherion-app/releases)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-green.svg?style=flat-square)](https://github.com/Animesh-Varma/Aetherion-app/blob/master/LICENSE)

Aetherion is an Android client for Instagram, built in the open. It talks to Instagram straight from your phone and keeps your session on the device — there's no cloud backend, no relay server, and no separate account to create.

The project starts with a focused core, but this isn't meant to stay a narrow slice of Instagram. The app is built around a plugin runtime and SDK so more of the client can be added over time without making the core harder to trust or use.

> [!NOTE]
> **Status:** public **v0.0.1 (Hedgehog)** preview. Expect rough edges while it's early. Use accounts and devices you control, and follow the platform's terms.
>
> **2FA:** accounts with two-factor authentication are not currently supported.
>
> Aetherion is an independent project, not affiliated with, authorized by, or endorsed by Meta Platforms, Inc. or Instagram. Instagram is a trademark of its owner. This is an unofficial client for personal use, provided as-is and at your own risk.

---

## Screenshots

<details>
<summary>Screenshots</summary>

| Profile (demo data) | Plugin Hub | Plugins and installed |
|---|---|---|
| <img src="docs/screenshots/profile.png" width="220" alt="Profile screen with demo data"> | <img src="docs/screenshots/hub.png" width="220" alt="Plugin Hub list"> | <img src="docs/screenshots/installed.png" width="220" alt="Plugins screen with Add plugin button"> |

| Install consent | Logs | Login and preview |
|---|---|---|
| <img src="docs/screenshots/consent.png" width="220" alt="Install consent permissions page"> | <img src="docs/screenshots/logs.png" width="220" alt="Plugin Logs screen with Copy notes action"> | <img src="docs/screenshots/login.png" width="220" alt="Login screen with Preview demo UI option"> |

</details>

---

## What you can do

**Your account and activity.** The Profile tab shows your signed-in account's profile summary and connection state. The Logs tab shows plugin activity and host warm-up steps, and keeps a private on-device history of recent Note changes you can copy with **Copy notes** (last 100 writes; cleared with app data).

**Try plugins from the Hub.** The app doesn't ship with any plugins built in. Open the **Plugins** tab and choose **Hub** to browse what's listed on the [Aetherion Hub](https://github.com/Animesh-Varma/Aetherion-hub) (pull down or tap **Sync** to refresh the list), then open a plugin page to see what it does, who made it and what permissions it wants. Nothing is downloaded until you tap **Install** and go through the consent screens. Updates go through the same screens.

You can also add a local `.py` file yourself with **Add plugin**. Aetherion treats it as Unofficial, and it won't update through the Hub (the Hub doesn't have its source).

To share a plugin on the Hub, open a pull request to [Aetherion-hub](https://github.com/Animesh-Varma/Aetherion-hub) (preferred — see the [PR template](https://github.com/Animesh-Varma/Aetherion-hub/blob/master/.github/PULL_REQUEST_TEMPLATE.md); contributors are credited on the Hub repository) or use the [Submit a plugin](https://forms.gle/kAtqbz25WWVU88Vt9) form. To report a listed plugin, use [Report a plugin](https://forms.gle/ciwifu6R62FmUgBB7).

Just want a look around first? Open the app and choose **Preview demo UI** to browse the screens with demo data, offline.

---

## Privacy and limits

Your session, device keys and settings stay on your phone. There's no Aetherion server collecting them. Plugin secrets are encrypted with Android Keystore, removed when you disable or uninstall the plugin, and the Logs tab hides sensitive values.

- **Accounts with 2FA aren't supported yet.** Sign-in won't work on them for now.
- **Use accounts and devices you control**, and follow the platform's terms. Those terms and the underlying protocol can change, and this is only a v0.0.1 preview.
- **Only install plugins you trust.** Plugins run inside the app in a restricted Python environment, not as a separate isolated process. Each plugin is held to the permissions and bundle hash you agreed to at install time, but **Reviewed** on the Hub means the plugin was looked over for safety before listing. It is not a guarantee and does not prevent mistakes or negligence by plugin authors or users — always check the permissions a plugin requests and do your own diligence.
- **Background auto-sync is experimental.** It needs a separate opt-in, shows a notification while it runs, and is still subject to Android's battery and background limits.
- **Optional plugin feeds:** some plugins read community feeds (for example a Last.fm fallback) that aren't official APIs and can lag or go offline; you can turn them off or limit local now-playing to selected music apps.

---

## Coming in the next version

Planned for the next preview update — details may change:

- Two-factor authentication (2FA) account sign-in support.
- A dynamic native warm-up engine with configurable warm-up steps and per-action compatibility rules.
- More live-verified SDK protocol items from the planned list.
- Support for different licenses on plugins.
- Hub-owned signing and allowlist verification for plugin metadata and bundles.

---

## Contact

Have something to say!

Email: `animesh_varma@protonmail.com`

**Note:** I am a high school student building this project in my spare time. This is my first real attempt at a client and plugin ecosystem, so it's an ongoing learning process — there will be mistakes and rough edges. Contributors, pull requests, plugin ideas and general advice are always more than welcome!
