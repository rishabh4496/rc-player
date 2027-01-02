package com.rcplayer.app.data.library

import com.rcplayer.app.core.contracts.PlaylistController
import com.rcplayer.app.core.model.PlaybackQueue
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class PlaylistManager(
    private val onNextItemChanged: (VideoItem?) -> Unit = {},
) : PlaylistController {
    private val lock = Any()
    private val queue = MutableStateFlow(PlaybackQueue())
    override val queueFlow = queue.asStateFlow()

    /** Counts whole-queue replacements, as opposed to entries being added or removed. */
    @Volatile var replacements = 0
        private set

    private fun updateAndNotify(transform: (PlaybackQueue) -> PlaybackQueue): Pair<PlaybackQueue, VideoItem?> {
        val next: VideoItem?
        val updated: PlaybackQueue
        synchronized(lock) {
            updated = transform(queue.value)
            queue.value = updated
            next = updated.nextItem
        }
        onNextItemChanged(next)
        return updated to next
    }

    override fun setQueue(items: List<VideoItem>, startIndex: Int) {
        val snapshot = items.toList()
        val index = if (snapshot.isEmpty()) -1 else startIndex.coerceIn(snapshot.indices)
        updateAndNotify {
            replacements++
            PlaybackQueue(snapshot, index)
        }
    }

    override fun enqueue(item: VideoItem) {
        updateAndNotify { old ->
            old.copy(items = old.items + item, currentIndex = old.currentIndex.coerceAtLeast(0))
        }
    }

    override fun removeAt(index: Int) {
        var changed = false
        val next: VideoItem?
        synchronized(lock) {
            val old = queue.value
            val removed = old.items.getOrNull(index) ?: return
            val remaining = old.items.toMutableList().apply { removeAt(index) }
            val current = if (index < old.currentIndex) old.currentIndex - 1
                else minOf(old.currentIndex, remaining.lastIndex)
            val failures = if (remaining.any { it.id == removed.id }) old.failedItemReasons
                else old.failedItemReasons - removed.id
            val updated = PlaybackQueue(remaining, current, failures)
            queue.value = updated
            next = updated.nextItem
            changed = true
        }
        if (changed) onNextItemChanged(next)
    }

    override fun next(): VideoItem? {
        val target = synchronized(lock) { queue.value.currentIndex + 1 }
        return selectIndex(target)
    }

    override fun previous(): VideoItem? {
        val target = synchronized(lock) { queue.value.currentIndex - 1 }
        return selectIndex(target)
    }

    override fun selectIndex(index: Int): VideoItem? {
        var selected: VideoItem? = null
        var next: VideoItem? = null
        synchronized(lock) {
            val old = queue.value
            val item = old.items.getOrNull(index) ?: return null
            val updated = old.copy(currentIndex = index)
            queue.value = updated
            selected = item
            next = updated.nextItem
        }
        onNextItemChanged(next)
        return selected
    }

    override fun markItemFailed(itemId: String, reason: String) {
        synchronized(lock) {
            val old = queue.value
            queue.value = old.copy(failedItemReasons = old.failedItemReasons + (itemId to reason))
        }
    }

    override fun clearItemFailed(itemId: String) {
        synchronized(lock) {
            val old = queue.value
            if (itemId in old.failedItemReasons) {
                queue.value = old.copy(failedItemReasons = old.failedItemReasons - itemId)
            }
        }
    }

    override fun peekNext() = queue.value.nextItem
}
