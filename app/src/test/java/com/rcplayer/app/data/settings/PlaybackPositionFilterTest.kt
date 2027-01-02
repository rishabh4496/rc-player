package com.rcplayer.app.data.settings

import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionFilterTest {
    private val host = stringPreferencesKey("host:1")
    private val position = longPreferencesKey("position:a")

    @Test fun aMovedPlaybackPositionIsNotAChange() = runBlocking {
        val first = preferencesOf(host to "nas")
        val played = preferencesOf(host to "nas", position to 5_000L)
        val renamed = preferencesOf(host to "tv", position to 5_000L)
        assertEquals(listOf(first, renamed), flowOf(first, played, renamed).ignoringPlaybackPositions().toList())
    }
}
