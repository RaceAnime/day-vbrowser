<p align="center">
  <img src="assets/sovereign-symbol.png" width="88" alt="Great Love Sovereign" />
</p>

<h1 align="center">Day VBrowser</h1>

<p align="center">
  <strong>Independent GeckoView Android Browser with Built-in WireGuard &amp; OpenVPN Hub</strong><br/>
  Zero external VPN apps · Real Firefox add-ons · HD YouTube &amp; HLS downloader · Obsidian Cyber Cyan UI
</p>

<p align="center">
  <a href="https://github.com/RaceAnime/day-vbrowser/releases/latest">
    <img src="https://img.shields.io/github/v/release/RaceAnime/day-vbrowser?color=0891B2&label=Release&style=flat-square" alt="Latest Release" />
  </a>
  <a href="https://github.com/RaceAnime/day-vbrowser/actions/workflows/build.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/RaceAnime/day-vbrowser/build.yml?branch=main&color=10B981&label=Build&style=flat-square" alt="Build Status" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(arm64)-0F172A?style=flat-square&logo=android&logoColor=22D3EE" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Engine-GeckoView%20136-22D3EE?style=flat-square&logo=firefox&logoColor=03151F" alt="GeckoView 136" />
  <img src="https://img.shields.io/badge/VPN-WireGuard%20%2B%20OpenVPN-10B981?style=flat-square" alt="WireGuard and OpenVPN" />
</p>

---

## Download &amp; Install

1. Open the [**Latest Release (`v2.0.4`)**](https://github.com/RaceAnime/day-vbrowser/releases/latest).
2. Download **`DayVBrowser-release.apk`** (`arm64-v8a`, Android 8.0 / API 26+, ~101 MB).
3. Install the APK directly on your device — it uses package ID **`com.dayvbrowser.app`**, so it installs cleanly alongside [Day Browser](https://github.com/RaceAnime/day-browser).
4. *(Optional)* Verify integrity against **`SHA256SUMS`** attached to the release.

---

## Key Features

### Built-in Day VPN Hub *(Zero External Apps)*
- **Native OpenVPN Engine (`OpenVPN 2.x` &amp; `OpenVPN 3`):** Powered by an embedded `libopenvpn.so` / `libovpn3.so` core (`com.fleetvpn:openvpn`). Import/paste any `.ovpn` profile (Proton VPN free, Windscribe, self-hosted) or connect to VPNGate relays in **one tap**.
- **VPNGate 1-Tap Relay Picker:** Ships with 15 diverse starter relays in `assets/vpngate_seed.csv`, refreshes live from an hourly GitHub mirror (works even when `vpngate.net` is blocked by an ISP), supports custom mirror URLs &amp; CSV import/paste, search, sort by Speed/Ping/Country, and includes **Quick Connect**, **Check IP** (`ipinfo.io`), **Try Next Server**, and a live **`View Log`** panel.
- **VPNGate Compatibility Fixes:** Preserves `AES-128-CBC` cipher negotiation, enables OpenSSL 3 legacy provider + `compat-mode 2.4.0` + `tls-cert-profile insecure`, and automatically supplies `auth-user-pass` (`vpn` / `vpn`) when required.
- **Native WireGuard Tunnel:** Official `com.wireguard.android:tunnel` `VpnService` with `.conf` import/paste, multi-profile switching, live Rx/Tx counters, and an in-app **Curve25519 keypair &amp; template generator** (`New Key`).
- **Home Screen VPN Card:** Live connection status, protocol badge, and one-tap **Open / Stop** control right on the Home screen.

### Browser, Add-ons &amp; Media Downloader
- **Real Firefox Add-ons (`.xpi`):** Install signed WebExtensions straight from `addons.mozilla.org` (uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey) or local `.xpi` files.
- **Day Shield &amp; Privacy:** Strict tracking protection, request-level ad/tracker/miner blocking, cookie-banner suppression, encrypted **DNS-over-HTTPS** (`Cloudflare 1.1.1.1`, `AdGuard DNS`, `Quad9`), and custom HTTP / SOCKS5 / Orbot proxy routing.
- **HD YouTube &amp; HLS Media Grabber:** Per-tab stream isolation, poster thumbnails, HLS `.m3u8` master playlist expansion &amp; AES-128 decryption, plus embedded **NewPipeExtractor** + lossless hardware `MediaMuxer` for **4K / 1440p / 1080p60 / 1080p / 720p / 480p / 360p / Audio M4A**.
- **16x Multi-Threaded Downloader:** Parallel HTTP `Range` engine with pause/resume, retry backoff, Wi-Fi-only toggle, and live speed meter. Saves to `Downloads/DayVBrowser`.
- **Distinct Cyber Cyan Aesthetic:** Custom **Cyan → Emerald Shield `V`** app icon, **Obsidian Cyber Cyan** (dark) &amp; **Arctic Frost Cyan** (light) themes, portrait medallion Home screen, private tabs, bookmarks, history, desktop site toggle, and in-app update checker.

---

## Security &amp; Transparency

- **Day VBrowser** is a clean-room Kotlin + Jetpack Compose project.
- Public **VPNGate** relays are volunteer-operated — avoid using them for banking or sensitive credentials. Use WireGuard or your own trusted OpenVPN server for sensitive traffic.
- All release APKs are signed with a persistent release keystore in GitHub Actions and accompanied by `SHA256SUMS`.

---

## Tech Stack

| Component | Technology |
| :--- | :--- |
| Language &amp; UI | Kotlin 2.0, Jetpack Compose, Material 3 |
| Browser Engine | Mozilla GeckoView 136 (`arm64-v8a`, MPL-2.0) |
| WireGuard Core | `com.wireguard.android:tunnel` (Apache 2.0) |
| OpenVPN Core | `com.fleetvpn:openvpn` — OpenVPN 2.x + 3 (Apache 2.0) |
| Stream Extraction | TeamNewPipe `NewPipeExtractor` + Android `MediaMuxer` |
| Build &amp; CI | Gradle 8.10, AGP 8.7, GitHub Actions |

## Building from Source

```bash
git clone https://github.com/RaceAnime/day-vbrowser.git
cd day-vbrowser
gradle assembleRelease
```

Optional GitHub Actions signing secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

---

## More Great Love Sovereign Projects

- **[Day Browser](https://github.com/RaceAnime/day-browser)** — Clean, VPN-free Royal Gold GeckoView browser
- **[Code Race](https://github.com/RaceAnime/code-studio)** — Dual-mode Android IDE with offline TinyCC &amp; online compilers
- **[Dayscanner](https://github.com/RaceAnime/dayscanner)** — 100% offline glassmorphic document scanner &amp; PDF suite
- **[DwnRace](https://github.com/RaceAnime/dwnrace)** — Light cyan browser &amp; media downloader

<p align="center">
  <img src="assets/sovereign-symbol.png" width="32" alt="Great Love Sovereign" /><br/>
  <sub>Made with 💕 by <strong>Great Love Sovereign</strong></sub>
</p>
