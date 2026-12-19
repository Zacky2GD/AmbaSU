<div align="center">

# AmbaSU

**KernelSU-Next manager fork rebuilt with KernelSU and Miuix UI libraries (public beta)**

[![Latest release](https://img.shields.io/github/v/release/Zacky2GD/AmbaSU?include_prereleases&label=release)](https://github.com/Zacky2GD/AmbaSU/releases)
[![Downloads](https://img.shields.io/github/downloads/Zacky2GD/AmbaSU/total)](https://github.com/Zacky2GD/AmbaSU/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)
[![Localized](https://img.shields.io/badge/localized-24%20languages-green)](#contribution)

</div>

> **Public beta** — AmbaSU is under active development. Expect bugs, rough edges, and frequent updates. If something breaks, please [open an issue](https://github.com/Zacky2GD/AmbaSU/issues) with your device, kernel version, and a diagnostics log from the app.

AmbaSU is a fork of the [KernelSU-Next](https://github.com/KernelSU-Next/KernelSU-Next) manager, rebuilt with the KernelSU and [Miuix](https://github.com/compose-miuix-ui/miuix) UI libraries. It keeps full compatibility with KernelSU-Next kernels and modules while adding a customization suite and an integrated music player.

## Features

- **KernelSU and Miuix theme** — the entire manager UI rebuilt with KernelSU and Miuix UI components, including the glass navigation bar with its sliding indicator
- **Customization suite** — custom app name, theme colors, static/GIF/video wallpapers with blur, custom fonts, liquid glass surfaces, transition styles, and a custom loading animation
- **Background effects** — rain, snow, sakura, stars, and more, with intensity control
- **Music player** — local library plus YouTube Music streaming (Home / Explore / Radio / Search), background playback, crossfade, queue and radio
- **Synced lyrics** — Apple Music-style fullscreen lyrics with word-by-word karaoke, translations, and multiple sources (lrc.red, LRCLIB, KuGou, YouTube Music)
- **PIN app lock** — salted, iterated hashing with lockout backoff and optional biometric unlock
- **Mount-mode switcher** — built-in OverlayFS and Magic Mount engines in ksud, switchable from Settings
- **Play Integrity checker** — read-only status checker with in-app verdict decoding using your own Google Cloud service-account key
- **Diagnostics log** — shareable in-app log for playback, streaming, and integrity troubleshooting
- **Localized** — 24 languages

## Compatibility

AmbaSU inherits KernelSU-Next's kernel support. It works with KernelSU-Next kernels in both **LKM (loadable kernel module)** and **GKI** modes, on the same devices and Android versions as upstream. Modules built for KernelSU / KernelSU-Next work unchanged.

> AmbaSU replaces the manager app only. It does not modify your kernel. If you use LKM mode, the bundled ksud carries the embedded kernel modules and refreshes the boot daemon automatically when needed.

## Installation

Download the latest APK from [Releases](https://github.com/Zacky2GD/AmbaSU/releases), install it over your existing KernelSU-Next manager, and confirm Home shows **Working**.

Full guide — requirements, first-open checks, safe-mode rescue (Volume Down), and rollback: **[docs/INSTALL.md](docs/INSTALL.md)**

## Play Integrity checker

AmbaSU can check your device's real Play Integrity verdicts (read-only, no spoofing). It needs a free Google Cloud project number, and optionally a service-account key to decode verdicts in-app.

Step-by-step setup: **[docs/PLAY-INTEGRITY.md](docs/PLAY-INTEGRITY.md)**

## Building

Fork it and let GitHub Actions build the APK for you, or build locally with JDK 21 + Android SDK + Rust.

Beginner-friendly fork and build guide: **[docs/BUILDING.md](docs/BUILDING.md)**

## Contribution

- **Bugs and requests:** [GitHub Issues](https://github.com/Zacky2GD/AmbaSU/issues) — include your device model, kernel version, AmbaSU version, and a diagnostics log (Settings → Diagnostics) when relevant.
- **Translations:** AmbaSU ships 24 locales. String resources live in `manager/app/src/main/res/values*/strings_ambasu.xml`; corrections and new locales are welcome via pull request.
- **Code:** pull requests are welcome. Please keep changes focused and describe the on-device test you ran.

## License

AmbaSU is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0 or later**, as published by the Free Software Foundation. See [LICENSE](LICENSE) for the full text.

Upstream components keep their own licenses: the KernelSU-Next manager and ksud are GPL-3.0-or-later, and the Miuix library is Apache-2.0. AmbaSU's modifications are GPL-3.0-or-later.

## Credits

- [KernelSU-Next](https://github.com/KernelSU-Next/KernelSU-Next) — the upstream manager and ksud this fork is built on
- [KernelSU](https://github.com/tiann/KernelSU) — the original project
- [Miuix](https://github.com/compose-miuix-ui/miuix) — the UI library powering the theme

### Contributors

| Contributor | Role |
| --- | --- |
| [<img src="https://avatars.githubusercontent.com/u/206833497?v=4&s=64" width="48" alt="zynx">](https://github.com/Zacky2GD) **zynx** ([@Zacky2GD](https://github.com/Zacky2GD)) | Creator and maintainer |

## Donations

Coming soon.
