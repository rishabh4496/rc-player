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
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.EqPreset
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.core.model.SubtitleSizePreset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
}

class InMemorySettingsPersistence : SettingsPersistence {
    private val state = MutableStateFlow(emptyPreferences())
    private val lock = Mutex()
    private val secrets = ConcurrentHashMap<String, SmbCredentials>()
    override val data: Flow<Preferences> = state

    override suspend fun edit(block: (MutablePreferences) -> Unit) {
        lock.withLock { state.value = state.value.toMutablePreferences().also(block).toPreferences() }
    }

    override fun credentials(key: String) = secrets[key]

    override fun putCredentials(key: String, value: SmbCredentials?) {
        if (value == null) secrets.remove(key) else secrets[key] = value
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
            pending.forEach { (key, value) -> editor.putString(key, value as String) }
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
private val decoderModeKey = stringPreferencesKey("decoder_mode")
private val eqPresetKey = stringPreferencesKey("eq_preset")
private val eqBandLevelsKey = stringPreferencesKey("eq_band_levels_mb")
private val audioDelayKey = intPreferencesKey("audio_delay_ms")
private val subtitleDelayKey = intPreferencesKey("subtitle_delay_ms")
private val subtitleTextColorKey = longPreferencesKey("subtitle_text_color_argb")
private val subtitleBgOpacityKey = floatPreferencesKey("subtitle_bg_opacity")
private val subtitleEdgeOutlineKey = booleanPreferencesKey("subtitle_edge_outline")
private val subtitleVerticalOffsetKey = floatPreferencesKey("subtitle_vertical_offset_fraction")
private val homeFolderViewKey = booleanPreferencesKey("home_folder_view_enabled")
private const val POSITION = "position:"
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

    override val settingsFlow = persistence.data.map { prefs ->
        val defaults = PlayerSettings()
        PlayerSettings(
            themeId = prefs[theme].enumOr(defaults.themeId),
            uiStyle = prefs[uiStyleKey].enumOr(defaults.uiStyle),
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
            decoderMode = prefs[decoderModeKey].enumOr(defaults.decoderMode),
            eqPreset = prefs[eqPresetKey].enumOr(defaults.eqPreset),
            eqBandLevelsMb = prefs[eqBandLevelsKey].intListOr(defaults.eqBandLevelsMb),
            audioDelayMs = (prefs[audioDelayKey] ?: defaults.audioDelayMs).toSettingsDelayMs(),
            subtitleDelayMs = (prefs[subtitleDelayKey] ?: defaults.subtitleDelayMs).toSettingsDelayMs(),
            subtitleTextColorArgb = prefs[subtitleTextColorKey] ?: defaults.subtitleTextColorArgb,
            subtitleBgOpacity = (prefs[subtitleBgOpacityKey] ?: defaults.subtitleBgOpacity).coerceIn(0f, 1f),
            subtitleEdgeOutline = prefs[subtitleEdgeOutlineKey] ?: defaults.subtitleEdgeOutline,
            subtitleVerticalOffsetFraction = (prefs[subtitleVerticalOffsetKey] ?: defaults.subtitleVerticalOffsetFraction)
                .coerceIn(0f, 1f),
            homeFolderViewEnabled = prefs[homeFolderViewKey] ?: defaults.homeFolderViewEnabled,
        )
    }.distinctUntilChanged()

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
    override suspend fun setDecoderMode(mode: DecoderMode) = persistence.edit { it[decoderModeKey] = mode.name }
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

    override val resumePositionsFlow = persistence.data.map { it.longs(POSITION) }.distinctUntilChanged()
    override suspend fun saveResumePosition(videoId: String, positionMs: Long) =
        persistence.edit { it[longPreferencesKey(POSITION + videoId)] = positionMs }

    override suspend fun getResumePosition(videoId: String) =
        persistence.data.first()[longPreferencesKey(POSITION + videoId)] ?: 0L

    override val savedSharesFlow = persistence.data.map { prefs ->
        prefs.longs(ORDER).entries.sortedBy { it.value }.mapNotNull { (id, _) ->
            val token = prefs[stringPreferencesKey("token:$id")] ?: return@mapNotNull null
            val credentials = persistence.credentials(token) ?: return@mapNotNull null
            SmbShareConfig(
                id = id,
                displayName = prefs[stringPreferencesKey("display:$id")].orEmpty(),
                host = prefs[stringPreferencesKey("host:$id")].orEmpty(),
                shareName = prefs[stringPreferencesKey("share:$id")].orEmpty(),
                port = prefs[intPreferencesKey("port:$id")] ?: 445,
                username = credentials.username,
                password = credentials.password,
                domain = credentials.domain,
            )
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    // Publish a fresh token even for password-only edits. Retire the previous secret
    // only after DataStore has committed the new reference.
    override suspend fun saveSmbShare(config: SmbShareConfig) = withContext(Dispatchers.IO) {
        val token = UUID.randomUUID().toString()
        var previous: String? = null
        persistence.edit { prefs ->
            val id = config.id
            previous = prefs[stringPreferencesKey("token:$id")]
            persistence.putCredentials(token, SmbCredentials(config.username, config.password, config.domain))
            if (previous == null) {
                prefs[longPreferencesKey(ORDER + id)] = (prefs.longs(ORDER).values.maxOrNull() ?: 0L) + 1
            }
            prefs[stringPreferencesKey("token:$id")] = token
            prefs[stringPreferencesKey("display:$id")] = config.displayName
            prefs[stringPreferencesKey("host:$id")] = config.host
            prefs[stringPreferencesKey("share:$id")] = config.shareName
            prefs[intPreferencesKey("port:$id")] = config.port
        }
        previous?.let { persistence.putCredentials(it, null) }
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
