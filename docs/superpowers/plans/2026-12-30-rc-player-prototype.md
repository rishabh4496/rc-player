# RC Player Prototype Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build and verify a working native Android debug APK (`com.rcplayer.app`) for RC Player featuring a zero-fluff futuristic multi-theme Jetpack Compose UI (5 themes: Pulse, Aurora, Ember, True OLED, Glacier), full portrait & immersive fullscreen landscape support, real local & SMB2/3 video playback via Media3 with bounded 4 MB next-item prefetch, library/queue + timeline scrub preview thumbnails, device-aware HDR capability modes, and a clearly labeled prototype-only AI Enhancement UI.

**Architecture:** Single Android `:app` module using Kotlin, Jetpack Compose Material 3 with custom design tokens, and AndroidX Media3 (`ExoPlayer`). A custom `SmbDataSource` bridges `smbj` SMB2/3 reads (with bounded next-item prefetch cache) into Media3 alongside `DefaultDataSource` for local SAF/MediaStore videos. Device HDR capabilities are queried at runtime from `Display.HdrCapabilities` and `MediaCodecList`; AI enhancement controls are isolated in a pure UI state module with zero inference or model downloads.

**Tech Stack:** Kotlin 2.2.0, Android Gradle Plugin 8.13.0, Gradle 8.13, JDK 17, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, Jetpack Compose BOM `2026.11.01`, AndroidX Media3 `1.11.2`, SMBJ `0.15.0` (+ BouncyCastle `bcprov-jdk18on` for Android SMB3 crypto), Kotlin Coroutines & Flow, DataStore Preferences, JUnit 5 / JUnit 4 + Coroutines Test.

**Spec:** [2026-12-30-rc-player-design.md](file:///F:/rc%20player/docs/superpowers/specs/2026-12-30-rc-player-design.md) and approved visual study v2 [2026-12-30-rc-player-visual-study-v2.html](file:///F:/rc%20player/docs/superpowers/mockups/2026-12-30-rc-player-visual-study-v2.html).

## Global Constraints

- Android-only greenfield project rooted at `F:\rc player` with package `com.rcplayer.app`.
- All `androidx.media3` artifacts must share the exact version `1.11.2`.
- All SMB I/O must run off the main thread (`Dispatchers.IO`) and never throw `NetworkOnMainThreadException`.
- HDR modes must reflect real `Display` + `MediaCodecList` capabilities; never claim HDR is active or supported when hardware/display reports otherwise.
- AI enhancement controls must be visibly labeled `NOT ACTIVE` / `UI ONLY` / `Prototype UI controls only`; no fake processing progress, no inference engine, and no model downloads.
- **Zero-fluff player copy:** Never show greetings ("Good morning", "Good evening"), lifestyle taglines, or filler descriptions on Home, Library, Recent, Player, or Settings screens.
- **Portrait & Fullscreen Landscape:** Both portrait and immersive fullscreen landscape modes must work seamlessly (edge-to-edge hidden system bars in landscape player, auto-hiding translucent HUD, orientation toggle & screen-lock, side playlist queue drawer, and responsive landscape grid/rail across browsing tabs).
- **5 Themes:** **Pulse** (`#5AE2D1` on `#080F19`), **Aurora** (`#A99AFF` on `#0E0D1D`), **Ember** (`#EFB96B` on `#140F0A`), **True OLED** (`#00E5FF` on `#000000`), and **Glacier** (`#63B3FF` on `#0B131E`).
- No Android project files or subagents start until the user approves this updated visual study and plan.

## Review Focus

1. **Mid-stream SMB Wi-Fi drop or NAS stall during playback/seek:** `SmbDataSource` closes sockets cleanly without leaking or crashing, and `PlayerViewModel` surfaces an actionable network error with Retry and Skip-Next actions (pinned in Tasks 3 & 7).
2. **Invalid SMB credentials, unreachable IP, or missing share:** `SmbRepositoryImpl` fails within bounded timeout (`8s`) and maps to typed errors (`AuthFailed`, `HostUnreachable`, `ShareNotFound`) without blocking the UI thread (pinned in Task 3).
3. **HDR video opened on an SDR-only display or missing 10-bit decoder:** `HdrModeResolver` falls back cleanly to SDR, disables unavailable HDR modes, and reports honest device status (pinned in Task 5).
4. **Revoked/deleted local SAF URI or missing SMB file inside an active playlist:** `PlaylistManager` and `PlayerViewModel` report a per-item error and keep Next/Previous controls functional without crashing (pinned in Tasks 4 & 7).
5. **Large SMB folder (500+ mixed entries, spaces/Unicode in filenames, non-video files):** `SmbRepositoryImpl` filters only supported video extensions, handles spaces/special characters safely, and `ThumbnailCacheManager` enforces bounded memory/disk limits so scrolling never OOMs (pinned in Tasks 3 & 4).

## Confirmed Prototype Additions (Approved by User)

- **[Approved A] Bounded SMB Next-Item Prefetch Buffer (`SmbPrefetchCache`):** Pre-buffers up to 4 MB of the opening bytes of the next queued SMB video to cut Next-button start latency.
- **[Approved B] Timeline Scrub Preview Strip:** In addition to library & queue thumbnails, generate on-demand frame previews above the player scrub bar while dragging (local files via `MediaMetadataRetriever`; SMB files fallback cleanly to timecode + cached poster if frame seek is slow).
- **[Approved C] Saved SMB Share Profiles & Continue-Watching Resume Positions:** Persist configured SMB host/share entries (credentials stored via Android Keystore encryption) and last playback position per video so the approved "Continue Watching" hero card and SMB share card work across app restarts.
- **[Approved D] Local API 36 Emulator AVD + Automated Local SMB Test Verification:** Create a local Android API 36 AVD (from the already-installed `android-36;google_apis;x86_64` image) and verify real playback + SMB streaming via T3 `device_open` and `device_screenshot`.

## Skill & Parallel Subagent Assignment (Approved 9-Agent Cohort)

| Wave | Task(s) | Assigned Agent / Provider | Skills Used |
| --- | --- | --- | --- |
| Wave 0 | Task 1 (Scaffold & Contracts) | Coordinator (direct) | `investigate-first`, `writing-plans` |
| Wave 1 | Task 2 (Theme System & Settings) | Codex #1 (`codex` / `rish.royal`) | `design-system`, `ui-ux-pro-max`, `test-driven-development` |
| Wave 1 | Task 3 (SMB Client & `SmbDataSource`) | Codex #2 (`codex` / `rish.royal`) | `investigate-first`, `test-driven-development` |
| Wave 1 | Task 4 (Local Library, Playlist & Previews) | Codex #3 (`codex` / `rish.royal`) | `test-driven-development` |
| Wave 1 | Task 5 (Media3 Engine & HDR Controller) | Codex #4 (`codex_2` / `crishabh491`) | `investigate-first`, `test-driven-development` |
| Wave 1 | Task 6 (Library & SMB Browser UI) | Codex #5 (`codex_2` / `crishabh491`) | `ui-ux-pro-max`, `design-system`, `test-driven-development` |
| Wave 1 | Task 7 (Player & Picture Lab UI) | Codex #6 (`codex_2` / `crishabh491`) | `ui-ux-pro-max`, `design-system`, `test-driven-development` |
| Wave 1.5 | Spec & Edge-Case Review (Tasks 3, 4, 5) | Antigravity #1 (`antigravity_antigravity_premlata`) | `systematic-debugging`, `verification-before-completion` |
| Wave 1.5 | UI Visual Parity Review (Tasks 2, 6, 7) | Antigravity #2 (`antigravity` / `rish.royal`) | `ui-ux-pro-max`, `design-system` |
| Wave 1.5 | Copy, Label & Manifest Compliance Audit | Claude Haiku 5.5 (`claudeAgent`) | `verification-before-completion` |
| Wave 2–3 | Tasks 8–9 (Integration, APK Build & Device QA) | Coordinator + `subagent-driven-development` | `systematic-debugging`, `verification-before-completion` |

---

## File Structure Map

```text
F:\rc player\
├── settings.gradle.kts, build.gradle.kts, gradle.properties, local.properties
├── gradle/libs.versions.toml, gradle/wrapper/
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/ (themes, strings, launcher icon, network_security_config)
        │   └── java/com/rcplayer/app/
        │       ├── RcPlayerApplication.kt
        │       ├── MainActivity.kt
        │       ├── di/AppContainer.kt
        │       ├── core/
        │       │   ├── model/ (MediaSourceModels.kt, HdrModels.kt, AiModels.kt, ThemeModels.kt)
        │       │   └── contracts/ (SmbRepository.kt, MediaLibraryRepository.kt, ThumbnailProvider.kt, HdrCapabilityChecker.kt, PlaybackEngine.kt, SettingsStore.kt)
        │       ├── data/
        │       │   ├── settings/SettingsStoreImpl.kt
        │       │   ├── smb/ (SmbClientAdapter.kt, SmbRepositoryImpl.kt, SmbDataSource.kt, SmbPrefetchCache.kt)
        │       │   ├── library/ (LocalLibraryRepositoryImpl.kt, PlaylistManager.kt)
        │       │   └── preview/ThumbnailCacheManager.kt
        │       ├── player/ (AndroidHdrCapabilityChecker.kt, HdrModeResolver.kt, RcPlaybackEngine.kt)
        │       └── ui/
        │           ├── theme/ (RcThemeTokens.kt, RcTheme.kt)
        │           ├── components/RcComponents.kt
        │           ├── navigation/RcNavHost.kt
        │           ├── library/ (LibraryViewModel.kt, LibraryScreen.kt)
        │           ├── smb/ (SmbBrowserViewModel.kt, SmbBrowserScreen.kt)
        │           ├── player/ (PlayerViewModel.kt, PlayerScreen.kt)
        │           └── lab/ (PictureLabViewModel.kt, PictureLabScreen.kt)
        └── test/java/com/rcplayer/app/... (unit tests per subsystem)
```

---

### Task 1: Android Project Scaffold, Git Init & Shared Contracts

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `local.properties`, `gradle/libs.versions.toml`, `gradle/wrapper/*`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`
- Create: `app/src/main/java/com/rcplayer/app/RcPlayerApplication.kt`, `app/src/main/java/com/rcplayer/app/MainActivity.kt`
- Create: `app/src/main/java/com/rcplayer/app/core/model/MediaSourceModels.kt`
- Create: `app/src/main/java/com/rcplayer/app/core/model/HdrModels.kt`
- Create: `app/src/main/java/com/rcplayer/app/core/model/AiModels.kt`
- Create: `app/src/main/java/com/rcplayer/app/core/model/ThemeModels.kt`
- Create: `app/src/main/java/com/rcplayer/app/core/contracts/Contracts.kt`
- Test: `app/src/test/java/com/rcplayer/app/core/model/CoreContractsSmokeTest.kt`

**Interfaces:**
- Consumes: none.
- Produces:
  - `enum class MediaSourceType { LOCAL, SMB }`
  - `data class VideoItem(val id: String, val title: String, val uri: String, val sourceType: MediaSourceType, val durationMs: Long, val sizeBytes: Long, val resolutionLabel: String?, val isHdrCandidate: Boolean, val folderPath: String?, val smbShareId: String?)`
  - `data class SmbShareConfig(val id: String, val displayName: String, val host: String, val shareName: String, val username: String, val password: String, val domain: String = "")`
  - `sealed interface SmbError { object AuthFailed; object HostUnreachable; object ShareNotFound; data class Disconnected(val detail: String); data class Unknown(val detail: String) }`
  - `data class SmbEntry(val name: String, val fullPath: String, val isDirectory: Boolean, val sizeBytes: Long, val itemCountHint: Int? = null)`
  - `data class PlaybackQueue(val items: List<VideoItem>, val currentIndex: Int)`
  - `enum class ResizeMode { FIT, FILL, ZOOM }`
  - `data class TrackOption(val groupIndex: Int, val trackIndex: Int, val label: String, val language: String?, val selected: Boolean)`
  - `data class PlaybackState(val currentItem: VideoItem?, val isPlaying: Boolean, val isBuffering: Boolean, val positionMs: Long, val durationMs: Long, val speed: Float, val resizeMode: ResizeMode, val audioTracks: List<TrackOption>, val subtitleTracks: List<TrackOption>, val hdrUiState: HdrUiState, val errorMessage: String?)`
  - `enum class HdrFormat { SDR, HDR10, HDR10_PLUS, HLG, DOLBY_VISION }`
  - `enum class HdrModePreference { AUTO, HDR_PASSTHROUGH, SDR_TONE_MAP }`
  - `data class DeviceHdrCapabilities(val displaySupportedFormats: Set<HdrFormat>, val decoderSupportedFormats: Set<HdrFormat>, val maxLuminanceNits: Float?)`
  - `data class HdrUiState(val activeFormat: HdrFormat, val selectedPreference: HdrModePreference, val availablePreferences: List<HdrModePreference>, val statusBadge: String, val deviceSupportsHdr: Boolean)`
  - `enum class AiModelPreset(val id: String, val displayName: String, val subtitle: String) { MOBILE_DETAIL(...), LOW_LIGHT_RESTORE(...), MOTION_SMOOTH(...) }`
  - `data class AiEnhancementUiState(val selectedPreset: AiModelPreset, val strengthPercent: Int, val isProcessingActive: Boolean = false, val badgeText: String = "NOT ACTIVE", val itemBadgeText: String = "UI ONLY")`
  - `enum class RcThemeId { PULSE, AURORA, EMBER, OLED_BLACK, GLACIER }`
  - `enum class OrientationPreference { AUTO, PORTRAIT, LANDSCAPE }`
  - `data class PlayerSettings(val themeId: RcThemeId = RcThemeId.PULSE, val orientationPreference: OrientationPreference = OrientationPreference.AUTO, val defaultHdrPreference: HdrModePreference = HdrModePreference.AUTO, val smbPrefetchEnabled: Boolean = true, val scrubPreviewEnabled: Boolean = true)`
  - Interfaces in `Contracts.kt`: `SmbRepository`, `MediaLibraryRepository`, `ThumbnailProvider`, `HdrCapabilityChecker`, `PlaybackEngine`, `SettingsStore`.

- [ ] **Step 1: Initialize Git repository and Gradle project scaffold**
  Initialize git in `F:\rc player`, add `.gitignore` (ignoring `local.properties`, `.gradle/`, `build/`, `*.iml`), create `local.properties` pointing to `C:\\Users\\rishr\\AppData\\Local\\Android\\Sdk`, and create Gradle 8.13 wrapper + version catalog (`libs.versions.toml`) pinning AGP `8.13.0`, Kotlin `2.2.0`, Compose BOM `2026.11.01`, Media3 `1.11.2`, SMBJ `0.15.0`, BouncyCastle `1.80`, DataStore `1.1.7`, and test dependencies.

- [ ] **Step 2: Write the failing contract smoke test**
  Create `CoreContractsSmokeTest.kt` verifying default `AiEnhancementUiState` enforces `isProcessingActive == false`, `badgeText == "NOT ACTIVE"`, `itemBadgeText == "UI ONLY"`, and `RcThemeId.entries` contains `PULSE`, `AURORA`, `EMBER`.

- [ ] **Step 3: Run test to verify it fails**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.core.model.CoreContractsSmokeTest"`
  Expected: FAIL with unresolved symbols for `AiEnhancementUiState` and `RcThemeId`.

- [ ] **Step 4: Implement core models, interfaces, `RcPlayerApplication`, and minimal `MainActivity`**
  Create all files under `core/model/` and `core/contracts/Contracts.kt`, plus `AndroidManifest.xml` (permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_VIDEO`, `READ_EXTERNAL_STORAGE` maxSdk 32) and BouncyCastle provider initialization in `RcPlayerApplication.onCreate()`.

- [ ] **Step 5: Verify unit test and debug APK build pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`
  Expected: BUILD SUCCESSFUL, `CoreContractsSmokeTest` PASS, `app/build/outputs/apk/debug/app-debug.apk` created.

- [ ] **Step 6: Commit**
  Commit scaffold, design docs, and shared contracts on `main`.

---

### Task 2: Design System, Multi-Theme Engine & Settings Store

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/ui/theme/RcThemeTokens.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/theme/RcTheme.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/components/RcComponents.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/settings/SettingsStoreImpl.kt`
- Test: `app/src/test/java/com/rcplayer/app/ui/theme/RcThemeTokensTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/data/settings/SettingsStoreImplTest.kt`

**Interfaces:**
- Consumes: `RcThemeId`, `SmbShareConfig`, `HdrModePreference`, `SettingsStore` from Task 1.
- Produces:
  - `data class RcPalette(val id: RcThemeId, val label: String, val canvasStart: Color, val canvasEnd: Color, val card: Color, val cardElevated: Color, val border: Color, val accent: Color, val onAccent: Color, val secondaryAccent: Color, val textPrimary: Color, val textMuted: Color, val success: Color, val warning: Color, val error: Color)`
  - `fun paletteFor(themeId: RcThemeId): RcPalette`
  - `@Composable fun RcPlayerTheme(themeId: RcThemeId, content: @Composable () -> Unit)`
  - `object RcTheme { val palette: RcPalette @Composable get() }`
  - Reusable Compose components in `RcComponents.kt`: `RcTopBar`, `RcPillBadge`, `RcBottomNavBar`, `RcSectionHeader`, `RcGlassCard`, `RcThumbnailFrame`.
  - `class SettingsStoreImpl(context: Context)` implementing `SettingsStore` (persists `RcThemeId`, `HdrModePreference`, resume positions map, and saved `SmbShareConfig` list with encrypted credentials when Proposed C is approved).

- [ ] **Step 1: Write failing theme and settings tests**
  - `RcThemeTokensTest`: assert all 5 themes (`PULSE`, `AURORA`, `EMBER`, `OLED_BLACK`, `GLACIER`) map to exact accent/canvas colors (`OLED_BLACK.canvasStart == Color.Black`), all themes share dark canvas luminance `< 0.1f`, and `onAccent` contrast ratio against `accent` is `>= 4.5f`.
  - `SettingsStoreImplTest`: assert default `PlayerSettings` (`PULSE`, `OrientationPreference.AUTO`, `smbPrefetchEnabled == true`, `scrubPreviewEnabled == true`), `setTheme(OLED_BLACK)` and `setOrientationPreference(LANDSCAPE)` emit updated flows, `saveResumePosition(id, 42_000L)` round-trips, and saving/deleting an `SmbShareConfig` updates `savedSharesFlow`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.theme.*" --tests "com.rcplayer.app.data.settings.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement `RcThemeTokens.kt`, `RcTheme.kt`, `RcComponents.kt`, and `SettingsStoreImpl.kt`**
  Match exact colors, corner radii (`16.dp` cards, `10.dp` buttons, `6.dp` badges), monospace eyebrow/pill typography, and spacing from the approved visual study.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.theme.*" --tests "com.rcplayer.app.data.settings.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit theme engine, shared UI primitives, and settings store.

---

### Task 3: SMB Client, Browser Repository, Media3 `SmbDataSource` & Prefetch Cache

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/data/smb/SmbClientAdapter.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/smb/SmbRepositoryImpl.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/smb/SmbDataSource.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/smb/SmbPrefetchCache.kt` *(gated by Proposed A)*
- Test: `app/src/test/java/com/rcplayer/app/data/smb/SmbRepositoryImplTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/data/smb/SmbDataSourceTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/data/smb/SmbPrefetchCacheTest.kt`

**Interfaces:**
- Consumes: `SmbShareConfig`, `SmbEntry`, `SmbError`, `VideoItem`, `SmbRepository` from Task 1.
- Produces:
  - `interface SmbFileHandle : Closeable { val length: Long; fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int }`
  - `interface SmbClientAdapter { suspend fun testConnection(config: SmbShareConfig): Result<Unit>; suspend fun listDirectory(config: SmbShareConfig, relativePath: String): Result<List<SmbEntry>>; fun openFile(config: SmbShareConfig, relativePath: String): SmbFileHandle }`
  - `class SmbjClientAdapter(connectTimeoutMs: Long = 8_000L, readTimeoutMs: Long = 10_000L) : SmbClientAdapter`
  - `class SmbRepositoryImpl(adapter: SmbClientAdapter, ioDispatcher: CoroutineDispatcher)` implementing `SmbRepository`
  - `class SmbPrefetchCache(maxBytesPerEntry: Int = 4 * 1024 * 1024, maxTotalBytes: Int = 8 * 1024 * 1024)` with `suspend fun prefetch(uri: String, openHandle: () -> SmbFileHandle)`, `fun readCached(uri: String, offset: Long, target: ByteArray, destOffset: Int, length: Int): Int`, `fun clear()`
  - `class SmbDataSource(shareResolver: (String) -> SmbShareConfig?, adapter: SmbClientAdapter, prefetchCache: SmbPrefetchCache?) : BaseDataSource(true)` and `class SmbDataSourceFactory(...) : DataSource.Factory`
  - URI contract: `smb://<shareId>/<url-encoded-relative-path>`

- [ ] **Step 1: Write failing SMB repository, DataSource, and prefetch tests (including Review Focus #1, #2, #5)**
  - `SmbRepositoryImplTest`:
    - `filtersOnlySupportedVideoFilesAndDirectories` (500+ mixed entries including `.mkv`, `.mp4`, `.mov`, `.webm`, `.ts`, `.avi`, `.txt`, `.nfo`, `.jpg`, spaces & Unicode filenames).
    - `mapsAuthFailureHostUnreachableAndMissingShareToTypedSmbErrors` (Review Focus #2).
    - `buildsSafeSmbUriForPathsWithSpacesAndSubfolders` (Review Focus #5).
  - `SmbDataSourceTest`:
    - `readsSequentialAndRandomSeekOffsetsAccurately`.
    - `servesOpeningBytesFromPrefetchCacheBeforeOpeningSocket`.
    - `closesHandleCleanlyOnMidStreamIoExceptionWithoutLeaking` (Review Focus #1).
  - `SmbPrefetchCacheTest`:
    - `capsEntrySizeAt4MbAndEvictsOldestWhenTotalLimitExceeded`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.data.smb.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement `SmbClientAdapter.kt`, `SmbRepositoryImpl.kt`, `SmbPrefetchCache.kt`, and `SmbDataSource.kt`**
  Use `com.hierynomus:smbj:0.15.0` with `SmbConfig.builder().withTimeout(10, SECONDS).withSoTimeout(10, SECONDS)` and `SMB2ShareAccess.ALL` read-only file open (`AccessMask.GENERIC_READ`). Map `SMBApiException` status codes (`STATUS_LOGON_FAILURE`, `STATUS_BAD_NETWORK_NAME`) and `SocketTimeoutException`/`ConnectException` to `SmbError`. Ensure `SmbDataSource.close()` always releases `SmbFileHandle` in a `finally` block.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.data.smb.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit SMB transport, repository, custom Media3 DataSource, and bounded prefetch cache.

---

### Task 4: Local Media Library, Playlist Queue Manager & Thumbnail Cache

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/data/library/LocalLibraryRepositoryImpl.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/library/PlaylistManager.kt`
- Create: `app/src/main/java/com/rcplayer/app/data/preview/ThumbnailCacheManager.kt`
- Test: `app/src/test/java/com/rcplayer/app/data/library/PlaylistManagerTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/data/preview/ThumbnailCacheManagerTest.kt`

**Interfaces:**
- Consumes: `VideoItem`, `PlaybackQueue`, `MediaLibraryRepository`, `ThumbnailProvider` from Task 1; optional prefetch callback `(VideoItem) -> Unit`.
- Produces:
  - `class LocalLibraryRepositoryImpl(contentResolver: ContentResolver, settingsStore: SettingsStore) : MediaLibraryRepository` (queries `MediaStore.Video.Media`, imports SAF `content://` URIs with persistable read permission, tracks recently played & resume positions).
  - `class PlaylistManager(private val onNextItemChanged: (VideoItem?) -> Unit)` exposing `val queueFlow: StateFlow<PlaybackQueue>`, `fun setQueue(items: List<VideoItem>, startIndex: Int = 0)`, `fun enqueue(item: VideoItem)`, `fun next(): VideoItem?`, `fun previous(): VideoItem?`, `fun selectIndex(index: Int): VideoItem?`, `fun markItemFailed(itemId: String, reason: String)`, `fun peekNext(): VideoItem?`.
  - `class ThumbnailCacheManager(cacheDir: File, maxMemoryBytes: Int = 16 * 1024 * 1024, maxDiskBytes: Long = 64L * 1024 * 1024) : ThumbnailProvider` with `suspend fun getThumbnail(item: VideoItem): ByteArray?` and optional `suspend fun getScrubFrame(item: VideoItem, positionMs: Long): ByteArray?` *(gated by Proposed B)*.

- [ ] **Step 1: Write failing playlist and thumbnail cache tests (including Review Focus #4 & #5)**
  - `PlaylistManagerTest`:
    - `advancesNextAndPreviousAcrossMixedLocalAndSmbItems`.
    - `triggersNextItemPrefetchCallbackWheneverCurrentIndexOrQueueChanges`.
    - `keepsNavigationWorkingWhenCurrentItemIsMarkedFailedOrDeleted` (Review Focus #4).
  - `ThumbnailCacheManagerTest`:
    - `returnsCachedBytesWithoutReExtractingOnSecondRequest`.
    - `evictsOldEntriesWhenDiskOrMemoryBudgetExceeded` (Review Focus #5).
    - `returnsNullGracefullyWhenExtractorThrowsOnCorruptOrMissingMedia`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.data.library.*" --tests "com.rcplayer.app.data.preview.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement `LocalLibraryRepositoryImpl.kt`, `PlaylistManager.kt`, and `ThumbnailCacheManager.kt`**
  Implement bounded `LruCache` + disk cache eviction by last-modified timestamp in `ThumbnailCacheManager`; extract local thumbnails via `MediaMetadataRetriever` on `Dispatchers.IO`; return safe fallback (`null` → gradient poster in UI) on extraction error.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.data.library.*" --tests "com.rcplayer.app.data.preview.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit local library repository, playlist queue manager, and bounded thumbnail cache.

---

### Task 5: Media3 Playback Engine & Device-Aware HDR Capability Controller

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/player/AndroidHdrCapabilityChecker.kt`
- Create: `app/src/main/java/com/rcplayer/app/player/HdrModeResolver.kt`
- Create: `app/src/main/java/com/rcplayer/app/player/RcPlaybackEngine.kt`
- Test: `app/src/test/java/com/rcplayer/app/player/HdrModeResolverTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/player/RcPlaybackEngineStateTest.kt`

**Interfaces:**
- Consumes: `VideoItem`, `HdrFormat`, `HdrModePreference`, `DeviceHdrCapabilities`, `HdrUiState`, `ResizeMode`, `TrackOption`, `HdrCapabilityChecker`, `PlaybackEngine` from Task 1; `SmbDataSourceFactory` from Task 3.
- Produces:
  - `class AndroidHdrCapabilityChecker(context: Context) : HdrCapabilityChecker` (inspects `Display.getHdrCapabilities().supportedHdrTypes` and `MediaCodecList(REGULAR_CODECS)` HEVC Main10 / VP9 Profile2 / AV1 Main10 / Dolby Vision decoder profiles).
  - `class HdrModeResolver` with `fun resolve(device: DeviceHdrCapabilities, trackFormat: HdrFormat, requested: HdrModePreference): HdrUiState`.
  - `class RcPlaybackEngine(context: Context, smbDataSourceFactory: DataSource.Factory, hdrChecker: HdrCapabilityChecker) : PlaybackEngine` exposing `val exoPlayer: ExoPlayer` (for `PlayerView`), `val stateFlow: StateFlow<PlaybackState>`, `fun loadQueue(items: List<VideoItem>, startIndex: Int, startPositionMs: Long = 0L)`, `fun playPause()`, `fun seekTo(positionMs: Long)`, `fun seekBy(deltaMs: Long)`, `fun next()`, `fun previous()`, `fun setSpeed(speed: Float)`, `fun setResizeMode(mode: ResizeMode)`, `fun selectAudioTrack(option: TrackOption)`, `fun selectSubtitleTrack(option: TrackOption?)`, `fun setHdrPreference(preference: HdrModePreference)`, `fun retryCurrent()`, `fun release()`.

- [ ] **Step 1: Write failing HDR resolver and playback state tests (including Review Focus #3)**
  - `HdrModeResolverTest`:
    - `reportsSdrOnlyAndDisablesHdrPassthroughWhenDisplayOrDecoderLacksHdr` (Review Focus #3).
    - `enablesHdrPassthroughAndAutoWhenBothDisplayAndDecoderSupportHdr10`.
    - `fallsBackToSdrToneMapWhenUserSelectsSdrToneMapOnHdrCapableDevice`.
    - `doesNotClaimDolbyVisionWhenOnlyHdr10IsSupported`.
  - `RcPlaybackEngineStateTest`:
    - `routesSmbSchemeToSmbFactoryAndContentSchemeToDefaultFactory`.
    - `mapsPlaybackExceptionToActionableErrorMessagePreservingQueuePosition`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.player.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement `AndroidHdrCapabilityChecker.kt`, `HdrModeResolver.kt`, and `RcPlaybackEngine.kt`**
  Use Media3 `ExoPlayer.Builder` with a routing `DataSource.Factory` (`uri.scheme == "smb"` → `SmbDataSourceFactory`, else `DefaultDataSource.Factory`) and `DefaultLoadControl` configured for rapid playback start (`bufferForPlaybackMs = 1_000`, `bufferForPlaybackAfterRebufferMs = 2_000`). Populate Media3's full playlist (`setMediaItems`) so ExoPlayer natively pre-buffers the next item in the queue during playback for near-instant Next switching. Wire `Tracks` listener for real audio/subtitle selection and `VideoSize`/`ColorInfo` inspection for live HDR badge updates.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.player.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit HDR capability checker/resolver and Media3 playback engine.

---

### Task 6: Library & SMB Browser Compose Screens + ViewModels

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/ui/library/LibraryViewModel.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/library/LibraryScreen.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/smb/SmbBrowserViewModel.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/smb/SmbBrowserScreen.kt`
- Test: `app/src/test/java/com/rcplayer/app/ui/library/LibraryViewModelTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/ui/smb/SmbBrowserViewModelTest.kt`

**Interfaces:**
- Consumes: `MediaLibraryRepository`, `SmbRepository`, `ThumbnailProvider`, `SettingsStore` from Task 1; `RcTheme`, `RcComponents` from Task 2; `PlaylistManager` from Task 4.
- Produces:
  - `class LibraryViewModel(...)` exposing `val uiState: StateFlow<LibraryUiState>`, `fun onPickLocalVideos(uris: List<Uri>)`, `fun onPlayVideo(item: VideoItem)`, `fun refresh()`.
  - `@Composable fun LibraryScreen(viewModel: LibraryViewModel, onOpenSmbBrowser: () -> Unit, onOpenPlayer: () -> Unit, onOpenSettings: () -> Unit)`
  - `class SmbBrowserViewModel(...)` exposing `val uiState: StateFlow<SmbBrowserUiState>`, `fun connectShare(config: SmbShareConfig)`, `fun openFolder(path: String)`, `fun navigateUp()`, `fun updateSearchQuery(query: String)`, `fun playFile(entry: SmbEntry)`, `fun enqueueFile(entry: SmbEntry)`, `fun retry()`.
  - `@Composable fun SmbBrowserScreen(viewModel: SmbBrowserViewModel, onBack: () -> Unit, onOpenPlayer: () -> Unit)`

- [ ] **Step 1: Write failing ViewModel tests**
  - `LibraryViewModelTest`: verifies local video count, SMB connection status card, Continue Watching hero selection, and queuing a clicked video.
  - `SmbBrowserViewModelTest`: verifies connecting to a share, breadcrumb path push/pop, search filtering, `+ QUEUE` action updating queue badge count, and surfacing actionable error state with Retry on `SmbError.AuthFailed` / `HostUnreachable`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.library.*" --tests "com.rcplayer.app.ui.smb.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement Library & SMB Browser ViewModels and Compose screens**
  Match screens 01 (Home/Library) and 04 (SMB Browser) of visual study v2 — strictly zero greetings or filler copy: Continue Watching resume card with thumbnail & progress bar, Sources cards (`Device Storage` + `Home NAS` with live connection dot), video rows with `PLAY` and `+ Q` buttons, Add/Edit SMB share dialog, breadcrumb path bar, filter input, and responsive multi-column grid + navigation rail when in landscape orientation.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.library.*" --tests "com.rcplayer.app.ui.smb.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit Library and SMB Browser screens and ViewModels.

---

### Task 7: Player Screen & Picture Lab (AI Prototype UI, HDR & Theme Switcher)

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/ui/player/PlayerViewModel.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/player/PlayerScreen.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/lab/PictureLabViewModel.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/lab/PictureLabScreen.kt`
- Test: `app/src/test/java/com/rcplayer/app/ui/player/PlayerViewModelTest.kt`
- Test: `app/src/test/java/com/rcplayer/app/ui/lab/PictureLabViewModelTest.kt`

**Interfaces:**
- Consumes: `PlaybackEngine`, `HdrCapabilityChecker`, `ThumbnailProvider`, `SettingsStore` from Task 1; `RcTheme`, `RcComponents` from Task 2; `PlaylistManager` from Task 4; `RcPlaybackEngine` from Task 5.
- Produces:
  - `class PlayerViewModel(...)` exposing `val uiState: StateFlow<PlayerUiState>`, `fun togglePlayPause()`, `fun seekTo(ms: Long)`, `fun seekBy(deltaMs: Long)`, `fun playNext()`, `fun playPrevious()`, `fun selectQueueIndex(index: Int)`, `fun cycleResizeMode()`, `fun setSpeed(speed: Float)`, `fun selectAudioTrack(option: TrackOption)`, `fun selectSubtitleTrack(option: TrackOption?)`, `fun retryPlayback()`.
  - `@Composable fun PlayerScreen(viewModel: PlayerViewModel, exoPlayer: ExoPlayer, onBack: () -> Unit, onOpenPictureLab: () -> Unit)`
  - `class PictureLabViewModel(...)` exposing `val uiState: StateFlow<PictureLabUiState>`, `fun selectAiPreset(preset: AiModelPreset)`, `fun setStrengthPercent(percent: Int)`, `fun selectHdrPreference(pref: HdrModePreference)`, `fun selectTheme(themeId: RcThemeId)`.
  - `@Composable fun PictureLabScreen(viewModel: PictureLabViewModel, onBack: () -> Unit)`

- [ ] **Step 1: Write failing Player & Picture Lab ViewModel tests (including Review Focus #1 & #4)**
  - `PlayerViewModelTest`:
    - `updatesUpNextPreviewCardWhenAdvancingPlaylist`.
    - `exposesRetryAndSkipNextActionsWhenSmbPlaybackErrorsMidStream` (Review Focus #1 & #4).
    - `cyclesFitFillZoomAndUpdatesSpeedAndTrackSelections`.
  - `PictureLabViewModelTest`:
    - `keepsAiProcessingActiveFalseAcrossAllPresetAndSliderChanges` (guarantees prototype honesty).
    - `persistsSelectedThemeViaSettingsStore`.
    - `exposesOnlyDeviceSupportedHdrPreferences`.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.player.*" --tests "com.rcplayer.app.ui.lab.*"`
  Expected: FAIL with missing classes.

- [ ] **Step 3: Implement Player & Picture Lab ViewModels and Compose screens**
  Match screens 02 (Portrait Player), 03 (Fullscreen Landscape Player), and 05 (Settings, 5 Themes & Picture Lab) of visual study v2 — zero filler copy:
  - `PlayerScreen`: `AndroidView` hosting Media3 `PlayerView` (`surface_type = surface_view` for HDR output). **Portrait mode:** top video viewport, HDR/source pills, scrub bar with live scrub-preview thumbnail popup, transport controls (`↶ 10`, `⏮`, Play/Pause, `⏭`, `10 ↷`), tool strip (`Fit`, `Speed`, `Subs`, `Audio`, `HDR`, `AI UI`), and visible `Up Next` queue card underneath. **Fullscreen Landscape mode:** edge-to-edge immersive canvas (system bars hidden via `WindowInsetsControllerCompat`), auto-hiding translucent HUD overlay with tap-to-toggle, screen-lock button, portrait/landscape orientation toggle button, scrub-preview thumbnail popup, quick control chips, and slide-in right-side Playlist Queue drawer. Recoverable error overlay with `Retry` / `Skip Next` in both orientations.
  - `PictureLabScreen` / Settings: 5-theme selector (`Pulse`, `Aurora`, `Ember`, `OLED`, `Glacier`), Playback & Network options (`Orientation Mode: Auto / Portrait / Force Landscape`, `HDR Output Mode` bound to real `DeviceHdrCapabilities`, `SMB Next-Video Prefetch` toggle, `Timeline Scrub Previews` toggle, saved SMB shares), plus AI Enhancement prototype panel (`NOT ACTIVE` banner, 3 presets with `UI ONLY` tags, `Strength` slider).

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.ui.player.*" --tests "com.rcplayer.app.ui.lab.*"`
  Expected: PASS.

- [ ] **Step 5: Commit**
  Commit Player and Picture Lab screens and ViewModels.

---

### Task 8: App Wiring, Navigation Shell & Full Debug APK Build

**Files:**
- Create: `app/src/main/java/com/rcplayer/app/di/AppContainer.kt`
- Create: `app/src/main/java/com/rcplayer/app/ui/navigation/RcNavHost.kt`
- Modify: `app/src/main/java/com/rcplayer/app/MainActivity.kt`
- Modify: `app/src/main/java/com/rcplayer/app/RcPlayerApplication.kt`
- Test: `app/src/test/java/com/rcplayer/app/di/AppWiringTest.kt`

**Interfaces:**
- Consumes: All repositories, engines, ViewModels, and Compose screens from Tasks 2–7.
- Produces: Complete launchable `com.rcplayer.app` APK with bottom navigation (`Home/Library`, `SMB`, `Recent`, `Settings/Picture Lab`), modal full-bleed `PlayerScreen`, and window HDR color-mode toggle (`ActivityInfo.COLOR_MODE_HDR` only when device supports HDR and HDR playback is active).

- [ ] **Step 1: Write failing wiring test**
  Verify `RcNavDestination` routes cover Library, SMB Browser, Recent, Player, and Picture Lab without duplicate route keys.

- [ ] **Step 2: Run test to verify it fails**
  Run: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rcplayer.app.di.AppWiringTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `AppContainer.kt`, `RcNavHost.kt`, and wire `MainActivity.kt`**
  Connect `SettingsStoreImpl` theme flow directly to `RcPlayerTheme` at root so switching Pulse / Aurora / Ember updates the entire app immediately. Connect `PlaylistManager.onNextItemChanged` to `SmbPrefetchCache` (if Proposed A is approved). Release `RcPlaybackEngine` cleanly on activity destroy.

- [ ] **Step 4: Run full unit test suite, lint, and debug APK build**
  Run: `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  Expected: All unit tests PASS, no fatal lint errors, and `app/build/outputs/apk/debug/app-debug.apk` built cleanly.

- [ ] **Step 5: Commit**
  Commit full app integration.

---

### Task 9: End-to-End Android Emulator/Device Verification & Bug Fixes

**Files:**
- Modify: any files where runtime testing uncovers bugs (with regression tests added first).

**Interfaces:**
- Consumes: `app/build/outputs/apk/debug/app-debug.apk` from Task 8.
- Produces: Verified APK proof (unit test results, emulator/device screenshots via `device_screenshot`, logcat crash-free check, SMB playback + Next transition timings, and explicit device capability report).

- [ ] **Step 1: Prepare Android verification target**
  If using Proposed D (emulator), create an API 36 AVD from the installed `system-images;android-36;google_apis;x86_64` image, open it via T3 `device_open`, and install `app-debug.apk` (`adb install -r`). If a physical device is attached via USB, install on that device instead.

- [ ] **Step 2: Verify Library, Themes, and Picture Lab AI UI**
  Launch `com.rcplayer.app` via `agent-device`, capture screenshots via `device_screenshot`, switch themes (`Pulse` → `Aurora` → `Ember`), open Picture Lab, and verify AI controls show `NOT ACTIVE` / `UI ONLY` and HDR status reflects actual device capabilities.

- [ ] **Step 3: Verify Local Video Playback & Controls**
  Push two short MP4 test clips to device `/sdcard/Movies/`, play clip 1, test play/pause, ±10s seek, speed, Fit/Fill, and Next transition to clip 2.

- [ ] **Step 4: Verify Real SMB2/3 Browsing, Playback, Playlist Next & Disconnect Recovery**
  Connect RC Player to the configured SMB share (user's LAN SMB share or local test SMB server on host `10.0.2.2`), browse folders, queue 2+ videos, play video 1, tap Next and measure transition time, then simulate disconnect and verify actionable error + Retry recovery without crashes in `adb logcat`.

- [ ] **Step 5: Fix any defects found, re-run full test + build gate, and report**
  Run: `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug` and verify zero crashes/errors before presenting the final APK and verification report.
