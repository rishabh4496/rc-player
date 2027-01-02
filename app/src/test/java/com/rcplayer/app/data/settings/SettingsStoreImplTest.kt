package com.rcplayer.app.data.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.GestureSensitivity
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.SubtitleSizePreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStoreImplTest {
    private val persistence = InMemorySettingsPersistence()
    private val store = SettingsStoreImpl(persistence)

    @Test fun defaultsAndIndependentUpdatesSurviveReopening() = runTest {
        assertEquals(PlayerSettings(), store.settingsFlow.first())
        store.setTheme(RcThemeId.OLED_BLACK)
        store.setUiStyle(RcUiStyle.CYBER_HUD)
        store.setOrientationPreference(OrientationPreference.LANDSCAPE)
        store.setDefaultHdrPreference(HdrModePreference.HDR_PASSTHROUGH)
        store.setSdrAlwaysOn(false)
        store.setAiAlwaysOn(false)
        store.setVividEnabled(true)
        store.setSharpenEnabled(true)
        store.setSharpnessPercent(65)
        store.setUpscaleEnabled(true)
        store.setSmbPrefetchEnabled(false)
        assertEquals(true, store.settingsFlow.first().scrubPreviewEnabled)
        store.setScrubPreviewEnabled(false)
        store.setActiveAiModelId("fsrcnnx_x2_8_0_4_1")
        store.setAiStrengthPercent(65)
        assertEquals(
            PlayerSettings(
                themeId = RcThemeId.OLED_BLACK,
                uiStyle = RcUiStyle.CYBER_HUD,
                orientationPreference = OrientationPreference.LANDSCAPE,
                defaultHdrPreference = HdrModePreference.AUTO,
                sdrAlwaysOn = false,
                aiAlwaysOn = false,
                vividEnabled = true,
                sharpenEnabled = true,
                sharpnessPercent = 65,
                upscaleEnabled = true,
                smbPrefetchEnabled = false,
                scrubPreviewEnabled = false,
                activeAiModelId = "fsrcnnx_x2_8_0_4_1",
                aiStrengthPercent = 65,
            ),
            SettingsStoreImpl(persistence).settingsFlow.first(),
        )
    }

    @Test fun tmdbKeyIsStoredSeparatelyAndEnablesArtworkOnlyWhenPresent() = runTest {
        assertEquals(false, store.settingsFlow.first().tmdbArtworkEnabled)
        assertEquals(null, store.getTmdbApiKey())

        store.setTmdbApiKey("  secret-key  ")
        assertEquals("secret-key", store.getTmdbApiKey())
        assertEquals(true, store.settingsFlow.first().tmdbArtworkEnabled)
        assertEquals("secret-key", SettingsStoreImpl(persistence).getTmdbApiKey())

        store.setTmdbApiKey(null)
        assertEquals(null, store.getTmdbApiKey())
        assertEquals(false, store.settingsFlow.first().tmdbArtworkEnabled)
    }

    @Test fun legacyHdrPreferenceValuesAreNormalizedOnRead() = runTest {
        store.setDefaultHdrPreference(HdrModePreference.SDR_TONE_MAP)
        assertEquals(
            HdrModePreference.HDR_REMASTER,
            SettingsStoreImpl(persistence).settingsFlow.first().defaultHdrPreference,
        )
        store.setDefaultHdrPreference(HdrModePreference.HDR_PASSTHROUGH)
        assertEquals(
            HdrModePreference.AUTO,
            SettingsStoreImpl(persistence).settingsFlow.first().defaultHdrPreference,
        )
    }

    @Test fun clearActiveModelOnlyClearsMatchingId() = runTest {
        store.setActiveAiModelId("model-a")
        store.clearActiveAiModelIf("model-b")
        assertEquals("model-a", store.settingsFlow.first().activeAiModelId)
        store.clearActiveAiModelIf("model-a")
        assertEquals(null, store.settingsFlow.first().activeAiModelId)
    }

    @Test fun hdrRemasterStrengthPersistsAndClamps() = runTest {
        store.setHdrRemasterStrengthPercent(140)
        assertEquals(100, SettingsStoreImpl(persistence).settingsFlow.first().hdrRemasterStrengthPercent)
        store.setHdrRemasterStrengthPercent(-5)
        assertEquals(0, SettingsStoreImpl(persistence).settingsFlow.first().hdrRemasterStrengthPercent)
    }

    @Test fun positionsAreUpdatedPerVideo() = runTest {
        assertEquals(0L, store.getResumePosition("missing"))
        store.saveResumePosition("a", 10L)
        store.saveResumePosition("b", 5_000_000_000L)
        store.saveResumePosition("a", 42_000L)
        assertEquals(42_000L, SettingsStoreImpl(persistence).getResumePosition("a"))
        assertEquals(mapOf("a" to 42_000L, "b" to 5_000_000_000L), store.resumePositionsFlow.first())
        // A finished or removed video drops its entry rather than keeping a zero forever.
        store.saveResumePosition("a", 0L)
        assertEquals(mapOf("b" to 5_000_000_000L), store.resumePositionsFlow.first())
        assertEquals(0L, store.getResumePosition("a"))
    }

    @Test fun sharesSupportCredentialChangesAndSelectiveDeletion() = runTest {
        val share = SmbShareConfig("a:1", "Films", "nas", "media", "user", "p|ass", "domain", 1445)
        val guest = SmbShareConfig("b", "Guest", "nas", "public")
        assertEquals(emptyList<SmbShareConfig>(), store.savedSharesFlow.first())
        store.saveSmbShare(share)
        store.saveSmbShare(guest)
        assertEquals(listOf(share, guest), SettingsStoreImpl(persistence).savedSharesFlow.first())
        val updated = share.copy(password = "new")
        store.saveSmbShare(updated)
        assertEquals(listOf(updated, guest), store.savedSharesFlow.first())
        store.deleteSmbShare(share.id)
        assertEquals(listOf(guest), store.savedSharesFlow.first())
    }

    @Test fun subtitleSizeAndBackgroundAudioSurviveReopening() = runTest {
        store.setSubtitleSize(SubtitleSizePreset.EXTRA_LARGE)
        store.setBackgroundAudioEnabled(true)
        store.setMatchRefreshRate(true)

        val reopened = SettingsStoreImpl(persistence)
        assertEquals(SubtitleSizePreset.EXTRA_LARGE, reopened.settingsFlow.first().subtitleSize)
        assertEquals(true, reopened.settingsFlow.first().backgroundAudioEnabled)
        assertEquals(true, reopened.settingsFlow.first().matchRefreshRate)
    }

    @Test fun browserSortingSurvivesReopening() = runTest {
        store.setBrowserSorting(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.ASCENDING)

        val reopened = SettingsStoreImpl(persistence)
        assertEquals(BrowserSortField.DATE_MODIFIED, reopened.settingsFlow.first().browserSortField)
        assertEquals(BrowserSortOrder.ASCENDING, reopened.settingsFlow.first().browserSortOrder)
    }

    @Test fun libraryAndNetworkSortingAreIndependentAndInheritLegacyDefault() = runTest {
        store.setBrowserSorting(BrowserSortField.DATE_MODIFIED, BrowserSortOrder.DESCENDING)

        val migrated = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(BrowserSortField.DATE_MODIFIED, migrated.librarySortField)
        assertEquals(BrowserSortOrder.DESCENDING, migrated.librarySortOrder)
        assertEquals(BrowserSortField.DATE_MODIFIED, migrated.networkSortField)
        assertEquals(BrowserSortOrder.DESCENDING, migrated.networkSortOrder)

        store.setLibrarySorting(BrowserSortField.DURATION, BrowserSortOrder.ASCENDING)
        val afterLibraryChange = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(BrowserSortField.DURATION, afterLibraryChange.librarySortField)
        assertEquals(BrowserSortOrder.ASCENDING, afterLibraryChange.librarySortOrder)
        assertEquals(BrowserSortField.DATE_MODIFIED, afterLibraryChange.networkSortField)
        assertEquals(BrowserSortOrder.DESCENDING, afterLibraryChange.networkSortOrder)
        assertEquals(BrowserSortField.DATE_MODIFIED, afterLibraryChange.browserSortField)

        store.setNetworkSorting(BrowserSortField.SIZE, BrowserSortOrder.ASCENDING)
        val afterNetworkChange = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(BrowserSortField.DURATION, afterNetworkChange.librarySortField)
        assertEquals(BrowserSortOrder.ASCENDING, afterNetworkChange.librarySortOrder)
        assertEquals(BrowserSortField.SIZE, afterNetworkChange.networkSortField)
        assertEquals(BrowserSortOrder.ASCENDING, afterNetworkChange.networkSortOrder)
        assertEquals(BrowserSortField.DATE_MODIFIED, afterNetworkChange.browserSortField)
    }

    @Test fun v050AudioAndHomeSettingsSurviveReopening() = runTest {
        store.setDecoderMode(DecoderMode.SOFTWARE_FFMPEG)
        store.setEqPreset(EqPreset.CUSTOM, listOf(-400, -200, 0, 200, 400))
        store.setAudioDelayMs(8_000)
        store.setSubtitleDelayMs(-8_000)
        store.setSubtitleStyle(0xFF12_3456L, 0.73f, false, 0.21f)
        store.setHomeFolderViewEnabled(true)

        assertEquals(
            PlayerSettings().copy(
                decoderMode = DecoderMode.SOFTWARE_FFMPEG,
                eqPreset = EqPreset.CUSTOM,
                eqBandLevelsMb = listOf(-400, -200, 0, 200, 400),
                audioDelayMs = 5_000,
                subtitleDelayMs = -5_000,
                subtitleTextColorArgb = 0xFF12_3456L,
                subtitleBgOpacity = 0.73f,
                subtitleEdgeOutline = false,
                subtitleVerticalOffsetFraction = 0.21f,
                homeFolderViewEnabled = true,
            ),
            SettingsStoreImpl(persistence).settingsFlow.first(),
        )
    }

    @Test fun gestureSettingsAndAudioBoostSurviveReopeningAndClampBounds() = runTest {
        store.setAudioBoostDb(25)
        store.setGesturesEnabled(false)
        store.setBrightnessGestureEnabled(false)
        store.setVolumeGestureEnabled(false)
        store.setVolumeBoostGestureEnabled(false)
        store.setSeekGestureEnabled(false)
        store.setDoubleTapSeekEnabled(false)
        store.setPinchZoomEnabled(false)
        store.setLongPressSpeedEnabled(false)
        store.setDoubleTapSeekSeconds(300)
        store.setLongPressSpeed(5.5f)
        store.setSeekSensitivity(GestureSensitivity.HIGH)

        val reopened = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(
            PlayerSettings().copy(
                audioBoostDb = 15,
                gesturesEnabled = false,
                brightnessGestureEnabled = false,
                volumeGestureEnabled = false,
                volumeBoostGestureEnabled = false,
                seekGestureEnabled = false,
                doubleTapSeekEnabled = false,
                pinchZoomEnabled = false,
                longPressSpeedEnabled = false,
                doubleTapSeekSeconds = 120,
                longPressSpeed = 4.0f,
                seekSensitivity = GestureSensitivity.HIGH,
                seekSensitivityPercent = 200,
            ),
            reopened,
        )

        store.setAudioBoostDb(-3)
        store.setDoubleTapSeekSeconds(0)
        store.setLongPressSpeed(0.5f)
        store.setSeekSensitivityPercent(999)
        assertEquals(300, store.settingsFlow.first().seekSensitivityPercent)
        assertEquals(GestureSensitivity.HIGH, store.settingsFlow.first().seekSensitivity)
        store.setSeekSensitivityPercent(10)
        val clampedLow = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(0, clampedLow.audioBoostDb)
        assertEquals(1, clampedLow.doubleTapSeekSeconds)
        assertEquals(1.0f, clampedLow.longPressSpeed)
        assertEquals(25, clampedLow.seekSensitivityPercent)
        assertEquals(GestureSensitivity.LOW, clampedLow.seekSensitivity)
    }

    @Test fun legacySeekSensitivityPresetMigratesToMatchingPercentage() = runTest {
        persistence.edit { it[stringPreferencesKey("seek_sensitivity")] = GestureSensitivity.LOW.name }
        val loaded = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(GestureSensitivity.LOW, loaded.seekSensitivity)
        assertEquals(50, loaded.seekSensitivityPercent)
    }

    @Test fun decoderEngineAndLoggingTogglesSurviveReopening() = runTest {
        store.setFfmpegVideoDecoderEnabled(false)
        store.setFfmpegAudioDecoderEnabled(false)
        store.setFfmpegReaderFallbackEnabled(false)
        store.setEngineLoggingEnabled(true)

        val reopened = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(false, reopened.ffmpegVideoDecoderEnabled)
        assertEquals(false, reopened.ffmpegAudioDecoderEnabled)
        assertEquals(false, reopened.ffmpegReaderFallbackEnabled)
        assertEquals(true, reopened.engineLoggingEnabled)
    }

    @Test fun tmdbArtworkReportsDisabledWhenSecretIsMissingAfterRestart() = runTest {
        persistence.edit { it[booleanPreferencesKey("tmdb_artwork_enabled")] = true }
        assertEquals(null, store.getTmdbApiKey())
        assertEquals(false, store.settingsFlow.first().tmdbArtworkEnabled)
    }

    @Test fun eqPresetWithoutSavedBandListUsesPresetBands() = runTest {
        persistence.edit { it[stringPreferencesKey("eq_preset")] = EqPreset.BASS.name }
        val loaded = SettingsStoreImpl(persistence).settingsFlow.first()
        assertEquals(EqPreset.BASS, loaded.eqPreset)
        assertEquals(EqPreset.BASS.bandLevelsMb, loaded.eqBandLevelsMb)
    }

    @Test fun legacyShareStaysVisibleAndPreservesTokenWhenCredentialsCannotBeRead() = runTest {
        val share = SmbShareConfig("legacy-1", "NAS", "192.168.1.5", "media", "alice", "secret", "WORK", 445)
        store.saveSmbShare(share)
        val tokenKey = stringPreferencesKey("token:${share.id}")
        val originalToken = persistence.data.first()[tokenKey]!!

        val unreadable = object : SettingsPersistence by persistence {
            override fun credentials(key: String): SmbCredentials? =
                if (key == originalToken) null else persistence.credentials(key)
        }
        val reopened = SettingsStoreImpl(unreadable)
        val listed = reopened.savedSharesFlow.first().single()
        assertEquals("legacy-1", listed.id)
        assertEquals("NAS", listed.displayName)
        assertEquals("", listed.username)
        assertEquals("", listed.password)
        assertEquals(setOf("legacy-1"), reopened.credentialReentryShareIds.value)

        // Metadata-only save with blank credentials must keep originalToken untouched.
        reopened.saveSmbShare(listed.copy(displayName = "NAS Renamed"))
        assertEquals(originalToken, persistence.data.first()[tokenKey])
        assertEquals("secret", persistence.credentials(originalToken)?.password)

        // Providing new credentials replaces the token.
        reopened.saveSmbShare(listed.copy(username = "alice", password = "updated"))
        val replacedToken = persistence.data.first()[tokenKey]!!
        assertEquals("updated", persistence.credentials(replacedToken)?.password)
        assertNull(persistence.credentials(originalToken))
    }

    @Test fun throwingCredentialStoreDoesNotCrashSavedSharesFlow() = runTest {
        val share = SmbShareConfig("legacy-throw", "NAS", "192.168.1.5", "media", "alice", "secret")
        store.saveSmbShare(share)
        val throwing = object : SettingsPersistence by persistence {
            override fun credentials(key: String): SmbCredentials? = error("Keystore unavailable")
        }
        val reopened = SettingsStoreImpl(throwing)
        val listed = reopened.savedSharesFlow.first().single()
        assertEquals("legacy-throw", listed.id)
        assertEquals("", listed.password)
        assertTrue("legacy-throw" in reopened.credentialReentryShareIds.value)
    }

    @Test fun intentionalGuestShareIsNotFlaggedForCredentialReentry() = runTest {
        val guest = SmbShareConfig("guest-1", "Public", "192.168.1.9", "public")
        store.saveSmbShare(guest)
        val listed = store.savedSharesFlow.first().single()
        assertEquals("guest-1", listed.id)
        assertTrue(store.credentialReentryShareIds.value.isEmpty())
    }
}
