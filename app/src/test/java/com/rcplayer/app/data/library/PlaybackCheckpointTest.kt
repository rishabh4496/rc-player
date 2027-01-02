package com.rcplayer.app.data.library

import org.junit.Assert.assertTrue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import android.content.ContentResolver
import android.content.SharedPreferences
import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.ui.library.TestSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** An in-memory preferences file that counts how often it is rewritten. */
private class MemoryPreferences : SharedPreferences {
    val values = mutableMapOf<String, Any?>()
    var writes = 0

    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getAll() = values
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private fun set(key: String, value: Any?) = apply { changes[key] = value }
        override fun putString(key: String, value: String?) = set(key, value)
        override fun putLong(key: String, value: Long) = set(key, value)
        override fun putInt(key: String, value: Int) = set(key, value)
        override fun putFloat(key: String, value: Float) = set(key, value)
        override fun putBoolean(key: String, value: Boolean) = set(key, value)
        override fun putStringSet(key: String, value: MutableSet<String>?) = set(key, value)
        override fun remove(key: String) = set(key, null)
        override fun clear() = apply { values.keys.forEach { changes[it] = null } }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            writes++
            changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
        }
    }
}

class PlaybackCheckpointTest {
    private val history = MemoryPreferences()
    private val playhead = MemoryPreferences()
    private val settings = TestSettings()
    private fun repository() = LocalLibraryRepositoryImpl(
        object : ContentResolver(null) {}, settings, history, playhead,
    )

    private fun video(id: String) = VideoItem(id, "Video $id", "file:///$id", MediaSourceType.LOCAL, 60_000)

    @Test fun playingTouchesNeitherHistoryNorResumePositions() = runBlocking {
        val library = repository()
        library.recordPlayback(video("a"), 0)
        val historyWrites = history.writes
        val positions = settings.resumePositionsFlow.value
        repeat(100) { library.checkpoint(video("a"), it * 3_000L) }
        assertEquals(historyWrites, history.writes)
        assertEquals(positions, settings.resumePositionsFlow.value)
        library.commitCheckpoint()
        assertEquals(historyWrites + 1, history.writes)
        assertEquals(297_000L, settings.getResumePosition("a"))
    }

    @Test fun aKilledSessionIsRecoveredByTheNextOne() = runBlocking {
        repository().checkpoint(video("a"), 12_000)
        val next = repository()
        next.commitCheckpoint()
        assertEquals(12_000L, settings.getResumePosition("a"))
        assertEquals(listOf("a"), next.recentVideosFlow.value.map { it.id })
    }

    @Test fun movingOnKeepsThePreviousVideosPosition() = runBlocking {
        val library = repository()
        library.checkpoint(video("a"), 30_000)
        library.recordPlayback(video("b"), 1_000)
        assertEquals(30_000L, settings.getResumePosition("a"))
        assertEquals(listOf("b", "a"), library.recentVideosFlow.value.map { it.id })
        // Nothing is left behind to overwrite the newer position later.
        library.commitCheckpoint()
        assertEquals(1_000L, settings.getResumePosition("b"))
        assertEquals(listOf("b", "a"), library.recentVideosFlow.value.map { it.id })
    }

    /** Holds dispatched work so the test can run it in the opposite order. */
    private class HeldDispatcher : CoroutineDispatcher() {
        private val held = mutableListOf<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            held += block
        }

        fun runNewestFirst() {
            while (held.isNotEmpty()) held.removeAt(held.lastIndex).run()
        }
    }

    @Test fun aSaveThatArrivesLateDoesNotUndoANewerOne() = runBlocking {
        val io = HeldDispatcher()
        val library = LocalLibraryRepositoryImpl(object : ContentResolver(null) {}, settings, history, playhead, io = io)
        launch(Dispatchers.Unconfined) { library.checkpoint(video("a"), 120_000) }
        launch(Dispatchers.Unconfined) { library.recordPlayback(video("a"), 125_000) }
        io.runNewestFirst()
        launch(Dispatchers.Unconfined) { library.commitCheckpoint() }
        io.runNewestFirst()
        assertEquals(125_000L, settings.getResumePosition("a"))
        assertTrue(playhead.values.isEmpty())
    }

    @Test fun historyFollowsAPickedVideoToItsNewId() {
        val watched = video("content://docs/7").copy(uri = "content://docs/7", lastPositionMs = 9_000, lastPlayedEpochMs = 20)
        val stale = video("content://media/7").copy(uri = "content://docs/7", lastPositionMs = 1_000, lastPlayedEpochMs = 10)
        val other = video("b").copy(lastPlayedEpochMs = 15)
        val resolved = video("content://media/7").copy(uri = "content://docs/7")
        val (history, moved) = adoptHistory(listOf(watched, other, stale), listOf(resolved))
        assertEquals(mapOf("content://docs/7" to "content://media/7"), moved)
        assertEquals(listOf("content://media/7", "b"), history.map { it.id })
        assertEquals(9_000L, history.first().lastPositionMs)
        assertTrue(adoptHistory(history, listOf(resolved)).second.isEmpty())
    }
}
