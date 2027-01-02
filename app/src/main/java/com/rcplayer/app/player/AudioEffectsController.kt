package com.rcplayer.app.player

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import com.rcplayer.app.core.model.EqPreset

data class AudioEffectsStatus(
    val eqApplied: Boolean,
    val boostApplied: Boolean,
)

class AudioEffectsController(private val context: Context) {
    private var sessionId: Int? = null
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var eqBandLevelsMb = EqPreset.FLAT.bandLevelsMb
    private var audioBoostDb = 0
    private var eqApplied = false
    private var boostApplied = false

    fun onAudioSessionIdChanged(audioSessionId: Int): AudioEffectsStatus {
        if (audioSessionId == sessionId) return status()
        releaseEffects()
        if (audioSessionId <= 0 || audioSessionId == AudioManager.AUDIO_SESSION_ID_GENERATE) return status()
        sessionId = audioSessionId
        equalizer = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
        applyEqualizer()
        applyAudioBoost()
        return status()
    }

    fun setEqPreset(preset: EqPreset, bandLevelsMb: List<Int> = preset.bandLevelsMb): AudioEffectsStatus {
        eqBandLevelsMb = bandLevelsMb.take(5).let { it + List(5 - it.size) { 0 } }
        applyEqualizer()
        return status()
    }

    fun setAudioBoostDb(db: Int): AudioEffectsStatus {
        audioBoostDb = db.coerceIn(0, 15)
        applyAudioBoost()
        return status()
    }

    fun status() = AudioEffectsStatus(eqApplied, boostApplied)

    fun release() {
        releaseEffects()
    }

    private fun applyEqualizer() {
        val effect = equalizer ?: run {
            eqApplied = false
            return
        }
        runCatching {
            val bandRange = effect.bandLevelRange
            val bandCount = effect.numberOfBands.toInt()
            if (bandRange.size < 2 || bandCount <= 0) {
                eqApplied = false
                return@runCatching
            }
            val levels = mapFiveBandsToDevice(
                eqBandLevelsMb,
                bandCount,
                bandRange[0].toInt(),
                bandRange[1].toInt(),
            )
            levels.forEachIndexed { band, level -> effect.setBandLevel(band.toShort(), level) }
            // A flat equaliser changes nothing but still runs on every sample and can keep the
            // audio off the low-power offload path, so it is only switched on when a band is set.
            effect.enabled = levels.any { it.toInt() != 0 }
            eqApplied = true
        }.onFailure {
            runCatching { effect.release() }
            if (equalizer === effect) equalizer = null
            eqApplied = false
        }
    }

    private fun applyAudioBoost() {
        val effect = loudnessEnhancer ?: run {
            boostApplied = false
            return
        }
        runCatching {
            effect.setTargetGain(audioBoostDb * 100)
            effect.enabled = audioBoostDb > 0
            boostApplied = true
        }.onFailure {
            runCatching { effect.release() }
            if (loudnessEnhancer === effect) loudnessEnhancer = null
            boostApplied = false
        }
    }

    private fun releaseEffects() {
        runCatching { equalizer?.enabled = false }
        runCatching { equalizer?.release() }
        runCatching { loudnessEnhancer?.enabled = false }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        loudnessEnhancer = null
        sessionId = null
        eqApplied = false
        boostApplied = false
    }

    companion object {
        fun mapFiveBandsToDevice(
            fiveBandMb: List<Int>,
            deviceBandCount: Int,
            minMb: Int,
            maxMb: Int,
        ): List<Short> {
            if (deviceBandCount <= 0) return emptyList()
            val orderedRange = minMb.coerceAtMost(maxMb)..maxMb.coerceAtLeast(minMb)
            return List(deviceBandCount) { deviceBand ->
                val sourcePosition = if (deviceBandCount == 1) 2f else deviceBand * 4f / (deviceBandCount - 1)
                val lowerIndex = sourcePosition.toInt().coerceIn(0, 4)
                val upperIndex = (lowerIndex + 1).coerceAtMost(4)
                val fraction = sourcePosition - lowerIndex
                val lower = fiveBandMb.getOrElse(lowerIndex) { 0 }
                val upper = fiveBandMb.getOrElse(upperIndex) { 0 }
                (lower + (upper - lower) * fraction).toInt().coerceIn(orderedRange).toShort()
            }
        }

        fun clampDelayMs(delayMs: Int): Int = delayMs.coerceIn(-5_000, 5_000)

        fun inspectSpatialAudio(context: Context): Pair<Boolean, Boolean> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false to false
            return runCatching {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    ?: return@runCatching false to false
                val spatializer = audioManager.spatializer
                val supported = spatializer.isAvailable &&
                    spatializer.immersiveAudioLevel != android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
                supported to (supported && spatializer.isEnabled)
            }.getOrDefault(false to false)
        }
    }
}
