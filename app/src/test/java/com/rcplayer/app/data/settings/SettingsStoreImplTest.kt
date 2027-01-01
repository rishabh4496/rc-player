package com.rcplayer.app.data.settings

import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.SubtitleSizePreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}
