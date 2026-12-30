package com.rcplayer.app.data.library

import com.rcplayer.app.core.contracts.PlaylistController
import com.rcplayer.app.core.model.PlaybackQueue
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class PlaylistManager(
    private val onNextItemChanged: (VideoItem?) -> Unit = {},
) : PlaylistController {
    private val queue = MutableStateFlow(PlaybackQueue())
    override val queueFlow = queue.asStateFlow()

    private fun publish(value: PlaybackQueue) {
        queue.value = value
        onNextItemChanged(peekNext())
    }

    @Synchronized
    override fun setQueue(items: List<VideoItem>, startIndex: Int) {
        val snapshot = items.toList()
        val index = if (snapshot.isEmpty()) -1 else startIndex.coerceIn(snapshot.indices)
        publish(PlaybackQueue(snapshot, index))
    }

    @Synchronized
    override fun enqueue(item: VideoItem) {
        val old = queue.value
        publish(old.copy(items = old.items + item, currentIndex = old.currentIndex.coerceAtLeast(0)))
    }

    @Synchronized
    override fun removeAt(index: Int) {
        val old = queue.value
        val removed = old.items.getOrNull(index) ?: return
        val remaining = old.items.toMutableList().apply { removeAt(index) }
        val current = if (index < old.currentIndex) old.currentIndex - 1
            else minOf(old.currentIndex, remaining.lastIndex)
        val failures = if (remaining.any { it.id == removed.id }) old.failedItemReasons
            else old.failedItemReasons - removed.id
        publish(PlaybackQueue(remaining, current, failures))
    }

    @Synchronized
    override fun next() = selectIndex(queue.value.currentIndex + 1)

    @Synchronized
    override fun previous() = selectIndex(queue.value.currentIndex - 1)

    @Synchronized
    override fun selectIndex(index: Int): VideoItem? {
        val old = queue.value
        val item = old.items.getOrNull(index) ?: return null
        publish(old.copy(currentIndex = index))
        return item
    }

    @Synchronized
    override fun markItemFailed(itemId: String, reason: String) {
        val old = queue.value
        queue.value = old.copy(failedItemReasons = old.failedItemReasons + (itemId to reason))
    }

    override fun peekNext() = queue.value.nextItem
}
