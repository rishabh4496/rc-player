@file:Suppress("DEPRECATION")

package com.rcplayer.app.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.rcplayer.app.core.contracts.SettingsStore
import com.rcplayer.app.core.model.BrowserGroupMode
import com.rcplayer.app.core.model.BrowserSortField
import com.rcplayer.app.core.model.BrowserSortOrder
import com.rcplayer.app.core.model.BrowserViewMode
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.GestureSensitivity
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.ResizeMode
import com.rcplayer.app.core.model.SubtitleSizePreset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SmbCredentials(val username: String, val password: String, val domain: String)

interface SettingsPersistence {
    val data: Flow<Preferences>
    suspend fun edit(block: (MutablePreferences) -> Unit)
    fun credentials(key: String): SmbCredentials?
    fun putCredentials(key: String, value: SmbCredentials?)
    fun secret(key: String): String?
    fun putSecret(key: String, value: String?)
}

class InMemorySettingsPersistence : SettingsPersistence {
    private val state = MutableStateFlow(emptyPreferences())
    private val lock = Mutex()
    private val secrets = ConcurrentHashMap<String, SmbCredentials>()
    private val privateStrings = ConcurrentHashMap<String, String>()
    override val data: Flow<Preferences> = state

    override suspend fun edit(block: (MutablePreferences) -> Unit) {
        lock.withLock { state.value = state.value.toMutablePreferences().also(block).toPreferences() }
    }

    override fun credentials(key: String) = secrets[key]

    override fun putCredentials(key: String, value: SmbCredentials?) {
        if (value == null) secrets.remove(key) else secrets[key] = value
    }

    override fun secret(key: String) = privateStrings[key]

    override fun putSecret(key: String, value: String?) {
        if (value == null) privateStrings.remove(key) else privateStrings[key] = value
    }
}

private val Context.playerData by preferencesDataStore("rc_player")

/** Storage for SMB secrets. A null value in [write] removes the key. */
private interface SecretVault {
    fun getString(key: String): String?
    fun write(puts: Map<String, String>, removes: List<String>): Boolean
}

private class PrefsSecretVault(private val prefs: SharedPreferences) : SecretVault {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun write(puts: Map<String, String>, removes: List<String>): Boolean {
        val editor = prefs.edit()
        removes.forEach { editor.remove(it) }
        puts.forEach { (key, value) -> editor.putString(key, value) }
        return editor.commit()
    }
}

/**
 * Used only when the Keystore cannot open EncryptedSharedPreferences. Existing plaintext
 * entries stay readable, but new writes live in memory for this session and never reach disk.
 */
private class SessionOnlySecretVault(private val legacy: SharedPreferences) : SecretVault {
    private val overlay = HashMap<String, String?>() // a null value marks a removed key

    @Synchronized override fun getString(key: String): String? =
        if (overlay.containsKey(key)) overlay[key] else legacy.getString(key, null)

    @Synchronized override fun write(puts: Map<String, String>, removes: List<String>): Boolean {
        if (removes.isNotEmpty() || puts.isNotEmpty()) {
            val editor = legacy.edit()
            removes.forEach { editor.remove(it) }
            // Never leave stale plaintext on disk when a key is overwritten in memory.
            puts.keys.forEach { editor.remove(it) }
            editor.commit()
        }
        removes.forEach { overlay[it] = null }
        overlay.putAll(puts)
        return true
    }
}

class DataStoreSettingsPersistence(context: Context) : SettingsPersistence {
    private val app = context.applicationContext
    override val data = app.playerData.data

    private val secrets: SecretVault by lazy {
        val fallback = app.getSharedPreferences("rc_smb_private", Context.MODE_PRIVATE)
        val encrypted = try {
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                app, "rc_smb_encrypted", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (failure: Exception) {
            // Never downgrade an existing encrypted store after a transient Keystore failure.
            if (app.getSharedPreferences("rc_smb_encrypted", Context.MODE_PRIVATE).all.isNotEmpty()) {
                throw failure
            }
            // Never write new passwords to plaintext; keep them in memory for this session.
            return@lazy SessionOnlySecretVault(fallback)
        }
        val pending = fallback.all
        if (pending.isNotEmpty()) {
            val editor = encrypted.edit()
            pending.forEach { (key, value) -> (value as? String)?.let { editor.putString(key, it) } }
            check(editor.commit()) { "Failed to migrate SMB credentials" }
            check(fallback.edit().clear().commit()) { "Failed to clear migrated SMB credentials" }
        }
        PrefsSecretVault(encrypted)
    }

    override suspend fun edit(block: (MutablePreferences) -> Unit) {
        app.playerData.edit { block(it) }
    }

    override fun credentials(key: String): SmbCredentials? {
        val user = secrets.getString("user:$key") ?: return null
        return SmbCredentials(user, secrets.getString("pass:$key").orEmpty(),
            secrets.getString("domain:$key").orEmpty())
    }

    override fun putCredentials(key: String, value: SmbCredentials?) {
        val ok = if (value == null) {
            secrets.write(emptyMap(), listOf("user:$key", "pass:$key", "domain:$key"))
        } else {
            secrets.write(
                mapOf("user:$key" to value.username, "pass:$key" to value.password, "domain:$key" to value.domain),
                emptyList(),
            )
        }
        check(ok) { "Failed to persist SMB credentials" }
    }

    override fun secret(key: String) = secrets.getString("secret:$key")

    override fun putSecret(key: String, value: String?) {
        val ok = if (value == null) {
            secrets.write(emptyMap(), listOf("secret:$key"))
        } else {
            secrets.write(mapOf("secret:$key" to value), emptyList())
        }
        check(ok) { "Failed to persist secret" }
    }
}

private val theme = stringPreferencesKey("theme")
private val uiStyleKey = stringPreferencesKey("ui_style")
private val orientation = stringPreferencesKey("orientation")
private val hdr = stringPreferencesKey("hdr")
private val hdrRemasterStrengthKey = intPreferencesKey("hdr_remaster_strength")
private val sdrAlwaysOnKey = booleanPreferencesKey("sdr_always_on")
private val aiAlwaysOnKey = booleanPreferencesKey("ai_always_on")
private val vividEnabledKey = booleanPreferencesKey("vivid_enabled")
private val sharpenEnabledKey = booleanPreferencesKey("sharpen_enabled")
private val sharpnessPercentKey = intPreferencesKey("sharpness_percent")
private val upscaleEnabledKey = booleanPreferencesKey("upscale_enabled")
private val prefetch = booleanPreferencesKey("smb_prefetch")
private val preview = booleanPreferencesKey("scrub_preview")
private val activeAiModel = stringPreferencesKey("active_ai_model")
private val aiStrength = intPreferencesKey("ai_strength")
private val subtitleSize = stringPreferencesKey("subtitle_size")
private val backgroundAudioEnabled = booleanPreferencesKey("background_audio_enabled")
private val matchRefreshRateKey = booleanPreferencesKey("match_refresh_rate")
private val decoderModeKey = stringPreferencesKey("decoder_mode")
private val ffmpegVideoDecoderEnabledKey = booleanPreferencesKey("ffmpeg_video_decoder_enabled")
private val ffmpegAudioDecoderEnabledKey = booleanPreferencesKey("ffmpeg_audio_decoder_enabled")
private val ffmpegReaderFallbackEnabledKey = booleanPreferencesKey("ffmpeg_reader_fallback_enabled")
private val engineLoggingEnabledKey = booleanPreferencesKey("engine_logging_enabled")
private val eqPresetKey = stringPreferencesKey("eq_preset")
private val eqBandLevelsKey = stringPreferencesKey("eq_band_levels_mb")
private val audioDelayKey = intPreferencesKey("audio_delay_ms")
private val subtitleDelayKey = intPreferencesKey("subtitle_delay_ms")
private val subtitleTextColorKey = longPreferencesKey("subtitle_text_color_argb")
private val subtitleBgOpacityKey = floatPreferencesKey("subtitle_bg_opacity")
private val subtitleEdgeOutlineKey = booleanPreferencesKey("subtitle_edge_outline")
private val subtitleVerticalOffsetKey = floatPreferencesKey("subtitle_vertical_offset_fraction")
private val homeFolderViewKey = booleanPreferencesKey("home_folder_view_enabled")
private val browserSortFieldKey = stringPreferencesKey("browser_sort_field")
private val browserSortOrderKey = stringPreferencesKey("browser_sort_order")
private val librarySortFieldKey = stringPreferencesKey("library_sort_field")
private val librarySortOrderKey = stringPreferencesKey("library_sort_order")
private val networkSortFieldKey = stringPreferencesKey("network_sort_field")
private val networkSortOrderKey = stringPreferencesKey("network_sort_order")
private val libraryGroupModeKey = stringPreferencesKey("library_group_mode")
private val libraryViewModeKey = stringPreferencesKey("library_view_mode")
private val audioBoostDbKey = intPreferencesKey("audio_boost_db")
private val gesturesEnabledKey = booleanPreferencesKey("gestures_enabled")
private val resizeModeKey = stringPreferencesKey("resize_mode")
private val brightnessGestureEnabledKey = booleanPreferencesKey("brightness_gesture_enabled")
private val volumeGestureEnabledKey = booleanPreferencesKey("volume_gesture_enabled")
private val volumeBoostGestureEnabledKey = booleanPreferencesKey("volume_boost_gesture_enabled")
private val seekGestureEnabledKey = booleanPreferencesKey("seek_gesture_enabled")
private val doubleTapSeekEnabledKey = booleanPreferencesKey("double_tap_seek_enabled")
private val pinchZoomEnabledKey = booleanPreferencesKey("pinch_zoom_enabled")
private val longPressSpeedEnabledKey = booleanPreferencesKey("long_press_speed_enabled")
private val doubleTapSeekSecondsKey = intPreferencesKey("double_tap_seek_seconds")
private val longPressSpeedKey = floatPreferencesKey("long_press_speed")
private val seekSensitivityKey = stringPreferencesKey("seek_sensitivity")
private val seekSensitivityPercentKey = intPreferencesKey("seek_sensitivity_percent")
private val tmdbArtworkEnabledKey = booleanPreferencesKey("tmdb_artwork_enabled")
private const val POSITION = "position:"

/**
 * Skips the emissions that only moved a playback position. Positions are written on every pause and
 * video change, and the flows built on this decrypt saved secrets each time they run.
 */
internal fun Flow<Preferences>.ignoringPlaybackPositions(): Flow<Preferences> = distinctUntilChanged { old, new ->
    fun Preferences.others() = asMap().filterKeys { !it.name.startsWith(POSITION) }
    old.others() == new.others()
}
private const val ORDER = "share_order:"

private inline fun <reified T : Enum<T>> String?.enumOr(default: T) =
    enumValues<T>().firstOrNull { it.name == this } ?: default

private fun String?.intListOr(default: List<Int>): List<Int> =
    this?.split(',')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 5 } ?: default

private fun Int.toSettingsDelayMs() = coerceIn(-5_000, 5_000)

private fun Preferences.longs(prefix: String) = asMap().entries
    .filter { it.key.name.startsWith(prefix) }
    .associate { it.key.name.removePrefix(prefix) to it.value as Long }

class SettingsStoreImpl(private val persistence: SettingsPersistence) : SettingsStore {
    constructor(context: Context) : this(DataStoreSettingsPersistence(context))

    private val tmdbKeyMutex = Mutex()

    override val settingsFlow = persistence.data.ignoringPlaybackPositions().map { prefs ->
        val defaults = PlayerSettings()
        val resolvedEqPreset = prefs[eqPresetKey].enumOr(defaults.eqPreset)
        val resolvedSeekSensitivity = prefs[seekSensitivityKey].enumOr(defaults.seekSensitivity)
        val resolvedSeekSensitivityPercent = (prefs[seekSensitivityPercentKey] ?: resolvedSeekSensitivity.defaultPercent)
            .coerceIn(25, 300)
        val tmdbEnabled = (prefs[tmdbArtworkEnabledKey] ?: defaults.tmdbArtworkEnabled) &&
            runCatching { !persistence.secret("tmdb_api_key").isNullOrBlank() }.getOrDefault(false)
        PlayerSettings(
            themeId = prefs[theme].enumOr(defaults.themeId),
            uiStyle = RcUiStyle.fromStored(prefs[uiStyleKey], defaults.uiStyle),
            orientationPreference = prefs[orientation].enumOr(defaults.orientationPreference),
            defaultHdrPreference = prefs[hdr].enumOr(defaults.defaultHdrPreference).normalized(),
            hdrRemasterStrengthPercent = (prefs[hdrRemasterStrengthKey] ?: defaults.hdrRemasterStrengthPercent)
                .coerceIn(0, 100),
            sdrAlwaysOn = prefs[sdrAlwaysOnKey] ?: defaults.sdrAlwaysOn,
            aiAlwaysOn = prefs[aiAlwaysOnKey] ?: defaults.aiAlwaysOn,
            vividEnabled = prefs[vividEnabledKey] ?: defaults.vividEnabled,
            sharpenEnabled = prefs[sharpenEnabledKey] ?: defaults.sharpenEnabled,
            sharpnessPercent = (prefs[sharpnessPercentKey] ?: defaults.sharpnessPercent).coerceIn(0, 100),
            upscaleEnabled = prefs[upscaleEnabledKey] ?: defaults.upscaleEnabled,
            smbPrefetchEnabled = prefs[prefetch] ?: defaults.smbPrefetchEnabled,
            scrubPreviewEnabled = prefs[preview] ?: defaults.scrubPreviewEnabled,
            activeAiModelId = prefs[activeAiModel]?.takeIf { it.isNotBlank() },
            aiStrengthPercent = (prefs[aiStrength] ?: defaults.aiStrengthPercent).coerceIn(0, 100),
            subtitleSize = prefs[subtitleSize].enumOr(defaults.subtitleSize),
            backgroundAudioEnabled = prefs[backgroundAudioEnabled] ?: defaults.backgroundAudioEnabled,
            matchRefreshRate = prefs[matchRefreshRateKey] ?: defaults.matchRefreshRate,
            decoderMode = prefs[decoderModeKey].enumOr(defaults.decoderMode),
            ffmpegVideoDecoderEnabled = prefs[ffmpegVideoDecoderEnabledKey] ?: defaults.ffmpegVideoDecoderEnabled,
            ffmpegAudioDecoderEnabled = prefs[ffmpegAudioDecoderEnabledKey] ?: defaults.ffmpegAudioDecoderEnabled,
            ffmpegReaderFallbackEnabled = prefs[ffmpegReaderFallbackEnabledKey] ?: defaults.ffmpegReaderFallbackEnabled,
            engineLoggingEnabled = prefs[engineLoggingEnabledKey] ?: defaults.engineLoggingEnabled,
            eqPreset = resolvedEqPreset,
            eqBandLevelsMb = prefs[eqBandLevelsKey].intListOr(resolvedEqPreset.bandLevelsMb),
            audioDelayMs = (prefs[audioDelayKey] ?: defaults.audioDelayMs).toSettingsDelayMs(),
            subtitleDelayMs = (prefs[subtitleDelayKey] ?: defaults.subtitleDelayMs).toSettingsDelayMs(),
            subtitleTextColorArgb = prefs[subtitleTextColorKey] ?: defaults.subtitleTextColorArgb,
            subtitleBgOpacity = (prefs[subtitleBgOpacityKey] ?: defaults.subtitleBgOpacity).coerceIn(0f, 1f),
            subtitleEdgeOutline = prefs[subtitleEdgeOutlineKey] ?: defaults.subtitleEdgeOutline,
            subtitleVerticalOffsetFraction = (prefs[subtitleVerticalOffsetKey] ?: defaults.subtitleVerticalOffsetFraction)
                .coerceIn(0f, 1f),
            homeFolderViewEnabled = prefs[homeFolderViewKey] ?: defaults.homeFolderViewEnabled,
            browserSortField = prefs[browserSortFieldKey]?.let { it.enumOr(BrowserSortField.NAME) },
            browserSortOrder = prefs[browserSortOrderKey].enumOr(defaults.browserSortOrder),
            librarySortField = (prefs[librarySortFieldKey] ?: prefs[browserSortFieldKey])
                ?.let { it.enumOr(BrowserSortField.NAME) },
            librarySortOrder = (prefs[librarySortOrderKey] ?: prefs[browserSortOrderKey])
                .enumOr(defaults.librarySortOrder),
            networkSortField = (prefs[networkSortFieldKey] ?: prefs[browserSortFieldKey])
                ?.let { it.enumOr(BrowserSortField.NAME) },
            networkSortOrder = (prefs[networkSortOrderKey] ?: prefs[browserSortOrderKey])
                .enumOr(defaults.networkSortOrder),
            libraryGroupMode = prefs[libraryGroupModeKey].enumOr(defaults.libraryGroupMode),
            libraryViewMode = prefs[libraryViewModeKey].enumOr(defaults.libraryViewMode),
            audioBoostDb = (prefs[audioBoostDbKey] ?: defaults.audioBoostDb).coerceIn(0, 15),
            gesturesEnabled = prefs[gesturesEnabledKey] ?: defaults.gesturesEnabled,
            resizeMode = prefs[resizeModeKey].enumOr(defaults.resizeMode),
            brightnessGestureEnabled = prefs[brightnessGestureEnabledKey] ?: defaults.brightnessGestureEnabled,
            volumeGestureEnabled = prefs[volumeGestureEnabledKey] ?: defaults.volumeGestureEnabled,
            volumeBoostGestureEnabled = prefs[volumeBoostGestureEnabledKey] ?: defaults.volumeBoostGestureEnabled,
            seekGestureEnabled = prefs[seekGestureEnabledKey] ?: defaults.seekGestureEnabled,
            doubleTapSeekEnabled = prefs[doubleTapSeekEnabledKey] ?: defaults.doubleTapSeekEnabled,
            pinchZoomEnabled = prefs[pinchZoomEnabledKey] ?: defaults.pinchZoomEnabled,
            longPressSpeedEnabled = prefs[longPressSpeedEnabledKey] ?: defaults.longPressSpeedEnabled,
            doubleTapSeekSeconds = (prefs[doubleTapSeekSecondsKey] ?: defaults.doubleTapSeekSeconds).coerceIn(1, 120),
            longPressSpeed = (prefs[longPressSpeedKey] ?: defaults.longPressSpeed).coerceIn(1f, 4f),
            seekSensitivity = resolvedSeekSensitivity,
            seekSensitivityPercent = resolvedSeekSensitivityPercent,
            tmdbArtworkEnabled = tmdbEnabled,
        )
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun setTheme(themeId: RcThemeId) = persistence.edit { it[theme] = themeId.name }
    override suspend fun setUiStyle(uiStyle: RcUiStyle) = persistence.edit { it[uiStyleKey] = uiStyle.name }
    override suspend fun setOrientationPreference(preference: OrientationPreference) =
        persistence.edit { it[orientation] = preference.name }
    override suspend fun setDefaultHdrPreference(preference: HdrModePreference) =
        persistence.edit { it[hdr] = preference.name }
    override suspend fun setHdrRemasterStrengthPercent(percent: Int) =
        persistence.edit { it[hdrRemasterStrengthKey] = percent.coerceIn(0, 100) }
    override suspend fun setSdrAlwaysOn(enabled: Boolean) = persistence.edit { it[sdrAlwaysOnKey] = enabled }
    override suspend fun setAiAlwaysOn(enabled: Boolean) = persistence.edit { it[aiAlwaysOnKey] = enabled }
    override suspend fun setVividEnabled(enabled: Boolean) = persistence.edit { it[vividEnabledKey] = enabled }
    override suspend fun setSharpenEnabled(enabled: Boolean) = persistence.edit { it[sharpenEnabledKey] = enabled }
    override suspend fun setSharpnessPercent(percent: Int) =
        persistence.edit { it[sharpnessPercentKey] = percent.coerceIn(0, 100) }
    override suspend fun setUpscaleEnabled(enabled: Boolean) = persistence.edit { it[upscaleEnabledKey] = enabled }
    override suspend fun setSmbPrefetchEnabled(enabled: Boolean) = persistence.edit { it[prefetch] = enabled }
    override suspend fun setScrubPreviewEnabled(enabled: Boolean) = persistence.edit { it[preview] = enabled }
    override suspend fun setActiveAiModelId(modelId: String?) = persistence.edit {
        if (modelId.isNullOrBlank()) it.remove(activeAiModel) else it[activeAiModel] = modelId
    }
    override suspend fun clearActiveAiModelIf(modelId: String) = persistence.edit {
        if (it[activeAiModel] == modelId) it.remove(activeAiModel)
    }
    override suspend fun setAiStrengthPercent(percent: Int) =
        persistence.edit { it[aiStrength] = percent.coerceIn(0, 100) }
    override suspend fun setSubtitleSize(preset: SubtitleSizePreset) =
        persistence.edit { it[subtitleSize] = preset.name }
    override suspend fun setBackgroundAudioEnabled(enabled: Boolean) =
        persistence.edit { it[backgroundAudioEnabled] = enabled }
    override suspend fun setMatchRefreshRate(enabled: Boolean) =
        persistence.edit { it[matchRefreshRateKey] = enabled }
    override suspend fun setDecoderMode(mode: DecoderMode) = persistence.edit { it[decoderModeKey] = mode.name }
    override suspend fun setFfmpegVideoDecoderEnabled(enabled: Boolean) =
        persistence.edit { it[ffmpegVideoDecoderEnabledKey] = enabled }
    override suspend fun setFfmpegAudioDecoderEnabled(enabled: Boolean) =
        persistence.edit { it[ffmpegAudioDecoderEnabledKey] = enabled }
    override suspend fun setFfmpegReaderFallbackEnabled(enabled: Boolean) =
        persistence.edit { it[ffmpegReaderFallbackEnabledKey] = enabled }
    override suspend fun setEngineLoggingEnabled(enabled: Boolean) =
        persistence.edit { it[engineLoggingEnabledKey] = enabled }
    override suspend fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int>) = persistence.edit {
        it[eqPresetKey] = preset.name
        it[eqBandLevelsKey] = bandLevelsMb.take(5).let { levels ->
            (levels + List(5 - levels.size.coerceAtMost(5)) { 0 }).joinToString(",")
        }
    }
    override suspend fun setAudioDelayMs(delayMs: Int) =
        persistence.edit { it[audioDelayKey] = delayMs.toSettingsDelayMs() }
    override suspend fun setSubtitleDelayMs(delayMs: Int) =
        persistence.edit { it[subtitleDelayKey] = delayMs.toSettingsDelayMs() }
    override suspend fun setSubtitleStyle(
        textColorArgb: Long,
        bgOpacity: Float,
        edgeOutline: Boolean,
        verticalOffsetFraction: Float,
    ) = persistence.edit {
        it[subtitleTextColorKey] = textColorArgb
        it[subtitleBgOpacityKey] = bgOpacity.coerceIn(0f, 1f)
        it[subtitleEdgeOutlineKey] = edgeOutline
        it[subtitleVerticalOffsetKey] = verticalOffsetFraction.coerceIn(0f, 1f)
    }
    override suspend fun setHomeFolderViewEnabled(enabled: Boolean) =
        persistence.edit { it[homeFolderViewKey] = enabled }
    override suspend fun setBrowserSorting(field: BrowserSortField, order: BrowserSortOrder) = persistence.edit {
        it[browserSortFieldKey] = field.name
        it[browserSortOrderKey] = order.name
    }

    override suspend fun setLibrarySorting(field: BrowserSortField, order: BrowserSortOrder) = persistence.edit {
        it[librarySortFieldKey] = field.name
        it[librarySortOrderKey] = order.name
    }

    override suspend fun setNetworkSorting(field: BrowserSortField, order: BrowserSortOrder) = persistence.edit {
        it[networkSortFieldKey] = field.name
        it[networkSortOrderKey] = order.name
    }

    override suspend fun setLibraryLayout(groupMode: BrowserGroupMode, viewMode: BrowserViewMode) = persistence.edit {
        it[libraryGroupModeKey] = groupMode.name
        it[libraryViewModeKey] = viewMode.name
    }
    override suspend fun setAudioBoostDb(db: Int) =
        persistence.edit { it[audioBoostDbKey] = db.coerceIn(0, 15) }
    override suspend fun setGesturesEnabled(enabled: Boolean) =
        persistence.edit { it[gesturesEnabledKey] = enabled }

    override suspend fun setResizeMode(mode: ResizeMode) =
        persistence.edit { it[resizeModeKey] = mode.name }
    override suspend fun setBrightnessGestureEnabled(enabled: Boolean) =
        persistence.edit { it[brightnessGestureEnabledKey] = enabled }
    override suspend fun setVolumeGestureEnabled(enabled: Boolean) =
        persistence.edit { it[volumeGestureEnabledKey] = enabled }
    override suspend fun setVolumeBoostGestureEnabled(enabled: Boolean) =
        persistence.edit { it[volumeBoostGestureEnabledKey] = enabled }
    override suspend fun setSeekGestureEnabled(enabled: Boolean) =
        persistence.edit { it[seekGestureEnabledKey] = enabled }
    override suspend fun setDoubleTapSeekEnabled(enabled: Boolean) =
        persistence.edit { it[doubleTapSeekEnabledKey] = enabled }
    override suspend fun setPinchZoomEnabled(enabled: Boolean) =
        persistence.edit { it[pinchZoomEnabledKey] = enabled }
    override suspend fun setLongPressSpeedEnabled(enabled: Boolean) =
        persistence.edit { it[longPressSpeedEnabledKey] = enabled }
    override suspend fun setDoubleTapSeekSeconds(seconds: Int) =
        persistence.edit { it[doubleTapSeekSecondsKey] = seconds.coerceIn(1, 120) }
    override suspend fun setLongPressSpeed(speed: Float) =
        persistence.edit { it[longPressSpeedKey] = speed.coerceIn(1f, 4f) }
    override suspend fun setSeekSensitivity(sensitivity: GestureSensitivity) =
        persistence.edit {
            it[seekSensitivityKey] = sensitivity.name
            it[seekSensitivityPercentKey] = sensitivity.defaultPercent
        }
    override suspend fun setSeekSensitivityPercent(percent: Int) =
        persistence.edit {
            val clamped = percent.coerceIn(25, 300)
            it[seekSensitivityPercentKey] = clamped
            it[seekSensitivityKey] = GestureSensitivity.nearestForPercent(clamped).name
        }

    override fun getTmdbApiKey(): String? = persistence.secret("tmdb_api_key")?.takeIf { it.isNotBlank() }

    override suspend fun setTmdbApiKey(apiKey: String?) = withContext(Dispatchers.IO) {
        tmdbKeyMutex.withLock {
            val cleanKey = apiKey?.trim()?.takeIf(String::isNotEmpty)
            if (cleanKey == null) {
                persistence.edit { it[tmdbArtworkEnabledKey] = false }
                persistence.putSecret("tmdb_api_key", null)
            } else {
                persistence.putSecret("tmdb_api_key", cleanKey)
                persistence.edit { it[tmdbArtworkEnabledKey] = true }
            }
        }
        Unit
    }

    override val resumePositionsFlow = persistence.data.map { it.longs(POSITION) }.distinctUntilChanged()
    override suspend fun saveResumePosition(videoId: String, positionMs: Long) =
        persistence.edit {
            val key = longPreferencesKey(POSITION + videoId)
            if (positionMs > 0L) it[key] = positionMs else it.remove(key)
        }

    override suspend fun getResumePosition(videoId: String) =
        persistence.data.first()[longPreferencesKey(POSITION + videoId)] ?: 0L

    private val recoveryShareIds = MutableStateFlow<Set<String>>(emptySet())
    val credentialReentryShareIds: StateFlow<Set<String>> = recoveryShareIds.asStateFlow()

    override val savedSharesFlow = persistence.data.ignoringPlaybackPositions().map { prefs ->
        val unavailable = linkedSetOf<String>()
        val shares = prefs.longs(ORDER).entries.sortedBy { it.value }.mapNotNull { (id, _) ->
            val token = prefs[stringPreferencesKey("token:$id")]
            val credentials = token?.let { stored ->
                runCatching { persistence.credentials(stored) }.getOrNull()
            }
            if (token == null || credentials == null) unavailable += id
            SmbShareConfig(
                id = id,
                displayName = prefs[stringPreferencesKey("display:$id")].orEmpty(),
                host = prefs[stringPreferencesKey("host:$id")].orEmpty(),
                shareName = prefs[stringPreferencesKey("share:$id")].orEmpty(),
                port = prefs[intPreferencesKey("port:$id")] ?: 445,
                username = credentials?.username.orEmpty(),
                password = credentials?.password.orEmpty(),
                domain = credentials?.domain.orEmpty(),
            )
        }
        recoveryShareIds.value = unavailable
        shares
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    // Publish a fresh token even for password-only edits. Retire the previous secret
    // only after DataStore has committed the new reference. Never overwrite unreadable
    // credentials with blanks during metadata-only saves.
    override suspend fun saveSmbShare(config: SmbShareConfig) = withContext(Dispatchers.IO) {
        val token = UUID.randomUUID().toString()
        val blankCredentials = config.username.isBlank() && config.password.isBlank() && config.domain.isBlank()
        var previous: String? = null
        var retired: String? = null
        var wroteNewToken = false
        try {
            persistence.edit { prefs ->
                val id = config.id
                previous = prefs[stringPreferencesKey("token:$id")]
                val preserveUnreadable = previous != null && blankCredentials &&
                    runCatching { persistence.credentials(previous!!) }.getOrNull() == null
                if (!preserveUnreadable) {
                    persistence.putCredentials(token, SmbCredentials(config.username, config.password, config.domain))
                    wroteNewToken = true
                    prefs[stringPreferencesKey("token:$id")] = token
                    retired = previous
                }
                if (previous == null) {
                    prefs[longPreferencesKey(ORDER + id)] = (prefs.longs(ORDER).values.maxOrNull() ?: 0L) + 1
                }
                prefs[stringPreferencesKey("display:$id")] = config.displayName
                prefs[stringPreferencesKey("host:$id")] = config.host
                prefs[stringPreferencesKey("share:$id")] = config.shareName
                prefs[intPreferencesKey("port:$id")] = config.port
            }
        } catch (error: Throwable) {
            if (wroteNewToken) runCatching { persistence.putCredentials(token, null) }
            throw error
        }
        retired?.let { persistence.putCredentials(it, null) }
        Unit
    }

    override suspend fun deleteSmbShare(shareId: String) = withContext(Dispatchers.IO) {
        var previous: String? = null
        persistence.edit { prefs ->
            previous = prefs.remove(stringPreferencesKey("token:$shareId"))
            prefs.remove(longPreferencesKey(ORDER + shareId))
            prefs.remove(stringPreferencesKey("display:$shareId"))
            prefs.remove(stringPreferencesKey("host:$shareId"))
            prefs.remove(stringPreferencesKey("share:$shareId"))
            prefs.remove(intPreferencesKey("port:$shareId"))
        }
        previous?.let { persistence.putCredentials(it, null) }
        Unit
    }
}
