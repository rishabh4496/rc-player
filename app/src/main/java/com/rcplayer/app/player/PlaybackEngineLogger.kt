package com.rcplayer.app.player

import android.util.Log
import com.rcplayer.app.core.model.EngineLogEntry
import com.rcplayer.app.core.model.EngineLogLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bounded, thread-safe diagnostics buffer for playback engine and decoder events.
 * Recording is off by default so normal playback incurs zero allocation overhead.
 */
class PlaybackEngineLogger(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val emitToLogcat: Boolean = true,
) {
    private val enabledFlag = AtomicBoolean(false)
    private val nextId = AtomicLong(1L)
    private val lock = Any()
    private val ring = ArrayDeque<EngineLogEntry>(maxEntries.coerceAtLeast(1))
    private val _entries = MutableStateFlow<List<EngineLogEntry>>(emptyList())
    val entries: StateFlow<List<EngineLogEntry>> = _entries.asStateFlow()

    val isEnabled: Boolean
        get() = enabledFlag.get()

    fun setEnabled(enabled: Boolean) {
        val previous = enabledFlag.getAndSet(enabled)
        if (enabled && !previous) {
            recordInternal(EngineLogLevel.INFO, "Engine", "Engine & decoder logging enabled")
        }
    }

    fun info(category: String, message: String) = record(EngineLogLevel.INFO, category, message)
    fun fallback(category: String, message: String) = record(EngineLogLevel.FALLBACK, category, message)
    fun warn(category: String, message: String) = record(EngineLogLevel.WARN, category, message)
    fun error(category: String, message: String) = record(EngineLogLevel.ERROR, category, message)

    fun record(level: EngineLogLevel, category: String, message: String) {
        if (!enabledFlag.get()) return
        recordInternal(level, category, message)
    }

    private fun recordInternal(level: EngineLogLevel, category: String, message: String) {
        val entry = EngineLogEntry(
            id = nextId.getAndIncrement(),
            timestampMs = clockMs(),
            level = level,
            category = category,
            message = message,
        )
        synchronized(lock) {
            if (ring.size >= maxEntries.coerceAtLeast(1)) {
                ring.removeFirst()
            }
            ring.addLast(entry)
            _entries.value = ring.toList()
        }
        if (emitToLogcat) {
            runCatching {
                val text = "[$category] $message"
                when (level) {
                    EngineLogLevel.INFO -> Log.i(LOG_TAG, text)
                    EngineLogLevel.FALLBACK -> Log.i(LOG_TAG, "FALLBACK $text")
                    EngineLogLevel.WARN -> Log.w(LOG_TAG, text)
                    EngineLogLevel.ERROR -> Log.e(LOG_TAG, text)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            ring.clear()
            _entries.value = emptyList()
        }
    }

    fun exportText(header: String? = null): String {
        val snapshot = _entries.value
        val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
        return buildString {
            if (!header.isNullOrBlank()) {
                appendLine(header)
                appendLine("---")
            }
            if (snapshot.isEmpty()) {
                append("No engine events captured.")
            } else {
                snapshot.forEachIndexed { index, entry ->
                    if (index > 0) appendLine()
                    append(formatter.format(Date(entry.timestampMs)))
                    append(" [")
                    append(entry.level.tag)
                    append("] ")
                    append(entry.category)
                    append(": ")
                    append(entry.message)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 250
        private const val LOG_TAG = "RcEngine"
    }
}
