# Day VBrowser

> **Great Love Sovereign Edition** — Made with 💕 by Great Love Sovereign

An independent, clean-room Android browser with built-in **VPN Hub**, written in Kotlin + Jetpack Compose and powered by **Mozilla GeckoView 136** (`arm64-v8a`, MPL-2.0).

## Features
- **Day VPN Hub (Built-in WireGuard + VPNGate Picker)**:
  - **Built-in WireGuard Tunnel** (`com.wireguard.android:tunnel`, Apache 2.0): Native Android `VpnService` right inside Day VBrowser. Import or paste `.conf` profiles (Proton VPN free tier, Cloudflare WARP, Mullvad, self-hosted), manage multiple named tunnels, 1-tap Connect/Disconnect, and live Rx/Tx traffic counters.
  - **VPNGate Live Server Picker + 1-Tap OpenVPN Handoff**: Fetches VPNGate CSV relays (with editable mirror URL + CSV file/paste fallback for networks that block `vpngate.net`), search & sort by Speed/Ping/Country, decodes Base64 `.ovpn` profiles to `Downloads/DayVBrowser`, and opens them directly in **OpenVPN for Android** or **OpenVPN Connect**.
- **Real Firefox Add-ons (`.xpi`)**: Install signed WebExtensions directly from `addons.mozilla.org` (uBlock Origin, Dark Reader, Privacy Badger, SponsorBlock, Violentmonkey, and more) or local `.xpi` files.
- **Built-in Day Shield & Blockers**: Strict Enhanced Tracking Protection, request-level ad/tracker/crypto-miner blocking, popup suppression, and cookie-banner cosmetic hiding.
- **HD Media Grabber & YouTube Downloader**: Real-time per-tab detection of `.mp4`, `.webm`, `.mp3`, `.m4a`, `.m3u8` HLS (with master playlist quality expansion & AES-128 decryption), plus embedded **NewPipeExtractor** + lossless hardware `MediaMuxer` for full **4K / 1440p / 1080p60 / 1080p / 720p / 480p / 360p / Audio M4A** extraction.
- **Ultra-Fast Multi-Threaded Downloader**: Up to **16 parallel HTTP `Range` connections**, pause/resume, thumbnails, retry backoff, Wi-Fi-only toggle, and live speed meter. Saves to `Downloads/DayVBrowser`.
- **Privacy & Routing**: Built-in DNS-over-HTTPS (`Cloudflare 1.1.1.1`, `AdGuard DNS`, `Quad9`) and custom HTTP / SOCKS5 / Orbot proxy routing.
- **Modern Sovereign UI**: Royal Gold Dark default theme + Champagne Parchment Light toggle, tabs, private browsing, bookmarks, history, desktop site mode, GitHub link, and in-app update checker.

## Note
- **Day Browser** (`RaceAnime/day-browser`) remains the clean VPN-free edition.
- **Day VBrowser** (`RaceAnime/day-vbrowser`) is the dedicated VPN-enabled edition and installs side-by-side (`com.dayvbrowser.app`).

## Build
GitHub Actions builds and signs `DayVBrowser-release.apk` (with `SHA256SUMS`) automatically on pushes and version tags (`v*`).
