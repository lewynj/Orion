<div align="center">

# Orion Browser

**A fast, minimalist, privacy-focused Android web browser with built-in ad blocking, encrypted Custom DNS, Chrome extension support, and an interactive homescreen.**

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-24%20(Android%207.0)-0288D1?style=for-the-badge)](https://developer.android.com/tools/releases/platforms)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-35%20(Android%2015)-00695C?style=for-the-badge)](https://developer.android.com/about/versions/15)
[![AGP](https://img.shields.io/badge/AGP-8.7.3-4285F4?style=for-the-badge&logo=gradle&logoColor=white)](https://developer.android.com/build/releases/gradle-plugin)

</div>

---

## Overview

**Orion** is a lightweight native Android browser built with Kotlin and Material 3. Designed for speed, clean visuals, and zero clutter, Orion combines modern edge-to-edge UI, built-in ad & tracker protection, RFC 8484 DNS-over-HTTPS filtering, Chrome extension support (including Load Unpacked), and a personalized homescreen featuring a GitHub-style activity heatmap and an original 60 fps arcade mini-game.

---

## Key Features

### Homescreen Experience
- **Activity Heatmap Panel** — A GitHub-style 7-row contribution grid that visualizes your daily browsing & app activity, daily count, and active day streak in both Light and Dark themes.
- **Orion Pulse Mini-Game** — An original 60 fps dual-rail gravity-flip arcade game built directly into the homescreen. Tap to invert gravity between energy rails, dodge plasma gates and prisms, collect star shards for up to `5×` combo multipliers, and track your persistent high score.
- **Quick Search & Recently Visited** — Instant search bar with keyboard-safe edge-to-edge insets, paired with a horizontal left-to-right **Recently Visited** website carousel for 1-tap navigation.

### Privacy, Ad Blocking & Custom DNS
- **Built-in Ad & Tracker Blocker** — Fast $O(1)$ domain/path request interception, popup & redirect blocking, cosmetic CSS cleanup, and dedicated YouTube ad-slot shielding.
- **Encrypted Custom DNS (DoH)** — Toggleable RFC 8484 DNS-over-HTTPS resolver with TTL caching, sinkhole detection (`NXDOMAIN`, `REFUSED`, `0.0.0.0`, `::`), and a live **Test DNS** latency check.

| Provider | Hostname / Endpoint | Highlights |
| :--- | :--- | :--- |
| **Control D** | `1j3wfcosjhu.dns.controld.com` | Blocks YouTube ads & trackers via encrypted DoH |
| **AdGuard DNS** | `dns.adguard-dns.com` | System-wide ad & tracker blocking |
| **Cloudflare DNS** | `cloudflare-dns.com` | Fast, privacy-first `1.1.1.1` resolver |
| **Google DNS** | `dns.google` | Reliable global `8.8.8.8` resolver |

### Chrome Extensions & Developer Tools
- **Chrome Web Store Support** — Browse the Chrome Web Store directly inside Orion and install extensions with a 1-tap floating **Install** banner, or install via extension URL / 32-character ID.
- **CRX2 / CRX3 & Manifest V2/V3 Parsing** — Automatically unpacks `.crx` binaries, resolves localized `_locales` strings, and injects matching content scripts and stylesheets.
- **Load Unpacked & Local Packages** — Load unpacked extension folders straight from device storage via Android's Storage Access Framework (`OpenDocumentTree`), or import `.crx`, `.zip`, and `.json` packs.

### Smooth Media & Modern Android UX
- **Fullscreen Video Rotation** — Proper `WebChromeClient` custom view handling automatically rotates YouTube and HTML5 fullscreen videos to landscape and restores portrait cleanly on exit.
- **Android 15 Edge-to-Edge** — Dynamic `WindowInsetsCompat` handling for system bars and IME keyboards so the search bar never gets hidden behind the keyboard.
- **Lightweight Architecture** — In-memory caching with asynchronous disk persistence, GPU `PixelCopy` previews, `DiffUtil` list updates, multi-tab management, browsing history, RAM saver, and Light / Dark / System themes.

---

## Request & Extension Pipeline

```mermaid
flowchart LR
    A["WebView Request"] --> B{"Custom DNS (DoH)"}
    B -- "Sinkhole / NXDOMAIN" --> X["Blocked"]
    B -- "Allowed" --> C{"Built-in AdBlocker"}
    C -- "Ad / Tracker Match" --> X
    C -- "Clean" --> D["Page Render"]
    D --> E["Cosmetic & YouTube Ad Shield"]
    D --> F["Chrome / Unpacked Extensions (JS & CSS)"]
```

---

## Project Structure

```text
Orion/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/orion/browser/
│       │   ├── MainActivity.kt              # Browser host, WebView, insets, fullscreen video & nav
│       │   ├── OrionApplication.kt          # App initialization & theme setup
│       │   ├── browser/
│       │   │   ├── AdBlocker.kt             # Network ad/tracker filter & YouTube ad shield
│       │   │   ├── CustomDnsResolver.kt     # RFC 8484 DNS-over-HTTPS client & sinkhole detector
│       │   │   └── TabManager.kt            # Multi-tab state management
│       │   ├── data/
│       │   │   ├── ActivityTracker.kt       # Daily user activity & streak persistence
│       │   │   ├── Models.kt                # Data models & DnsProvider definitions
│       │   │   ├── PreferencesManager.kt    # SharedPreferences wrapper
│       │   │   ├── PreviewManager.kt        # Async GPU PixelCopy page snapshots
│       │   │   └── SiteRepository.kt        # Cached bookmarks, recent sites & history store
│       │   ├── extensions/
│       │   │   └── ExtensionManager.kt      # Chrome Web Store CRX, Load Unpacked & JS/CSS injection
│       │   └── ui/
│       │       ├── ActivityHeatmapView.kt   # Custom Canvas GitHub-style activity grid
│       │       ├── OrionPulseGameView.kt    # 60 fps dual-rail gravity-flip homescreen game
│       │       ├── RecentSitesAdapter.kt    # Horizontal recently visited sites RecyclerView adapter
│       │       ├── ExtensionsActivity.kt    # Extension manager, Chrome Web Store & Load Unpacked UI
│       │       ├── AppearanceActivity.kt    # Theme & Custom DNS configuration screen
│       │       ├── HistoryActivity.kt       # Browsing history viewer & search
│       │       └── AboutActivity.kt         # App version & info screen
│       └── res/                             # Layouts, Material 3 themes, adaptive icons & strings
├── build.gradle.kts
├── settings.gradle.kts
└── sample-extension-pack.json               # Example JSON extension pack
```

---

## Tech Stack & Permissions

- **Language:** Kotlin `2.0.21` (JVM Target 17)
- **UI:** Android Views, ViewBinding, Material Components 3 (`1.12.0`), Custom 2D Canvas Views
- **Web Engine:** Android System `WebView` + `androidx.webkit` (`1.12.1`)
- **Build System:** Gradle `8.9`, Android Gradle Plugin `8.7.3`
- **Permissions:** Minimal footprint — only `INTERNET` and `ACCESS_NETWORK_STATE` (no location, contacts, or background tracking permissions).

---

## Getting Started

### Prerequisites
- **Android Studio** Ladybug (2024.2.1) or newer
- **JDK 17**
- **Android SDK 35** (`compileSdk = 35`, `minSdk = 24`)

### Build & Run

1. **Clone the repository:**
   ```bash
   git clone https://github.com/lewynski/Orion.git
   cd Orion
   ```

2. **Open in Android Studio:**
   - Launch Android Studio and select **Open** → choose the `Orion` folder.
   - Wait for Gradle Sync to finish.
   - Select an Android device or emulator (API 24+) and click **Run** (`Shift + F10`).

3. **Or build from the command line:**
   ```bash
   # If Gradle is installed locally
   gradle :app:assembleDebug
   ```
   The debug APK will be generated at:
   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```

---

## Contributing

Contributions, bug reports, and feature ideas are welcome!

1. Fork the repository.
2. Create a feature branch (`git checkout -b feature/your-feature`).
3. Commit your changes (`git commit -m "Add your feature"`).
4. Push to your branch (`git push origin feature/your-feature`).
5. Open a Pull Request.

---

## License

This project is open source. Add a `LICENSE` file (such as the [MIT License](https://choosealicense.com/licenses/mit/)) to specify your preferred licensing terms.
