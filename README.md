<div align="center">

<img src="app/src/main/res/drawable-nodpi/sensei_emblem_transparent.png" alt="Sensei Share Logo" width="128" height="128" />

# SENSEI SHARE

**Obsidian-minimalist, zero-cloud Android file sharing — offline over Wi-Fi / Hotspot, or anywhere in the world over encrypted P2P Wormhole.**

<p>
  <a href="https://github.com/SenseiRyuu/SenseiShare/releases/tag/v2.0.0">
    <img src="https://img.shields.io/badge/Release-v2.0.0-10B981?style=for-the-badge&logo=github&logoColor=white&labelColor=0F0F14" alt="Release v2.0.0" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%20--%2015-E4E4E7?style=for-the-badge&logo=android&logoColor=10B981&labelColor=0F0F14" alt="Android 8.0 to 15" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-A1A1AA?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=0F0F14" alt="Kotlin 2.0.21" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-71717A?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=0F0F14" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Cloud%20Storage-Zero%20Uploads-10B981?style=for-the-badge&labelColor=0F0F14" alt="Zero Cloud Uploads" />
</p>

<p>
  <a href="https://github.com/SenseiRyuu/SenseiShare/releases/download/v2.0.0/SenseiShare-v2.0.0.apk"><strong>⬇ Download APK (v2.0.0)</strong></a>
  &nbsp;•&nbsp;
  <a href="https://senseiryuu.github.io/SenseiShare/"><strong>🌐 Open Web Receiver</strong></a>
  &nbsp;•&nbsp;
  <a href="https://github.com/SenseiRyuu/SenseiShare/releases"><strong>📦 All Releases</strong></a>
  &nbsp;•&nbsp;
  <a href="#-app-preview"><strong>📸 Previews</strong></a>
  &nbsp;•&nbsp;
  <a href="#-how-it-works"><strong>⚙ How It Works</strong></a>
  &nbsp;•&nbsp;
  <a href="#-credits--acknowledgments"><strong>🙏 Credits</strong></a>
</p>

<br />

*No accounts. No ads. No tracking. No file-size cloud caps.*

</div>

---

## 📸 App Preview

<div align="center">

| **Home & Live Radar** | **Send • Wi-Fi LAN & QR** | **Send • Offline Hotspot** |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01-home-radar.jpg" alt="Sensei Share Home and Live Radar" width="230" /> | <img src="docs/screenshots/02-send-wifi-qr.jpg" alt="Sensei Share Wi-Fi LAN and Branded QR" width="230" /> | <img src="docs/screenshots/03-send-hotspot.jpg" alt="Sensei Share Offline Hotspot Mode" width="230" /> |
| **Send • Live P2P Wormhole** | **Receive • QR Scanner** | **Transfer History** |
| <img src="docs/screenshots/04-send-wormhole.jpg" alt="Sensei Share Live P2P Wormhole" width="230" /> | <img src="docs/screenshots/05-receive-scanner.jpg" alt="Sensei Share QR Scanner and Wormhole Join" width="230" /> | <img src="docs/screenshots/06-history.jpg" alt="Sensei Share Transfer History" width="230" /> |

</div>

---

## ✨ Three Ways to Share

Sensei Share combines **three real transfer engines** behind one smooth inner-track slider so you can drop files across the room or across countries:

| Mode | Best For | Internet Needed? | Encryption | Browser Support |
| :--- | :--- | :---: | :---: | :---: |
| **📶 Wi-Fi LAN** | Phones on the same Wi-Fi router | **No** | Local LAN HTTP + CRC32 | Yes — scan QR or open URL |
| **📡 Offline Hotspot** | No router, travel, outdoors | **No** | Private Hotspot + CRC32 | Yes — Wi-Fi Join QR + Portal |
| **🌐 Live P2P Wormhole** | Different networks, cities, or Android → iPhone/PC | **Yes** | **End-to-End WebRTC (DTLS/SCTP)** + **AES-256-GCM signaling** | Yes — [Live Web Receiver](https://senseiryuu.github.io/SenseiShare/) |

---

## 🚀 Full Feature Showcase

### ⚡ Hybrid Nearby Engine (Wi-Fi LAN & Offline Hotspot)
- **3-Layer Real Peer Discovery** — Combines Android `NsdManager` (`_senseishare._tcp.`), UDP broadcast beacons on port `47562` with instant unicast ACK, and a parallel `/24` HTTP `/api/ping` subnet sweep so nearby phones show up reliably on the **Live Radar**.
- **High-Throughput Local Server** — Embedded HTTP/1.1 server with `512 KB` TCP buffers, `WakeLock`, and low-latency `WifiLock` for sustained full-speed transfers.
- **HTTP Range (206) Resume** — Interrupted downloads automatically retry (up to 3 attempts) from the exact byte offset where they stopped.
- **Single-Pass CRC32 Verification** — Every pushed and pulled file is integrity-checked on the fly with zero extra disk pass.
- **One-Tap Streaming ZIP Portal** — Any device with a browser can download all queued files at once via `/download-all.zip` (`Deflater.NO_COMPRESSION`, instant streaming without buffering).
- **Zero-Data Offline Hotspot** — Spins up a private Android `LocalOnlyHotspot` and displays both a **Wi-Fi Join QR** and a **Sensei Share QR**.

### 🌀 Zero-Setup Live P2P Wormhole
- **No Server Setup Required** — Works out of the box with zero configuration or logins.
- **6-Digit Room Code, QR & Share Link** — Pick files, tap **Open Wormhole**, and share the formatted 6-digit code, branded QR, or browser link (`https://senseiryuu.github.io/SenseiShare/#<code>`).
- **Dual-Broker Encrypted Signaling** — Uses pure-Kotlin MQTT 3.1.1 over TLS WebSockets (`broker.emqx.io:8084/mqtt` + `broker.hivemq.com:8884/mqtt`) simultaneously with **AES-256-GCM** encrypted payloads derived from your 6-digit code and `mid` deduplication.
- **Direct WebRTC DataChannel** — Waits for ICE gathering completion to pack full SDP candidates and streams files straight device-to-device with zero cloud storage.
- **Android → iPhone / PC / Mac** — Receivers without the Android app simply open the [Live Web Receiver](https://senseiryuu.github.io/SenseiShare/) in any modern browser.
- **Optional Custom Signaling / TURN** — Power users can deploy the included Cloudflare Worker ([`remote-worker/`](remote-worker/README.md)) and paste the URL in **Settings**.

### 📷 Branded QR Generator & Crash-Safe Lock-On Scanner
- **Custom Sensei Share QR** — Rounded-dot stylized QR codes featuring the centered Sensei Share metallic emblem.
- **Offline CameraX + ZXing Scanner** — Stride-safe YUV decoding with `GlobalHistogramBinarizer` fallback (great on bright/glary phone screens), tap-to-focus, torch toggle, and manual code/IP input.
- **Scan-Lock Burst Animation** — Decoded QRs trigger a ~480ms emerald-titanium lock-on sequence: contracting corner brackets, expanding pulse ring, animated checkmark, `QR LOCKED` pill, and main-thread haptics.

### 🌑 Obsidian Craft UI & Fluid Physics
- **5.0-Second Obsidian Splash Screen** — Centered metallic emblem stage with compass dial arc, 24 ticks, dual shimmer sweeps, ripple halos, and ambient mist particles transitioning smoothly into the main app.
- **Interactive White Snow Background** — 3-layer drifting snowfield (`SnowParticlesBackground`) with depth parallax: switching tabs fires a directional wind burst and subtle velocity streaks before settling back into gentle snowfall.
- **Smooth GPU Motion Blur** — Directional slide + crossfade + velocity scale smear with `RenderEffect` `Modifier.blur` on Android 12+ (`0.dp` at rest for zero idle lag) plus soft backdrop blur behind modals.
- **Refined Typography & Dock** — Bundled `Inter` font family, sliding inner-track pill dock, centered dynamic queued-count badge (`1`–`99+`), and tactile haptic feedback.
- **Real-Time Transfer HUD** — Circular glowing progress ring, orbiting comet indicator, live EMA speed & sparkline graph, ETA, CRC32 badge, and a **Completed Files Preview List** showing every saved/sent file with thumbnails, sizes, tap-to-**OPEN**, and a **HISTORY** shortcut.

### 🔄 In-App Auto Updater
- **GitHub Releases Integration** — Automatically checks for new versions shortly after launch (at most once every 2 hours) and manually anytime via **Settings → App Updates → CHECK**.
- **Aurora Showcase Dialog** — Animated glow crest, orbiting progress ring that morphs into a live `%` download arc and checkmark, shimmering `DOWNLOAD & INSTALL` button, clean markdown-free changelog cards, and persistent `SKIP VERSION`.
- **Direct APK Install** — Streams updates straight into `cacheDir/updates/` via OkHttp and launches Android's installer through `FileProvider` with guided `"Install unknown apps"` permission handling.

### 🛠 Built-In Utilities & Safety
- **Installed App (APK) Picker & Self-Share** — Send installed apps or tap **Share Sensei Share (.APK)** in Settings to beam the app directly to a friend offline.
- **Android Share Sheet Integration** — Share single or multiple files (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) straight from Gallery, Files, or any app into Sensei Share.
- **True Background Permission Flow** — Requests Android's `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (**Unrestricted Battery**) with OEM fallbacks so Wormhole & big transfers don't get killed when switching apps.
- **Wormhole Back-Press Safety Guard** — Amber disclaimers + hardware Back confirmation dialog (**Allow Background / Run in Background** • **Stay** • **Cancel**) + persistent silent foreground notification with live 6-digit code/progress and Cancel action.
- **Persistent Transfer History** — Categorized Sent/Received stats, 64-item LRU `MediaThumbnail` cache, tap-to-open, one-tap resend, delete, and clear all.
- **In-App Legal & Privacy Sheet** — Tabbed **Terms & Conditions** and **Privacy Policy** right inside **Settings**.

---

## ⚙ How It Works

### 1. Local Wi-Fi LAN & Offline Hotspot Flow
```mermaid
flowchart LR
    A["Sender Phone"] -->|"NSD _senseishare._tcp.\n+ UDP Beacon :47562\n+ /24 HTTP Sweep"| B["Receiver Radar"]
    A -->|"LocalOnlyHotspot\n+ Branded QR / Wi-Fi QR"| B
    B -->|"HTTP/1.1 GET /download/{i}\n(Range 206 Resume + 512 KB buf)"| A
    A -->|"Streamed bytes\n+ single-pass CRC32"| C["Downloads/SenseiShare"]
    A -->|"GET /download-all.zip\n(NO_COMPRESSION)"| D["Any Browser"]
```

### 2. Zero-Setup Live P2P Wormhole Flow
```mermaid
sequenceDiagram
    participant S as Sender (Android)
    participant B as Dual MQTT-WSS Brokers (EMQX + HiveMQ)
    participant R as Receiver (Android / Browser)

    S->>S: Generate 6-digit code & derive AES-256-GCM key + topic hash
    S->>S: Create WebRTC Offer & gather full ICE candidates
    S->>B: Publish encrypted OFFER (both brokers in parallel)
    R->>B: Subscribe to hashed topic using 6-digit code / QR
    B-->>R: Encrypted OFFER (deduplicated by message ID)
    R->>R: Decrypt, create WebRTC Answer & gather full ICE candidates
    R->>B: Publish encrypted ANSWER
    B-->>S: Encrypted ANSWER
    S<<->>R: Direct P2P WebRTC DataChannel (DTLS/SCTP)
    S->>R: JSON Manifest (receiver taps ACCEPT)
    S->>R: Binary file chunks + live CRC32 check
    R->>R: Save to Downloads/SenseiShare (or browser download)
```

> **Privacy note:** Brokers only relay short-lived **AES-256-GCM encrypted** WebRTC handshake signals derived from your 6-digit code. They never receive your encryption key, file names, or file bytes.

### 3. In-App Auto Updater Flow
```mermaid
flowchart LR
    A["App Launch / Settings CHECK"] --> B["GitHub Releases API\n(/releases/latest)"]
    B --> C{"Newer tag?"}
    C -- No --> D["Up to date"]
    C -- Yes --> E["Aurora UpdateDialog\n(Clean Parsed Changelog)"]
    E --> F["OkHttp Streaming Download\n(cacheDir/updates/*.apk)"]
    F --> G["FileProvider + Android Installer\n(In-place upgrade)"]
```

---

## 🧰 Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language & Build** | Kotlin `2.0.21` • Android Gradle Plugin `8.6.1` • Gradle `8.8` |
| **UI & Motion** | Jetpack Compose (BOM `2024.10.01`) • Material 3 • `RenderEffect` Blur • `Inter` Font |
| **Local Transfer Engine** | Android `NsdManager` • UDP Broadcast • Custom HTTP/1.1 Server • `ZipOutputStream` • `CRC32` |
| **Remote P2P Engine** | `io.getstream:stream-webrtc-android:1.3.10` • Pure-Kotlin MQTT 3.1.1 Codec • `AES/GCM/NoPadding` |
| **Networking & Updates** | `com.squareup.okhttp3:okhttp:4.12.0` • GitHub Releases API • `FileProvider` |
| **QR & Camera** | CameraX `1.4.0` (`core`, `camera2`, `lifecycle`, `view`) • ZXing Core `3.5.3` |
| **Web Receiver** | Single-file zero-backend HTML/JS hosted on GitHub Pages ([`docs/index.html`](docs/index.html)) |
| **Optional Custom Relay** | Cloudflare Workers + D1 SQLite ([`remote-worker/`](remote-worker/README.md)) |
| **Compatibility** | Min SDK `26` (Android 8.0) • Target/Compile SDK `35` (Android 15) • `arm64-v8a` & `armeabi-v7a` |

---

## 🔒 Permissions Explained

| Permission | Why It's Used |
| :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `CHANGE_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | Local Wi-Fi transfer server, mDNS/UDP discovery, Hotspot management, Wormhole P2P, and Auto Updater. |
| `NEARBY_WIFI_DEVICES` (`neverForLocation`) / `ACCESS_FINE_LOCATION` | Required by Android to discover nearby peers and create an Offline `LocalOnlyHotspot`. |
| `CAMERA` | Used strictly while scanning QR codes in the **Receive** tab. |
| `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK` | Live silent progress notification, screen-off transfers, and Cancel action. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional user-approved **Allow Background Permission** so Android doesn't kill Wormhole when switching apps. |
| `REQUEST_INSTALL_PACKAGES` | Lets the in-app **Auto Updater** launch Android's package installer for downloaded updates. |
| `VIBRATE` | Subtle tactile haptic feedback on taps, QR locks, and transfer completions. |
| `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) | Legacy Downloads saving on Android 8–9 only (Android 10+ uses Scoped `MediaStore`). |

---

## 📂 Project Structure

```text
SenseiShare/
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/com/senseishare/app/
│       │   │   ├── MainActivity.kt                  # Root navigation, motion blur, snow, Back guard & updater
│       │   │   ├── data/                            # SenseiStore prefs, AppExtractor, FormatUtils
│       │   │   ├── model/                           # ShareModels, TransferProgress, History records
│       │   │   ├── network/                         # HybridShareManager, LocalFileServer, WormholeShareManager,
│       │   │   │                                    # MqttSignalClient/Codec, AppUpdater, BackgroundPermissionHelper,
│       │   │   │                                    # TransferForegroundService
│       │   │   ├── qr/                              # QrCodeGenerator (custom rounded-dot), QrScannerView (CameraX+ZXing)
│       │   │   ├── theme/                           # SenseiColors, SenseiFontFamily (Inter), Theme
│       │   │   └── ui/
│       │   │       ├── components/                  # FloatingDock, TransferProgressOverlay, UpdateDialog, LegalSheet,
│       │   │       │                                # SnowParticlesBackground, RadarPulse, MediaThumbnail, AppPickerSheet
│       │   │       └── screens/                     # SenseiSplashScreen, HomeScreen, SendScreen, ReceiveScreen,
│       │   │                                        # HistoryScreen, SettingsSheet
│       │   └── res/                                 # Logo assets, bundled Inter fonts, FileProvider XML
│       └── test/java/com/senseishare/app/           # 24 JUnit unit tests (models, engine, QR, Wormhole, updater)
├── docs/
│   ├── index.html                                   # Live zero-backend Wormhole Web Receiver (GitHub Pages)
│   └── screenshots/                                 # App preview screenshots featured in this README
├── remote-worker/                                   # Optional self-hosted Cloudflare Worker + D1 signaling server
└── releases/                                        # Versioned signed APKs (v1.0.0 – v2.0.0)
```

---

## 🛠 Build & Run Tests

**Prerequisites:** JDK 17+, Android SDK (`compileSdk = 35`, `build-tools 35.0.0`), Gradle `8.8`.

```bash
# Run all unit tests (24 tests) and build debug APK
gradle testDebugUnitTest assembleDebug

# Build release APK (sideload-ready, non-debuggable)
gradle testDebugUnitTest assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

---

## 📋 Release Highlights

| Version | Highlights |
| :---: | :--- |
| **[`v2.0.0`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v2.0.0)** | Drag-to-reorder queue, optional Biometric App Lock, Trusted & Blocked Devices, Quick File Preview + APK Safety Inspector, Floating Transfer Bubble, Batch History & CSV Export, Snow/Blur Settings, Wormhole auto-reconnect & `version.json` updater fallback |
| **[`v1.0.15`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.15)** | Upgraded Aurora Auto-Updater dialog (orbiting crest, shimmer CTA, card changelog) + interactive parallax white snow background reacting to tab switches |
| **[`v1.0.14`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.14)** | Zero-backend GitHub Releases Auto Updater with clean changelog dialog + smooth GPU motion blur between tabs & modals |
| **[`v1.0.13`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.13)** | Fixed QR scanner crash (main-thread haptics, positive `RadialGradient` guards, lifecycle safety) + real Android `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` flow |
| **[`v1.0.12`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.12)** | Completed files preview list, fixed dock tab badge, removed splash Skip, QR scan-lock animation, Wormhole disclaimer + Back guard, Terms & Privacy Policy |
| **[`v1.0.11`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.11)** | Fixed Wormhole stuck on `WAIT` by rendering `IncomingRequestSheet` above `TransferProgressOverlay` |
| **[`v1.0.10`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.10)** | Dual-broker encrypted signaling (EMQX + HiveMQ), ICE candidate buffering & full SDP embedding |
| **[`v1.0.9`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.9)** | Zero-setup Instant Wormhole (MQTT-WSS + AES-256-GCM) + live GitHub Pages Web Receiver |
| **[`v1.0.8`](https://github.com/SenseiRyuu/SenseiShare/releases/tag/v1.0.8)** | Initial Live P2P Wormhole (WebRTC DataChannel + optional Cloudflare Worker) |
| **`v1.0.0`–`v1.0.7`** | Hybrid Nearby Engine, Offline Hotspot, custom branded QR, Live Radar, APK picker, `TransferForegroundService`, 64-item thumbnail cache, History redesign |

---

## 🙏 Credits & Acknowledgments

### Creator & Maintainer
- **[SenseiRyuu](https://github.com/SenseiRyuu)** — Concept, product design, obsidian UI/UX, Android engineering, Wormhole P2P architecture, and browser receiver.

### Open-Source Libraries & Infrastructure
- **[Kotlin](https://kotlinlang.org/) & [Jetpack Compose / AndroidX](https://developer.android.com/compose)** — Core Android app framework, Material 3, CameraX, and smooth animation APIs.
- **[Stream WebRTC Android](https://github.com/GetStream/webrtc-android)** (`io.getstream:stream-webrtc-android`) — Cross-platform WebRTC engine powering encrypted Live P2P Wormhole.
- **[ZXing Core](https://github.com/zxing/zxing)** — 100% offline QR code matrix encoding and YUV camera decoding.
- **[OkHttp](https://square.github.io/okhttp/)** — TLS WebSocket transport for encrypted MQTT signaling and streaming APK updates.
- **[EMQX](https://www.emqx.io/) & [HiveMQ](https://www.hivemq.com/) Public MQTT-WSS Brokers** — Dual-redundant public relays used strictly for ephemeral E2EE handshake pairing.
- **[Inter Typeface](https://rsms.me/inter/)** by Rasmus Andersson — Clean, legible UI typography bundled locally in the app.
- **[GitHub Releases & Pages](https://pages.github.com/)** — Hosts versioned APK releases and the zero-backend Wormhole Web Receiver.
- **[Cloudflare Workers & D1](https://developers.cloudflare.com/workers/)** — Supported for optional self-hosted signaling/TURN setups via [`remote-worker/`](remote-worker/README.md).

---

## ⚠️ Important Notes

- **Sideload Signing:** APKs attached under `releases/` are currently signed with a consistent development certificate (`SHA-256: 7db23f2e…bab8`) so every new version (`v1.0.3` → `v1.0.15`) upgrades cleanly in place without uninstalling.
- **Security Model:**
  - **Wormhole Mode** uses **AES-256-GCM** encrypted signaling and **encrypted WebRTC (DTLS/SCTP)** end-to-end.
  - **Wi-Fi LAN & Hotspot Modes** run over plain local HTTP inside your private Wi-Fi/hotspot network (with single-pass **CRC32** integrity verification, not TLS).
- **Rate Limits:** The built-in Auto Updater calls GitHub's public `/releases/latest` endpoint directly from each device; no proxy or tracking server is involved.

<div align="center">

<br />

**Built with precision in Obsidian & Titanium.**

*If Sensei Share helped you move files fast, drop a ⭐ on the repo!*

</div>
