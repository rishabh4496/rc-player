package com.rcplayer.app.data.settings

import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.SmbShareConfig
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
        store.setOrientationPreference(OrientationPreference.LANDSCAPE)
        store.setDefaultHdrPreference(HdrModePreference.HDR_PASSTHROUGH)
        store.setSmbPrefetchEnabled(false)
        assertEquals(true, store.settingsFlow.first().scrubPreviewEnabled)
        store.setScrubPreviewEnabled(false)
        assertEquals(
            PlayerSettings(RcThemeId.OLED_BLACK, OrientationPreference.LANDSCAPE,
                HdrModePreference.HDR_PASSTHROUGH, false, false),
            SettingsStoreImpl(persistence).settingsFlow.first(),
        )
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
}
