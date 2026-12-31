# Sensei Share

Offline-first Android file sharing app built with **Kotlin + Jetpack Compose + Material 3** in a minimalist dark obsidian theme.

## Features
- **Hybrid Nearby Engine**
  - Same Wi-Fi / LAN auto-discovery via `NsdManager` (`_senseishare._tcp.`) + UDP broadcast beacons with instant unicast ACK and peer deduplication
  - Embedded HTTP/1.1 server with 512 KB TCP buffers, `WakeLock` + low-latency `WifiLock`
  - **HTTP Range (206)** resume with automatic retry backoff (up to 3 attempts)
  - **One-Tap Streaming ZIP** browser portal (`/download-all.zip` using `Deflater.NO_COMPRESSION`)
  - **Single-Pass CRC32 Integrity Verification** on direct push and pull transfers
  - **Offline Hotspot Mode** via Android `LocalOnlyHotspot` (no router or mobile data required) + Wi-Fi Join QR
- **Built-in CameraX + ZXing QR Scanner** (100% offline, with torch toggle and manual IP/URL fallback)
- **Clean 5-second Obsidian Splash Screen** with smooth fade-and-rise transition
- **Android Share Sheet Support** (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`)
- **Persistent Transfer History** with tap-to-open

## Tech Stack
- Kotlin `2.0.21`, Jetpack Compose (BOM `2024.10.01`), Material 3
- CameraX `1.4.0`, ZXing Core `3.5.3`
- Min SDK `26` (Android 8.0), Target/Compile SDK `35` (Android 15)

## Build
```bash
gradle testDebugUnitTest assembleDebug
```

> **Note:** The release APK attached to GitHub Releases is a debug-signed build for direct sideloading (`Install unknown apps`). Transfers run over plain local HTTP on your private Wi-Fi/hotspot (verified with CRC32, not TLS yet).
