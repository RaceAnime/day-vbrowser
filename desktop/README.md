# Day VBrowser Desktop

**Dependable, Vivaldi-customizable, Brave-hardened desktop browser** bringing every feature of **Day VBrowser** Android to **Windows, Linux, and macOS** on a real Chromium (`WebContentsView`) engine.

## Features

### Vivaldi-Grade Customization & Desktop UX
- **Flexible Tab Bar:** Top, Bottom, Left (Vertical Tabs), or Right (Vertical Tabs)
- **Address Bar Position:** Top or Bottom
- **Workspaces & Tab Stacks:** Separate *Personal / Work / Dev* tabs, color-coded tab groups, drag-to-reorder, **Split View** (tile 2 tabs side by side), pinned tabs, auto-hibernation, and Recently Closed Tabs (`Ctrl+Shift+T`)
- **6 Themes + Custom Accent:** Obsidian Cyber Cyan (default), Arctic Frost Cyan, Sovereign Royal Gold, Midnight Emerald, Crimson Noir, Paper Light — plus custom accent color, corner radius, and UI density
- **Quick Commands (`Ctrl+K`):** Search tabs, bookmarks, and browser commands instantaneously
- **Right-Drag Mouse Gestures:** Left = Back, Right = Forward, Up = Reload, Down = New Tab

### Encrypted Password Manager
- Save & update prompt on login form submission
- One-click **Autofill** button right inside the address bar
- OS Keychain encryption (`safeStorage`) + optional **Master Password** (PBKDF2-SHA256 180k + AES-256-GCM)
- Strong password generator, strength/reuse security audit, and **Chrome/Brave CSV import & export**

### Improved Bookmarks Bar & Manager
- Nested folder dropdowns right on the **Bookmarks Bar**
- Quick star button with folder picker (`Ctrl+D`)
- Full manager (`day://bookmarks`) with folder filtering, tag search, edit, duplicate finder, and **Chrome / Brave / Firefox HTML import & export**

### Full History Manager (`Ctrl+H`)
- Grouped by **Today**, **Yesterday**, **Earlier This Week**, and older dates
- **Most Visited Sites** quick filters, live search, and time-range filtering (Last Hour / 24h / 7 Days / 30 Days / All Time)
- **Multi-select bulk delete**, one-click **Forget Site (delete by domain)**, bookmark from history, **Clear by time range**, and **JSON / CSV export**

### 16x Downloader With **"Open Webpage"** Button
- Multi-threaded parallel HTTP `Range` engine (1–16 threads) + native Chromium download tracking
- Every active and completed download records its **`sourcePageUrl`** and displays an explicit **🌐 Open Webpage** button right on the live download bar, side panel, and full Downloads manager
- Pause/resume/cancel, live speed/ETA, SHA-256 malware risk scan, and optional **VirusTotal hash-only check**

### Zero-Knowledge Cross-Device Sync (Passkey & Account Linking)
- Encrypted end-to-end with **PBKDF2-SHA256 (180k) + AES-256-GCM** using your **Sync Passkey** (no plaintext ever leaves your device)
- Deterministic LWW + tombstone merge (safe concurrent edits across devices)
- **4 sync modes:**
  1. **LAN P2P Wi-Fi Sync** with real QR pairing code (zero cloud needed)
  2. **GitHub Gist Account Linking** (private zero-knowledge encrypted gist)
  3. **WebDAV / Nextcloud / ownCloud**
  4. **Portable `.dvbsync` encrypted file** export/import

### Brave-Style Day Shield & Anti-Malware
- Ad, tracker, cryptominer, popunder & cosmetic ad blocking + cookie banner suppression
- URL tracking parameter stripping (`utm_*`, `fbclid`, `gclid`, `mc_eid`, etc.)
- **HTTPS-First upgrades**, third-party cookie stripping, Global Privacy Control (`Sec-GPC: 1`), WebRTC IP-leak hardening, granular site permissions
- **Anti-Malware & Phishing Guard:** local URLHaus + OpenPhish threat feed refresh (never sends visited URLs externally!) + IDN homograph / brand-impersonation warnings
- **Encrypted DNS-over-HTTPS (DoH):** Cloudflare 1.1.1.1, AdGuard DNS, Quad9, Mullvad DNS

### Built-In Day VPN Hub
- **VPNGate** (17 bundled seed relays + hourly live mirror refresh + search/sort + Check IP + live logs)
- **Instant Browser Proxy** (SOCKS5 / HTTP / Tor / Orbot + fail-closed Kill Switch — works with zero admin rights!)
- **OpenVPN (`.ovpn`)** sanitizer & runner (requires system `openvpn` binary)
- **WireGuard (`.conf`)** manager & real Curve25519 (X25519) keypair generator (requires system `wireguard` / `wg-quick`)

### Power Tools & Media Grabber
- **Universal Media & File Grabber** with HLS `.m3u8` master playlist expansion + built-in Media Player
- **FFmpeg Media Studio** (To MP3, To M4A, To MP4 remux, Trim, To GIF, Snapshot, Mute, Boost Audio — detects system `ffmpeg`)
- **Private Encrypted Vault** (PBKDF2 PIN + AES-256-GCM)
- **LAN Wi-Fi Share** with real QR code
- **Safe Archive Extractor** (zip-slip-protected `.zip` + system `tar`)
- **Chromium Unpacked Extension Loader** + curated add-on hub

## Running & Building

```bash
cd desktop
npm install
npm test
npm start
```

Build installers:

```bash
npm run dist:win     # Windows NSIS Setup, Portable .exe, MSI
npm run dist:linux   # Linux AppImage, .deb
npm run dist:mac     # macOS .dmg
```

## Security Notes
- Untrusted web pages run in sandboxed `WebContentsView`s (`contextIsolation: true`, `nodeIntegration: false`, `sandbox: true`).
- Atomic `.tmp` + `.bak` writes prevent data loss across crashes or power failure.
- Public VPNGate relays are volunteer-operated — avoid using them for banking or sensitive credentials; use WireGuard or your own trusted OpenVPN server instead.
