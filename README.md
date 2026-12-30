# RC Player

Native Android video player built with **Kotlin**, **Jetpack Compose**, **AndroidX Media3 (`ExoPlayer` + `media3-effect`)**, and **SMBJ**.

## Features

- **Focused Player UI (Portrait & Fullscreen Landscape):** Zero greetings or filler copy across Home, Library (SMB), Recent, and Settings. Immersive edge-to-edge fullscreen landscape playback with auto-hiding HUD, screen lock, orientation mode setting (`Auto` / `Portrait` / `Landscape`), timeline scrub previews, and slide-in playlist drawer.
- **5 Dark Themes:** `Pulse`, `Aurora`, `Ember`, `OLED` (`#000000`), and `Glacier`.
- **Local & SMB2/3 Network Playback:** Play local videos via MediaStore/SAF picker and stream directly from SMB2/3 shares via a custom seekable Media3 `SmbDataSource`, encrypted saved share profiles, bounded 4 MB next-video prefetch cache, and actionable reconnect/retry handling.
- **Device-Aware HDR:** Queries real `Display.HdrCapabilities` + `MediaCodecList` profiles (`HDR10`, `HDR10+`, `HLG`, `Dolby Vision`) and toggles `COLOR_MODE_HDR` only when hardware supports it; falls back honestly to `SDR ONLY` on SDR displays.
- **On-Demand Real-Time GPU AI Super-Resolution (OpenGL ES 3.0):** Download verified open-source GLSL neural CNN models on demand in **Settings → AI Super-Resolution Models** (SHA-256 verified, zero pre-installed models, installed-only activation, live `Strength` blend slider):
  - `FSRCNNX x2 Fast (8-0-4-1)` & `FSRCNNX x2 High (16-0-4-1)` (`igv/FSRCNN-TensorFlow`, LGPL-3.0)
  - `Anime4K Upscale CNN x2 (S/M)`, `Anime4K Upscale + Denoise x2`, `Anime4K Restore CNN (M)` (`bloc97/Anime4K`, MIT)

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
