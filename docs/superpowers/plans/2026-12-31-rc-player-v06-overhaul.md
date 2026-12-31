# RC Player v0.6.0 Overhaul — Implementation Plan

**Goal:** Fix all five critical regressions (AI quality invisibility, missing/broken Gesture Mode, Compose/library/player lag, SMB buffering & speed loss, dated/buggy UI), ship True-Black OLED Cinema UI with 4-tab adaptive navigation, live Split/Side-by-Side/Scroll/Quad comparison with AMD FidelityFX CAS, Coil 3 + R8 release turbo, upgraded Stats-for-Nerds, and MKV chapter navigation.

**Architecture:** Freeze shared models, contracts, and dependencies first (Step 0), then execute six strictly disjoint parallel implementation tracks across Codex (`gpt-6-luna` xhigh) and Antigravity (`gemini-4-neon` / `gemini-helium` high), followed by a clean integration, unit + EGL pixel-diff + emulator visual verification pass.

**Tech Stack:** Kotlin 2.2.0, Jetpack Compose BOM 2025.06.01, Media3 1.11.2 + Jellyfin FFmpeg 1.9.0+1, OpenGL ES 3.0 + AMD FidelityFX CAS, NCNN Vulkan, SMBJ 0.14.0, Coil 3.7.0, R8 minification.

## Global Constraints
- Preserve all persisted `RcThemeId` / `RcUiStyle` enum names and DataStore keys.
- Preserve `SurfaceView` HDR output path; never break HDR passthrough or SDR→HLG remaster.
- Every interactive control must meet `>= 48.dp` touch target, `>= 4.5:1` text contrast, and `>= 3.0:1` interactive border contrast.
- All numeric timers/bitrates/counters use `fontFeatureSettings = "tnum"`.
- Zero regressions across existing 280+ unit tests; release APK must build cleanly with R8 enabled.

## Parallel Implementation Tracks (Zero File Overlap)
1. **Track 1 — AI Pipeline + AMD CAS + Split/Side-by-Side/Scroll/Quad GLES Compositor + Pixel-Diff Tests**
   - Files: `player/ai/*`, `player/VideoEffectPolicy.kt`, `test/.../player/ai/*`, `androidTest/.../player/ai/AiEnhancementMetricsTest.kt`
2. **Track 2 — Async SMB Ring Buffer + Speed Persistence + Expanded Prefetch + Media3 Engine & MKV Chapters**
   - Files: `data/smb/*`, `player/RcPlaybackEngine.kt`, `player/AudioEffectsController.kt`, `test/.../data/smb/*`, `test/.../player/*`
3. **Track 3 — MX-Grade Unified Gesture Engine + Settings + Zero-Jank ViewModels + Coil 3 App Setup**
   - Files: `ui/player/PlayerGestureOverlay.kt`, `ui/player/PlayerGestureMath.kt`, `data/settings/SettingsStoreImpl.kt`, `ui/player/PlayerViewModel.kt`, `ui/library/LibraryViewModel.kt`, `ui/lab/PictureLabViewModel.kt`, `di/AppContainer.kt`, `RcPlayerApplication.kt`, related tests
4. **Track 4 — True-Black OLED Cinema Theme, Typography, Shared Chrome, Coil 3 Posters & 4-Tab Saveable Nav**
   - Files: `ui/theme/*`, `ui/components/RcComponents.kt`, `ui/components/poster/PosterComponents.kt`, `ui/navigation/RcNavHost.kt`, `test/.../ui/theme/RcThemeTokensTest.kt`
5. **Track 5 — Modern UI Revamp: Library (Hero + Integrated Recent), Network Hub (2-row chrome), Favorites & Virtualized Picture Lab + Gesture Settings**
   - Files: `ui/library/LibraryScreen.kt`, `ui/network/NetworkHubScreen.kt`, `ui/network/FavoritesScreen.kt`, `ui/smb/SmbBrowserScreen.kt`, `ui/lab/PictureLabScreen.kt`, `ui/lab/AiModelGroups.kt`
6. **Track 6 — Modern OLED Player HUD, Isolated 60fps Timeline, Comparison Strip (Split/Side-by-Side/Scroll/Quad), 5-Tab Slide-Over Inspector & Chapters/Stats**
   - Files: `ui/player/PlayerScreen.kt`, `ui/player/PlayerInbuiltPanels.kt`, `ui/components/cinema/CinemaSeekBar.kt`, `ui/components/toolbar/FloatingPlayerToolbar.kt`
