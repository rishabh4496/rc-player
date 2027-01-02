package com.rcplayer.app.player

import com.rcplayer.app.core.model.EngineLogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackEngineLoggerTest {
    @Test fun disabledLoggerIgnoresEventsUntilEnabled() {
        var clock = 1_000L
        val logger = PlaybackEngineLogger(maxEntries = 10, clockMs = { clock }, emitToLogcat = false)

        assertFalse(logger.isEnabled)
        logger.info("Video", "should be ignored")
        assertTrue(logger.entries.value.isEmpty())

        logger.setEnabled(true)
        assertTrue(logger.isEnabled)
        assertEquals(1, logger.entries.value.size)

        clock = 2_000L
        logger.fallback("Fallback", "Retrying with FFmpeg reader")
        clock = 3_000L
        logger.error("Playback", "Decoder init failed")

        val entries = logger.entries.value
        assertEquals(3, entries.size)
        assertEquals(EngineLogLevel.FALLBACK, entries[1].level)
        assertEquals(EngineLogLevel.ERROR, entries[2].level)
        assertEquals("Decoder init failed", entries[2].message)
    }

    @Test fun ringBufferBoundsSizeAndExportFormatsHeaderAndEntries() {
        var clock = 10_000L
        val logger = PlaybackEngineLogger(maxEntries = 3, clockMs = { clock++ }, emitToLogcat = false)
        logger.setEnabled(true)
        logger.info("A", "first")
        logger.warn("B", "second")
        logger.error("C", "third")

        val entries = logger.entries.value
        assertEquals(3, entries.size)
        assertEquals(listOf("first", "second", "third"), entries.map { it.message })

        val exported = logger.exportText("RC Player Test Header")
        assertTrue(exported.startsWith("RC Player Test Header"))
        assertTrue(exported.contains("[INFO] A: first"))
        assertTrue(exported.contains("[WARN] B: second"))
        assertTrue(exported.contains("[ERROR] C: third"))

        logger.clear()
        assertTrue(logger.entries.value.isEmpty())
    }
}
