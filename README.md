# RC Player

Native Android video player built with **Kotlin**, **Jetpack Compose**, **AndroidX Media3 (`ExoPlayer` + `media3-effect`)**, **SMBJ**, **Commons Net**, and **JSch**.

## Features (`v0.6.3`)

- **4-Tab Navigation Dock (`Library | Network | Favorites | Lab`):** Lab holds Settings; Recent is a section of Library.
  - **Favorites Tab:** Dedicated home for starred local devices, pinned network folders, one-tap **Check IP** / **New Tab**, and compact **Share This Device on Wi-Fi** server.
  - **Decluttered Full-Screen Multi-Tab Network Browser:** Browser-style tab strip preserving independent folder trails, slim 1-line active host header, Material 3 `PullToRefreshBox`, and `ModalBottomSheet` **Scan Wi-Fi** discovery.
- **Streaming Links & Playlists:** Open Link plays direct video URLs, HLS `.m3u8` streams (Media3 HLS), and `.m3u` playlists of same-server video links, queued in file order.
- **Smart LAN Discovery + Dynamic IP Auto-Merge + Multi-IP Failover:**
  - Resolves real device names via **NetBIOS (`UDP 137` NBSTAT)**, **SMB2 `ServerGuid`**, **Android 14+ `NsdManager.registerServiceInfoCallback`**, **UPnP/DLNA `<friendlyName>` & `<UDN>`**, and **RC Share `/api/info`**.
  - Stores multiple IPs (`knownHosts`) per device profile, auto-merges DHCP IP changes preserving encrypted credentials (conflict-safe), and switches to the active IP automatically.
- **MX Player / MPV / VLC / Next Player Pro Playback Engine (Media3 `1.11.2` + FFmpeg):**
  - **Background Audio `MediaSessionService`:** Foreground `mediaPlayback` service with lock-screen & notification controls.
  - **5-Band Audio Equalizer + Audio Booster (+15 dB) + Spatial Audio Detection:** Presets (`Flat`, `Cinema`, `Voice`, `Bass`, `Night DRC`), 5-band sliders, `LoudnessEnhancer`, and Android 13+ Spatializer status.
  - **Hardware first, FFmpeg behind it:** An FFmpeg 9.0.1 build ([ffmpeg/build-ffmpeg.sh](ffmpeg/build-ffmpeg.sh)) decodes what the device cannot (for example MPEG-2, VC-1, WMV, DivX 3, RealVideo, AC-3, DTS, TrueHD) and reads containers Media3 cannot (192-byte `.m2ts`/`.mts`, WMV/ASF, RealMedia, MXF). The build downloads the pinned FFmpeg source on first use and needs Git Bash on Windows.
  - **Pro Touch Gestures:** Left-side Brightness (auto-restored on exit), right-side Volume, horizontal Gesture Scrubbing with lift-to-fine precision, double-tap ±10s, hold-for-2.0× Speed Boost, and Pinch-to-Zoom (`Fit ↔ Zoom`).
  - **Subtitle Power Pack:** Text color swatches, background opacity, edge outline, vertical offset, external `.srt`/`.vtt`/`.ass` picker, and opt-in online subtitle search & gzip download client.
  - **Sleep Timer, Repeat Mode, A-B Loop, Picture-in-Picture (`PiP`), and Media Stats (`i`).**
- **Library Folder Tree View, Watched Badges & Next-Episode Auto-Detect:**
  - `Folders` / `List` toggle on Library, bottom watch-progress bars, green `✓` watched checkmarks, and automatic `S01E01 → S01E02` sequential episode queuing.
- **6 Themes (Including Android 12+ Material You Dynamic) × 10 Layout Styles + Android TV D-Pad Support:**
  - Live interactive preview before applying (`Glassmorphism`, `Liquid Glass`, `Material 3`, `One UI`, `HyperOS`, `Cupertino`, `AMOLED Minimal`, `Cyber HUD`, `Cinema`, `Neumorphism` × `Pulse`, `Aurora`, `Ember`, `OLED`, `Glacier`, `Dynamic`), Leanback TV banner + D-Pad focus rings, Predictive Back, and Dynamic Launcher Shortcuts.
- **All-in-One UI Style & Theme Studio (Live Interactive Preview Before Applying):**
  - 10 distinct layout styles — **Glassmorphism**, **Liquid Glass**, **Material 3**, **One UI**, **HyperOS**, **Cupertino**, **AMOLED Minimal**, **Cyber HUD**, **Cinema**, and **Neumorphism** — paired with 6 color themes (**Pulse**, **Aurora**, **Ember**, **OLED**, **Glacier**, **Dynamic**).
  - Preview any Style + Theme combination live inside Settings before tapping **Apply Style**.
  - Futuristic hexagonal prism **RC Player** brand logo & adaptive Android launcher icon.
- **Permanent Always On / Always Off Locks (Zero-Lag Track Switching):**
  - The chosen **HDR output mode** is saved, and the **AI Enhancement Master Switch** can be locked **Always On** or **Always Off**, across Next, Previous, Playlist, and Folder transitions.
- **Adaptive Screen Ratios & Multi-Form-Factor Support:**
  - 5 player aspect/resize modes (`Fit`, `Fill`, `Zoom`, `21:9`, `Stretch`), display-cutout short-edges fullscreen (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`), portrait & immersive landscape player, and responsive grid/rail/side-by-side layouts tuned for **Galaxy S26 Ultra**, **Nothing Phone (2)**, **Galaxy Z Fold / Flip**, **Xiaomi Pad 7 / Pad 8**, **Redmi Pad**, **Realme Pad**, **Lenovo Tab**, **OnePlus Pad Go**, and **Galaxy Tab**.
- **Android AI Enhancement:** Download hash-verified models on demand in **Settings → AI Enhancement Models**.
  - Anime4K, FSRCNNX, FSRCNN-s, and NNEDI3 NNS16 GLSL shaders use the OpenGL ES 3.0 SDR playback path. Anime4K includes the 5-pass x2 denoise/upscale S shader and 8-pass soft-restoration M shader; the latter falls back to decoded video for 4K sources over the intermediate-memory limit. NNEDI3 uses its official four-pass 48 KiB shader; FSRCNN-s uses the official nine-pass 58 KiB shader. The FSRCNN-HQ 33-pass shader is withheld until mobile playback performance is validated.
  - Real-ESRGAN AnimeVideo-v3 x2/x3/x4 and Real-CUGAN Conservative x2/x3/x4 use genuine NCNN `.param` + `.bin` weights with the pinned Android Vulkan runtime and CPU fallback. Higher scales are experimental and capped at 3840×2160 output.
  - NCNN inference runs asynchronously with one frame in flight. If a result misses the playback cadence, an installed real-time shader (FSRCNNX Fast, FSRCNN-s, NNEDI3 or Anime4K S) takes over and the badge reads `AI · LIVE`; with none installed, AI pauses and decoded video continues. A GLSL shader too heavy to hold the video's frame rate is handed over the same way. Above 1x, GLSL shaders keep running and skip any frame they cannot finish in time; NCNN models pause until normal speed. Seek and item changes reset the inference state. Neural inference is SDR-only and is not described as real-time. GPU readback can still cause brief stalls.
  - The model picker groups variants into searchable, collapsible families. In portrait playback, a tap reveals the seek timeline and transport controls over the video; they auto-hide during playback.
  - See [the full model compatibility audit](docs/ai-model-compatibility.md) for why ArtCNN, CuNNy, RAVU, other Real-ESRGAN checkpoint formats, temporal restorers, and frame-interpolation models are not exposed as playable models.
- **Device-Aware HDR:** Queries real `Display.HdrCapabilities` + `MediaCodecList` profiles (`HDR10`, `HDR10+`, `HLG`, `Dolby Vision`) and toggles `COLOR_MODE_HDR` only when hardware supports it; falls back honestly to `SDR ONLY` on SDR displays.
- **Zero Greetings or Filler Copy:** Clean, purpose-built media controls across Library, Network, Favorites, Lab, and Player.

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

## Credits

Optional movie and TV artwork and details come from [TMDB](https://www.themoviedb.org/), using your own TMDB API key. This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB. The same notice and the TMDB logo are in the app under Settings.

## Licence

RC Player is licensed under the [GNU General Public License v3.0](LICENSE). It bundles third-party
software under its own licences; see [the notices](app/src/main/assets/THIRD_PARTY_NOTICES.txt) and
[the licence texts](app/src/main/assets/licenses). The same texts are in the app under Settings.
