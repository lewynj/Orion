<div align="center">

<img src="OrionLogo.png" width="128" height="128" alt="Orion Logo" />

# Orion

**A fast, minimalist, privacy-focused Android web browser with built-in ad blocking, encrypted Custom DNS, Chrome extension support, and an interactive homescreen.**

[![Latest Release](https://img.shields.io/github/v/release/lewynski/Orion?style=for-the-badge&label=Release&color=2EA043)](https://github.com/lewynski/Orion/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/lewynski/Orion/total?style=for-the-badge&label=Downloads&color=1F6FEB)](https://github.com/lewynski/Orion/releases)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--35)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![License: MIT](https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge)](LICENSE)

<br />

[![Download Latest APK](https://img.shields.io/badge/Download_Orion_APK-Tap_to_Download-111827?style=for-the-badge&logo=android&logoColor=3DDC84)](https://github.com/lewynski/Orion/releases/latest/download/Orion.apk)

<p>
  <a href="#highlights">Highlights</a> ·
  <a href="#download">Download</a> ·
  <a href="#custom-dns">Custom DNS</a> ·
  <a href="#chrome-extensions">Extensions</a> ·
  <a href="#license">License</a>
</p>

</div>

---

## Download

Tap the button below to automatically download the latest **Orion** Android APK, or browse all versions on [Releases](https://github.com/lewynski/Orion/releases).

<div align="center">

| Package | Compatibility | Direct Download |
| :--- | :--- | :---: |
| **Orion (Universal APK)** | Android 7.0+ (API 24 – Android 15) | [![Download APK](https://img.shields.io/badge/Download-Orion.apk-2EA043?style=flat-square&logo=android&logoColor=white)](https://github.com/lewynski/Orion/releases/latest/download/Orion.apk) |

</div>

> **Installation tip:** On your Android device, tap **Download**, open `Orion.apk`, and allow *Install unknown apps* if prompted.

---

## Highlights

- **Interactive Homescreen** — Clean upper-left Orion branding, a GitHub-style 7-row **Activity Heatmap** tracking your daily browsing & streak, an original 60 fps dual-rail gravity-flip game (**Orion Pulse**), keyboard-safe search bar, and a horizontal left-to-right **Recently Visited** strip.
- **Essential Browser Controls** — Full **Cookies & Site Data** management (enable/disable, block third-party cookies, per-site cookie inspection & clearing, Clear Browsing Data), **JavaScript** toggle & native dialogs, **Pop-up Blocker**, **Do Not Track (`DNT`)**, **Desktop Site** mode, **Find in Page**, **Bookmarks**, **Downloads Manager**, file uploads, webpage long-press menu, and selectable **Default Search Engines** (Google, DuckDuckGo, Brave, Bing, Yahoo).
- **Built-in Ad & YouTube Ad Shield** — Fast $O(1)$ domain/path request filtering, popup & redirect interception, cosmetic CSS cleanup, and dedicated YouTube ad-slot shielding.
- **Encrypted Custom DNS (DoH)** — Toggleable RFC 8484 DNS-over-HTTPS resolver with TTL caching, sinkhole detection (`NXDOMAIN`, `REFUSED`, `0.0.0.0`, `::`), and a live latency **Test DNS** button.
- **Chrome Extensions & Load Unpacked** — Browse the Chrome Web Store inside Orion for 1-tap `.crx` downloads, install by URL/ID, or load unpacked extension folders straight from device storage.
- **Smooth Media & Modern UX** — Automatic landscape rotation for YouTube and HTML5 fullscreen videos, Android 15 edge-to-edge IME insets, GPU `PixelCopy` previews, multi-tab management, RAM saver, and Light / Dark / System themes.
- **Minimal Permissions** — Only requires `INTERNET` and `ACCESS_NETWORK_STATE` (plus legacy Android 7–9 `WRITE_EXTERNAL_STORAGE` for downloads). No location, contacts, or background tracking permissions.

---

## Custom DNS

Toggle **Custom DNS** anytime in **Settings → Appearance** or directly from the browser settings sheet.

| Provider | Hostname / Endpoint | Highlights |
| :--- | :--- | :--- |
| **Control D** | `1j3wfcosjhu.dns.controld.com` | Blocks YouTube ads & trackers via encrypted DoH |
| **AdGuard DNS** | `dns.adguard-dns.com` | System-wide ad & tracker blocking |
| **Cloudflare DNS** | `cloudflare-dns.com` | Fast, privacy-first `1.1.1.1` resolver |
| **Google DNS** | `dns.google` | Reliable global `8.8.8.8` resolver |

---

## Chrome Extensions

- **Chrome Web Store:** Open **Extensions → Chrome Web Store** inside Orion and tap the floating **Install** banner on any extension page.
- **Install by URL / ID:** Paste any Chrome Web Store URL or 32-character extension ID to download and unpack CRX2/CRX3 packages automatically.
- **Load Unpacked & Local Packs:** Load an unpacked extension folder containing `manifest.json` (MV2 or MV3) via Android's folder picker, or import `.crx`, `.zip`, and `.json` files.

---

## License

Licensed under the [MIT License](LICENSE) — Copyright © 2026 [@lewynski](https://github.com/lewynski).

- **No Warranty:** Provided "as is", without warranty of any kind.
- **Independence:** Not affiliated with Google, Chrome, YouTube, Cloudflare, AdGuard, or Control D.
