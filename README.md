# RC Player

Native Android video player built with **Kotlin**, **Jetpack Compose**, **AndroidX Media3 (`ExoPlayer` + `media3-effect`)**, **SMBJ**, **Commons Net**, and **JSch**.

## Features (`v0.3.0`)

- **Smart LAN Discovery with Real Device Names & Hardware Fingerprints:**
  - Resolves real computer/device names via **NetBIOS (`UDP 137` NBSTAT)** (workstation name + workgroup + MAC address), **SMB2 `ServerGuid`**, **mDNS/NSD**, **UPnP/DLNA `<friendlyName>` & `<UDN>`**, and **RC Share `/api/info`**.
  - Discovered cards show the human-readable **Device Name**, device type (`Windows / Samba PC`, `DLNA Media Server`, `RC Player Device`, etc.), and `IP:port` instead of bare IPs.
- **Browser-Style Multi-Tab Network Hub:**
  - Open multiple network hosts (or multiple folders on the same host) simultaneously in **tabs** inside the Network screen.
  - Switch between tabs instantaneously while keeping every tab's exact folder location, breadcrumb trail, cached listing, and filter intact.
- **Dynamic IP Tracking, Same-Device Auto-Merge & Multi-IP Failover:**
  - Store multiple IPs (`knownHosts`) under a single device profile with one set of encrypted credentials and shared folder cache.
  - When DHCP reassigns a PC/laptop's IP (or it switches between Wi-Fi and Ethernet), RC Player recognizes the same hardware/protocol identity (`MAC`, `SMB2 ServerGuid`, `UPnP UDN`, `RC deviceId`), **auto-merges** the new IP with saved credentials preserved (never colliding on conflicting identities), and automatically probes & switches to whichever IP is currently active (`Check IP` + automatic failover).
- **All Local Network Protocols + Persistent Directory Cache + Wi-Fi Share Server:**
  - Connect to **SMB2/3, DLNA/UPnP, WebDAV, FTP, SFTP, HTTP Share, and RC Share** hosts across PCs, laptops, NAS drives, and phones on the same Wi-Fi network.
  - **Persistent Directory Cache:** Browse saved network hosts and folders instantaneously without reloading until you tap **Refresh**.
  - **Share This Device on Wi-Fi:** Built-in HTTP/1.1 `Range` 206 media server (`/api/videos`, `/api/info`, `/video/{idx}`) so other devices on your Wi-Fi can browse and stream this device's videos live.
- **All-in-One UI Style & Theme Studio (Live Interactive Preview Before Applying):**
  - 5 distinct layout styles — **Glassmorphism**, **AMOLED Dark** (`#000000`), **Cyber HUD**, **Cinema Theater**, and **Minimal Clean** — paired with 5 color themes (**Pulse**, **Aurora**, **Ember**, **OLED**, **Glacier**).
  - Preview any Style + Theme combination live inside Settings before tapping **Apply Style**.
  - Futuristic hexagonal prism **RC Player** brand logo & adaptive Android launcher icon.
- **Permanent Always On / Always Off Locks (Zero-Lag Track Switching):**
  - Lock **SDR / HDR Output Mode** and **AI Enhancement Master Switch** to **Always On** or **Always Off** across Next, Previous, Playlist, and Folder transitions without pipeline rebuilds.
- **Adaptive Screen Ratios & Multi-Form-Factor Support:**
  - 5 player aspect/resize modes (`Fit`, `Fill`, `Zoom`, `21:9`, `Stretch`), display-cutout short-edges fullscreen (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`), portrait & immersive landscape player, and responsive grid/rail/side-by-side layouts tuned for **Galaxy S26 Ultra**, **Nothing Phone (2)**, **Galaxy Z Fold / Flip**, **Xiaomi Pad 7 / Pad 8**, **Redmi Pad**, **Realme Pad**, **Lenovo Tab**, **OnePlus Pad Go**, and **Galaxy Tab**.
- **On-Demand Real-Time GPU AI Super-Resolution (OpenGL ES 3.0):** Download verified open-source GLSL neural CNN models on demand in **Settings → AI Super-Resolution Models** (SHA-256 verified, zero pre-installed models, installed-only activation, live `Strength` blend slider):
  - `FSRCNNX x2 Fast (8-0-4-1)` & `FSRCNNX x2 High (16-0-4-1)` (`igv/FSRCNN-TensorFlow`, LGPL-3.0)
  - `Anime4K Upscale CNN x2 (S/M)`, `Anime4K Upscale + Denoise x2`, `Anime4K Restore CNN (M)` (`bloc97/Anime4K`, MIT)
- **Device-Aware HDR:** Queries real `Display.HdrCapabilities` + `MediaCodecList` profiles (`HDR10`, `HDR10+`, `HLG`, `Dolby Vision`) and toggles `COLOR_MODE_HDR` only when hardware supports it; falls back honestly to `SDR ONLY` on SDR displays.
- **Zero Greetings or Filler Copy:** Clean, purpose-built media controls across Home, Network, Recent, Settings, and Player.

## Download

Grab the signed Android APK from [GitHub Releases](https://github.com/rishabh4496/rc-player/releases).

## Building Locally

Requires JDK 17 and Android SDK (`compileSdk 36`, `minSdk 26`).

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

For a signed release build, provide a local `keystore.properties` (gitignored) or `RC_KEYSTORE_PATH`, `RC_KEYSTORE_PASSWORD`, `RC_KEY_ALIAS`, `RC_KEY_PASSWORD` environment variables and run:

```bash
./gradlew :app:assembleRelease
```
