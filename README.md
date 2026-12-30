<img src="docs/logo.svg" width="72" height="72" alt="Aetherion logo">

# Aetherion

**An independent, local-first Android client for Instagram Notes and profiles, built to grow through plugins.**

[Aetherion](https://github.com/Animesh-Varma/Aetherion) · [Aetherion SDK](https://github.com/Animesh-Varma/Aetherion-SDK) · [Aetherion Hub](https://github.com/Animesh-Varma/Aetherion-hub) · [Releases](https://github.com/Animesh-Varma/Aetherion-app/releases/latest)

Contact: <animesh_varma@protonmail.com>

> **Status:** public v0.0.1 (Hedgehog) preview. It's an early build I'm working on in the open, so expect rough edges. Use it with accounts and devices you control, and follow the platform's terms.
>
> **Accounts with 2FA are not supported yet.**
>
> Aetherion is an independent project, not affiliated with, authorized by, or endorsed by Meta Platforms, Inc. or Instagram. Instagram is a trademark of its owner. This is an unofficial client for personal use, provided as-is and at your own risk.

## Screenshots

| Profile (demo data) | Plugin Hub | Euterpe details | Install consent |
|---|---|---|---|
| <img src="docs/screenshots/profile.png" width="220" alt="Profile screen with demo data"> | <img src="docs/screenshots/hub.png" width="220" alt="Plugin Hub list"> | <img src="docs/screenshots/euterpe.png" width="220" alt="Euterpe plugin detail with harp logo"> | <img src="docs/screenshots/consent.png" width="220" alt="Install consent permissions page"> |

## What Aetherion is

Aetherion is a small Android app I'm building in the open. It talks to Instagram straight from your phone and keeps your session on the device. There's no cloud backend, no relay server and no separate account to create.

Notes and profiles are where it starts, but the plan is bigger than that. The app is built around a plugin runtime and SDK so more of what you can do on Instagram can be added over time without making the core harder to trust or use. At v0.0.1, Notes are the only thing Aetherion writes — it doesn't send DMs, follow people, or post stories.

Just want a look around first? Open the app and choose **Preview demo UI** to browse the screens with demo data, offline.

## What you can do

**Your profile and activity.** The Profile tab shows your signed-in account's profile summary and connection state. The Logs tab shows plugin activity and host warm-up steps, and keeps a private on-device history of recent Note changes you can copy with **Copy notes** (last 100 writes; cleared with app data).

**Notes, through plugins.** Aetherion supports Instagram Notes at the app level, and the Hub's Set Note plugin gives you a composer for them — multi-line text, styles or colours, music, a location, a GIF, an audience and comments. Euterpe can also update your Note automatically from what you're listening to.

**Try plugins from the Hub.** The app doesn't ship with any plugins built in. Open the **Plugins** tab and choose **Hub** to browse what's listed on the [Aetherion Hub](https://github.com/Animesh-Varma/Aetherion-hub) (pull down or tap **Sync** to refresh the list), then open a plugin page to see what it does, who made it and what permissions it wants. Nothing is downloaded until you tap **Install** and go through the consent screens. Updates go through the same screens. Three plugins are on the Hub right now:

- **Profile Viewer** — look up an Instagram username and open the profile inside Aetherion, including private accounts you already see as a mutual follower.
- **Set Note** — compose an Instagram Note with text, music, location, a GIF, styles, audience and comments.
- **Euterpe** — share what you're listening to as your Instagram Note, with optional matched music and an idle Note for when nothing is playing.

You can also add a local `.py` file yourself with **Add plugin**. Aetherion treats it as Unofficial, and it won't update through the Hub.

## Privacy and limits

Your session, device keys and settings stay on your phone. There's no Aetherion server collecting them. Plugin secrets are encrypted with Android Keystore, removed when you disable or uninstall the plugin, and the Logs tab hides sensitive values.

A few things worth knowing before you start:

- **Accounts with 2FA aren't supported yet.** Sign-in won't work on them for now.
- **Use accounts and devices you control**, and follow the platform's terms. Those terms and the underlying protocol can change, and this is only a v0.0.1 preview.
- **Only install plugins you trust.** Plugins run inside the app in a restricted Python environment, not as a separate isolated process. Each plugin is held to the permissions and bundle hash you agreed to at install time, but **Reviewed** on the Hub only means the plugin is listed and looked over by Aetherion's maintainer — it isn't a security audit.
- **Background auto-sync is experimental.** It needs a separate opt-in, shows a notification while it runs, and is still subject to Android's battery and background limits.
- **Euterpe's on-by-default Last.fm fallback** reads a volunteer community feed at `lfm.xiffy.nl`, not an official Last.fm API, so it can lag or go offline. You can turn it off or limit local now-playing to selected music apps.

## Contact

**Email:** <animesh_varma@protonmail.com> · **Issues:** [Aetherion-app issues](https://github.com/Animesh-Varma/Aetherion-app/issues) · **Plugin submissions:** [Submit a plugin](https://forms.gle/kAtqbz25WWVU88Vt9) · **Plugin reports:** [Report a plugin](https://forms.gle/ciwifu6R62FmUgBB7)

## License

Copyright (C) 2026 Animesh Varma. Aetherion-app is licensed under **GPL-3.0-or-later**; see [LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for bundled third-party components.
