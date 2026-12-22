package com.example.laya.playback.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlinx.serialization.Serializable

enum class QueueOrigin {
    USER,
    CONTEXT,
    AUTOPLAY
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

@Serializable
data class QueueItem(
    val queueItemId: String = UUID.randomUUID().toString(),
    val trackKey: String,
    val origin: QueueOrigin
)

internal data class RemovedQueueEntry(
    val item: QueueItem,
    val followingId: String?,
    val originalContextIndex: Int,
    val wasRejected: Boolean
)

internal data class QueueRemoval(val revision: Long, val entries: List<RemovedQueueEntry>)

data class QueueSnapshot(
    val items: List<QueueItem>,
    val currentIndex: Int,
    val currentItem: QueueItem?,
    val userQueue: List<QueueItem>,
    val contextQueue: List<QueueItem>,
    val autoplayQueue: List<QueueItem>,
    val history: List<QueueItem>,
    val isShuffle: Boolean,
    val repeatMode: RepeatMode,
    val isAutoplay: Boolean,
    val contextSourceTitle: String,
    val originalContextOrder: List<String>,
    val contextTrackKeys: List<String>,
    val sessionAnchor: String?,
    val rejectedTracks: Set<String>,
    val playedHistory: List<QueueItem> = emptyList()
)

interface QueueDiffListener {
    suspend fun onMediaItemAdded(index: Int, item: QueueItem) {}
    suspend fun onMediaItemsAdded(index: Int, items: List<QueueItem>) {}
    suspend fun onMediaItemRemoved(index: Int) {}
    suspend fun onMediaItemMoved(fromIndex: Int, toIndex: Int) {}
    suspend fun onMediaItemsCleared(fromIndex: Int, count: Int) {}
    suspend fun onUpcomingItemsReplaced(fromIndex: Int, items: List<QueueItem>) {
        onMediaItemsCleared(fromIndex, items.size)
        onMediaItemsAdded(fromIndex, items)
    }
    suspend fun onSeekToTrack(index: Int, positionMs: Long) {}
    suspend fun onPlaylistReplaced(items: List<QueueItem>, startIndex: Int, positionMs: Long, autoPlay: Boolean = true) {}
    fun onRepeatModeChanged(mode: RepeatMode) {}
}

fun interface AutoplayProvider {
    suspend fun provideSuggestions(currentTrackKey: String, excludedTrackKeys: Set<String>, count: Int): List<String>
}

data class AutoplayRequest(
    val anchorKey: String,
    val currentKey: String,
    val sessionKeys: List<String>,
    val upcomingKeys: List<String>,
    val excludedKeys: Set<String>,
    val count: Int
)

interface SessionAutoplayProvider : AutoplayProvider {
    suspend fun provideSuggestions(request: AutoplayRequest): List<String>

    override suspend fun provideSuggestions(currentTrackKey: String, excludedTrackKeys: Set<String>, count: Int): List<String> =
        provideSuggestions(AutoplayRequest(currentTrackKey, currentTrackKey, emptyList(), emptyList(), excludedTrackKeys, count))
}

/**
 * Pure Kotlin QueueEngine: single source of truth for all playback queue state.
 * Has ZERO Android dependencies to allow 100% JVM unit testing.
 */
class QueueEngine(
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val autoplayProvider: AutoplayProvider? = null,
    diffListener: QueueDiffListener? = null,
    private val onlineAutoplay: Boolean = false,
    private val suggestionAllowed: (String) -> Boolean = { true },
    private val recordingIdentity: (String) -> RecordingIdentity? = { null }
) {
    private val mutex = Mutex()
    internal var diffListener = diffListener
    private var resumePositionMs = 0L
    private var autoplayJob: Job? = null
    private var contextRevision = 0L
    private var clearedRecommendationsFor: String? = null
    // The single linear list: [played history..., current, upcoming...]
    private val items = mutableListOf<QueueItem>()
    private var currentIndex = -1

    private var isShuffle = false
    private var repeatMode = RepeatMode.OFF
    private var isAutoplay = !onlineAutoplay
    private var lastAttemptEntry: String? = null
    private var sessionAnchor: String? = null
    private val rejectedTracks = mutableSetOf<String>()
    private var contextSourceTitle = ""

    // Stores unshuffled order of original context items to restore on shuffle-off
    private val originalContextUpcoming = mutableListOf<QueueItem>()
    // Stores initial context track keys for repeat-all
    private val initialContextTrackKeys = mutableListOf<String>()
    // Tracks entries that actually entered active playback (excludes jumped-over items)
    private val playedEntryIds = linkedSetOf<String>()

    private val _snapshot = MutableStateFlow(computeSnapshot())
    val snapshot: StateFlow<QueueSnapshot> = _snapshot.asStateFlow()

    private suspend fun <T> mutate(command: suspend () -> T): T =
        withContext(dispatcher) { mutex.withLock { command() } }

    suspend fun attachProjection(
        projection: QueueDiffListener,
        savedEntryId: String? = null,
        savedPositionMs: Long = 0L,
        projectCurrent: Boolean = true,
        autoPlay: Boolean = false
    ) = mutate {
        diffListener = projection
        if (savedEntryId != null && items.getOrNull(currentIndex)?.queueItemId == savedEntryId) {
            resumePositionMs = savedPositionMs
        }
        projection.onRepeatModeChanged(repeatMode)
        if (projectCurrent) {
            projection.onPlaylistReplaced(items.toList(), currentIndex, resumePositionMs, autoPlay)
            checkAutoplayRefill()
        }
    }

    internal fun detachProjection(projection: QueueDiffListener) {
        if (diffListener === projection) {
            diffListener = null
            cancelRefill()
        }
    }

    internal suspend fun detachForSwitch(projection: QueueDiffListener) = mutate {
        detachProjection(projection)
    }

    private fun computeSnapshot(): QueueSnapshot {
        val current = if (currentIndex in items.indices) items[currentIndex] else null
        val historyItems = if (currentIndex > 0) items.subList(0, currentIndex).toList() else emptyList()
        val upcomingItems = if (currentIndex in items.indices && currentIndex + 1 < items.size) {
            items.subList(currentIndex + 1, items.size).toList()
        } else emptyList()

        val userList = upcomingItems.filter { it.origin == QueueOrigin.USER }
        val contextList = upcomingItems.filter { it.origin == QueueOrigin.CONTEXT }
        val autoplayList = upcomingItems.filter { it.origin == QueueOrigin.AUTOPLAY }
        val playedList = playedEntryIds.mapNotNull { id -> items.firstOrNull { it.queueItemId == id } }

        return QueueSnapshot(
            items = items.toList(),
            currentIndex = currentIndex,
            currentItem = current,
            userQueue = userList,
            contextQueue = contextList,
            autoplayQueue = autoplayList,
            history = historyItems,
            isShuffle = isShuffle,
            repeatMode = repeatMode,
            isAutoplay = isAutoplay,
            contextSourceTitle = contextSourceTitle,
            originalContextOrder = originalContextUpcoming.map { it.queueItemId },
            contextTrackKeys = initialContextTrackKeys.toList(),
            sessionAnchor = sessionAnchor,
            rejectedTracks = rejectedTracks.toSet(),
            playedHistory = playedList
        )
    }

    private fun publishSnapshot() {
        _snapshot.value = computeSnapshot()
    }

    /**
     * Start playing from a context (Album, Playlist, Folder) starting at [startIndex].
     * Replaces the previous automatic context while preserving manually queued USER items.
     */
    suspend fun setContext(
        trackKeys: List<String>,
        startIndex: Int,
        sourceTitle: String,
        autoPlay: Boolean = true,
        shuffle: Boolean = false
    ) = mutate {
        if (trackKeys.isEmpty()) return@mutate

        val rawValidIndex = startIndex.coerceIn(0, trackKeys.lastIndex)
        val selectedKey = trackKeys[rawValidIndex]
        val seen = mutableSetOf(selectedKey)
        val beforeKeys = mutableListOf<String>()
        for (i in 0 until rawValidIndex) {
            val key = trackKeys[i]
            if (seen.add(key)) beforeKeys.add(key)
        }
        val afterKeys = mutableListOf<String>()
        for (i in (rawValidIndex + 1) until trackKeys.size) {
            val key = trackKeys[i]
            if (seen.add(key)) afterKeys.add(key)
        }
        val dedupedKeys = beforeKeys + selectedKey + afterKeys
        val validIndex = beforeKeys.size

        val preservedUserItems = if (currentIndex in items.indices) {
            items.drop(currentIndex + 1).filter { it.origin == QueueOrigin.USER }
        } else {
            items.filter { it.origin == QueueOrigin.USER }
        }

        contextRevision++
        cancelRefill()
        clearedRecommendationsFor = null
        rejectedTracks.clear()
        playedEntryIds.clear()
        resumePositionMs = 0L
        items.clear()
        originalContextUpcoming.clear()
        initialContextTrackKeys.clear()
        initialContextTrackKeys.addAll(dedupedKeys)

        contextSourceTitle = sourceTitle
        sessionAnchor = selectedKey
        isShuffle = shuffle

        // Previous tracks before startIndex stay addressable for Skip Previous
        for (key in beforeKeys) {
            items.add(QueueItem(trackKey = key, origin = QueueOrigin.CONTEXT))
        }

        // Layer 1: Currently playing
        items.add(QueueItem(trackKey = selectedKey, origin = QueueOrigin.CONTEXT))
        currentIndex = validIndex

        // Layer 2: Preserved manually queued USER tracks
        items.addAll(preservedUserItems)

        // Layer 3: Upcoming Album/Playlist context
        val upcomingContext = mutableListOf<QueueItem>()
        for (key in afterKeys) {
            val item = QueueItem(trackKey = key, origin = QueueOrigin.CONTEXT)
            upcomingContext.add(item)
            originalContextUpcoming.add(item)
        }

        if (isShuffle) {
            upcomingContext.shuffle()
        }
        items.addAll(upcomingContext)

        publishSnapshot()
        diffListener?.onPlaylistReplaced(items.toList(), currentIndex, 0L, autoPlay)

        checkAutoplayRefill()
    }

    internal suspend fun markEntryPlayed(queueItemId: String) = mutate {
        if (items.any { it.queueItemId == queueItemId } && playedEntryIds.add(queueItemId)) {
            publishSnapshot()
        }
    }

    suspend fun setSingleTrack(trackKey: String, sourceTitle: String = "Selected track") =
        setContext(listOf(trackKey), 0, sourceTitle)

    /**
     * Play Next: insert at the FRONT of user queue (index currentIndex + 1).
     * The latest Play Next plays first (LIFO order among Play Next items).
     */
    suspend fun playNext(trackKey: String): QueueItem = mutate {
        val item = QueueItem(trackKey = trackKey, origin = QueueOrigin.USER)
        if (items.isEmpty()) return@mutate prepareFirstQueuedItem(item)
        removeUpcomingAutoplay(trackKey)
        val insertIndex = (currentIndex + 1).coerceIn(0, items.size)
        items.add(insertIndex, item)

        diffListener?.onMediaItemAdded(insertIndex, item)
        publishSnapshot()
        item
    }

    /**
     * Add to Queue: append at the END of user queue (after last USER item, before CONTEXT).
     */
    suspend fun addToQueue(trackKey: String): QueueItem = mutate {
        val item = QueueItem(trackKey = trackKey, origin = QueueOrigin.USER)
        if (items.isEmpty()) return@mutate prepareFirstQueuedItem(item)
        removeUpcomingAutoplay(trackKey)
        // Find position after the last upcoming USER item
        var insertIndex = currentIndex + 1
        while (insertIndex < items.size && items[insertIndex].origin == QueueOrigin.USER) {
            insertIndex++
        }
        items.add(insertIndex, item)

        diffListener?.onMediaItemAdded(insertIndex, item)
        publishSnapshot()
        item
    }

    private suspend fun prepareFirstQueuedItem(item: QueueItem): QueueItem {
        items.add(item)
        sessionAnchor = item.trackKey
        currentIndex = 0
        resumePositionMs = 0L
        publishSnapshot()
        diffListener?.onPlaylistReplaced(items.toList(), currentIndex, 0L, autoPlay = false)
        return item
    }

    /**
     * Jump to a queued item: target item becomes current.
     * Skipped items between old currentIndex and targetIndex become history.
     */
    suspend fun jumpTo(queueItemId: String) = mutate {
        val targetIndex = items.indexOfFirst { it.queueItemId == queueItemId }
        if (targetIndex != -1 && targetIndex != currentIndex) {
            currentIndex = targetIndex
            resumePositionMs = 0L
            diffListener?.onSeekToTrack(currentIndex, 0L)
            publishSnapshot()
            checkAutoplayRefill()
        }
    }

    /**
     * Skip Next.
     * Manual skip advances even if repeatMode == ONE.
     */
    suspend fun skipNext(
        allowed: () -> Boolean = { true },
        beforeAdvance: (String) -> Unit = {}
    ): Boolean {
        var from: String? = null
        var advanced = false
        val job = mutate {
            val current = items.getOrNull(currentIndex) ?: return@mutate null
            if (!allowed()) return@mutate null
            if (currentIndex + 1 < items.size || repeatMode == RepeatMode.ALL) {
                beforeAdvance(current.queueItemId)
                advanced = skipNextLocked()
                return@mutate null
            }
            if (!isAutoplay || clearedRecommendationsFor == current.queueItemId) return@mutate null
            from = current.queueItemId
            refillAutoplay(allowRepeatOne = true)
            autoplayJob
        }
        if (job == null) return advanced
        job.join()
        return mutate {
            val current = items.getOrNull(currentIndex) ?: return@mutate false
            if (!allowed() || from != current.queueItemId || currentIndex + 1 >= items.size) return@mutate false
            beforeAdvance(current.queueItemId)
            skipNextLocked()
        }
    }

    internal suspend fun skipFailedEntry(entryId: String, isCurrentInPlayer: () -> Boolean): Boolean = mutate {
        if (!isCurrentInPlayer() || items.getOrNull(currentIndex)?.queueItemId != entryId ||
            currentIndex + 1 >= items.size
        ) return@mutate false
        rejectedTracks += items[currentIndex].trackKey
        skipNextLocked()
    }

    internal suspend fun markUnavailable(entryId: String) = mutate {
        val current = items.getOrNull(currentIndex) ?: return@mutate
        if (current.queueItemId == entryId && rejectedTracks.add(current.trackKey)) publishSnapshot()
    }

    private suspend fun skipNextLocked(): Boolean {
        if (items.isEmpty() || currentIndex == -1) return false

        val nextIndex = currentIndex + 1
        if (nextIndex < items.size) {
            currentIndex = nextIndex
            resumePositionMs = 0L
            diffListener?.onSeekToTrack(currentIndex, 0L)
            publishSnapshot()
            checkAutoplayRefill()
            return true
        } else {
            // Reached end of items
            if (repeatMode == RepeatMode.ALL && initialContextTrackKeys.isNotEmpty()) {
                val toAdd = initialContextTrackKeys.map { QueueItem(trackKey = it, origin = QueueOrigin.CONTEXT) }
                val startIdx = items.size
                val upcomingList = toAdd.toMutableList()
                if (isShuffle) {
                    upcomingList.shuffle()
                }
                items.addAll(upcomingList)
                originalContextUpcoming.clear()
                originalContextUpcoming.addAll(toAdd)

                diffListener?.onMediaItemsAdded(startIdx, upcomingList)
                currentIndex = startIdx
                resumePositionMs = 0L
                diffListener?.onSeekToTrack(currentIndex, 0L)
                publishSnapshot()
                return true
            }

            checkAutoplayRefill()
            return false
        }
    }

    /**
     * Handle track completion naturally (ExoPlayer ended).
     */
    suspend fun onTerminalPlayback(queueItemId: String, shouldAdvance: () -> Boolean) {
        val refill = mutate {
            if (repeatMode == RepeatMode.ONE ||
                items.getOrNull(currentIndex)?.queueItemId != queueItemId || !shouldAdvance()) return@mutate null
            if (skipNextLocked() || !isAutoplay) return@mutate null
            autoplayJob
        }
        if (refill == null) return
        refill.join()
        mutate {
            if (items.getOrNull(currentIndex)?.queueItemId == queueItemId && shouldAdvance() &&
                currentIndex + 1 < items.size
            ) {
                skipNextLocked()
            }
        }
    }

    /** Media3 already advanced. Commit its identity without seeking a second time. */
    suspend fun onPlayerTransition(queueItemId: String, isCurrentInPlayer: () -> Boolean) = mutate {
        val target = items.indexOfFirst { it.queueItemId == queueItemId }
        if (target >= 0 && target != currentIndex && isCurrentInPlayer()) {
            currentIndex = target
            resumePositionMs = 0L
            publishSnapshot()
            checkAutoplayRefill()
        }
    }

    /**
     * Skip Previous.
     * If positionMs > 3000ms: restart current track.
     * Otherwise: go to previous item in history.
     */
    suspend fun skipPrevious(positionMs: Long): Boolean = mutate {
        if (items.isEmpty() || currentIndex == -1) return@mutate false

        resumePositionMs = 0L
        if (positionMs > 3000L) {
            diffListener?.onSeekToTrack(currentIndex, 0L)
            return@mutate true
        }

        if (currentIndex > 0) {
            currentIndex--
            diffListener?.onSeekToTrack(currentIndex, 0L)
            publishSnapshot()
            return@mutate true
        } else {
            diffListener?.onSeekToTrack(currentIndex, 0L)
            return@mutate true
        }
    }

    /**
     * Remove an upcoming item by queueItemId.
     */
    suspend fun remove(queueItemId: String): Boolean = mutate {
        val index = items.indexOfFirst { it.queueItemId == queueItemId }
        if (index != -1) {
            val wasCurrent = index == currentIndex
            val removed = items.removeAt(index)
            if (removed.origin == QueueOrigin.AUTOPLAY) rejectedTracks.add(removed.trackKey)
            originalContextUpcoming.removeAll { it.queueItemId == queueItemId }
            if (index < currentIndex) {
                currentIndex--
            } else if (index == currentIndex) {
                currentIndex = currentIndex.coerceAtMost(items.lastIndex)
                resumePositionMs = 0L
            }
            diffListener?.onMediaItemRemoved(index)
            if (wasCurrent && currentIndex >= 0) diffListener?.onSeekToTrack(currentIndex, 0L)
            publishSnapshot()
            checkAutoplayRefill()
            return@mutate true
        }
        return@mutate false
    }

    /** Only upcoming entries may be removed by a queue editing gesture. */
    internal suspend fun removeUpcoming(ids: Set<String>): QueueRemoval = mutate {
        val removed = items.withIndex().filter { it.index > currentIndex && it.value.queueItemId in ids }
            .map { (index, item) ->
                RemovedQueueEntry(item, items.getOrNull(index + 1)?.queueItemId,
                    originalContextUpcoming.indexOfFirst { it.queueItemId == item.queueItemId }, item.trackKey in rejectedTracks)
            }
        for (entry in removed.asReversed()) {
            val index = items.indexOfFirst { it.queueItemId == entry.item.queueItemId }
            items.removeAt(index)
            originalContextUpcoming.removeAll { it.queueItemId == entry.item.queueItemId }
            if (entry.item.origin == QueueOrigin.AUTOPLAY) rejectedTracks.add(entry.item.trackKey)
            diffListener?.onMediaItemRemoved(index)
        }
        if (removed.isNotEmpty()) {
            publishSnapshot()
            checkAutoplayRefill()
        }
        QueueRemoval(contextRevision, removed)
    }

    internal suspend fun undoRemoval(removal: QueueRemoval): Boolean = mutate {
        if (removal.revision != contextRevision || currentIndex < 0) return@mutate false
        var changed = false
        for (entry in removal.entries.asReversed()) {
            if (items.any { it.queueItemId == entry.item.queueItemId }) continue
            val following = items.indexOfFirst { it.queueItemId == entry.followingId }
            val sectionEnd = (currentIndex + 1 until items.size).firstOrNull {
                items[it].origin.ordinal > entry.item.origin.ordinal
            } ?: items.size
            val index = if (following > currentIndex && following <= sectionEnd &&
                items[following].origin.ordinal >= entry.item.origin.ordinal) following else sectionEnd
            items.add(index, entry.item)
            if (entry.originalContextIndex >= 0) {
                originalContextUpcoming.add(entry.originalContextIndex.coerceAtMost(originalContextUpcoming.size), entry.item)
            }
            if (!entry.wasRejected) rejectedTracks.remove(entry.item.trackKey)
            diffListener?.onMediaItemAdded(index, entry.item)
            changed = true
        }
        if (changed) publishSnapshot()
        changed
    }

    internal suspend fun undoInsertion(id: String): Boolean = mutate {
        val index = items.indexOfFirst { it.queueItemId == id }
        if (index < 0 || index < currentIndex || id in playedEntryIds) return@mutate false
        if (index == currentIndex && items.size != 1) return@mutate false
        items.removeAt(index)
        if (items.isEmpty()) {
            currentIndex = -1
            sessionAnchor = null
            resumePositionMs = 0L
            contextRevision++
            cancelRefill()
        }
        originalContextUpcoming.removeAll { it.queueItemId == id }
        diffListener?.onMediaItemRemoved(index)
        publishSnapshot()
        true
    }

    /** Move existing entries into the manual next/end region without creating duplicates. */
    internal suspend fun moveUpcoming(ids: Set<String>, next: Boolean): Boolean = mutate {
        val selected = items.withIndex().filter { it.index > currentIndex && it.value.queueItemId in ids }
        if (selected.isEmpty()) return@mutate false
        val moved = selected.map { it.value.copy(origin = QueueOrigin.USER) }
        for ((index, item) in selected.asReversed()) {
            items.removeAt(index)
            originalContextUpcoming.removeAll { it.queueItemId == item.queueItemId }
            diffListener?.onMediaItemRemoved(index)
        }
        var index = currentIndex + 1
        if (!next) while (index < items.size && items[index].origin == QueueOrigin.USER) index++
        items.addAll(index, moved)
        diffListener?.onMediaItemsAdded(index, moved)
        publishSnapshot()
        true
    }

    internal suspend fun reorderUpcoming(fromId: String, toId: String): Boolean = mutate {
        val from = items.indexOfFirst { it.queueItemId == fromId }
        val to = items.indexOfFirst { it.queueItemId == toId }
        if (from <= currentIndex || to <= currentIndex || from == to ||
            items[from].origin != items[to].origin) return@mutate false
        val moved = items.removeAt(from)
        items.add(to, moved)
        if (moved.origin == QueueOrigin.CONTEXT && !isShuffle) {
            originalContextUpcoming.clear()
            originalContextUpcoming.addAll(items.drop(currentIndex + 1).filter { it.origin == QueueOrigin.CONTEXT })
        }
        diffListener?.onMediaItemMoved(from, to)
        publishSnapshot()
        true
    }

    internal suspend fun clearUpcoming() = mutate {
        val start = currentIndex + 1
        if (start >= items.size) return@mutate
        contextRevision++
        cancelRefill()
        clearedRecommendationsFor = items.getOrNull(currentIndex)?.queueItemId
        val count = items.size - start
        items.subList(start, items.size).clear()
        originalContextUpcoming.clear()
        diffListener?.onMediaItemsCleared(start, count)
        publishSnapshot()
    }

    /**
     * Clear queue: clears ONLY upcoming USER items.
     */
    suspend fun clearUserQueue() = mutate {
        var idx = currentIndex + 1
        while (idx < items.size) {
            if (items[idx].origin == QueueOrigin.USER) {
                items.removeAt(idx)
                diffListener?.onMediaItemRemoved(idx)
            } else {
                idx++
            }
        }
        publishSnapshot()
        checkAutoplayRefill()
    }

    /**
     * Toggle Shuffle.
     * Reorders ONLY upcoming CONTEXT items, as full cycle no repeats.
     * Turning off restores original context order for remaining tracks. Never touches USER items.
     */
    suspend fun toggleShuffle(): Boolean = mutate {
        isShuffle = !isShuffle
        val upcomingContextIndices = items.indices.filter { it > currentIndex && items[it].origin == QueueOrigin.CONTEXT }

        if (upcomingContextIndices.isNotEmpty()) {
            val startIdx = upcomingContextIndices.first()
            val currentUpcomingContext = upcomingContextIndices.map { items[it] }

            val reordered = if (isShuffle) {
                currentUpcomingContext.shuffled()
            } else {
                // Restore original order for tracks that remain
                val remainingIds = currentUpcomingContext.map { it.queueItemId }.toSet()
                val original = originalContextUpcoming.filter { it.queueItemId in remainingIds }
                original + currentUpcomingContext.filter { it !in original }
            }

            upcomingContextIndices.zip(reordered).forEach { (index, item) ->
                items[index] = item
            }

            diffListener?.onUpcomingItemsReplaced(
                startIdx,
                items.subList(startIdx, upcomingContextIndices.last() + 1).toList()
            )
        }

        publishSnapshot()
        isShuffle
    }

    /**
     * Cycle Repeat mode: OFF -> ALL -> ONE -> OFF.
     */
    suspend fun cycleRepeat(): RepeatMode = mutate {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        diffListener?.onRepeatModeChanged(repeatMode)
        if (repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE) {
            contextRevision++
            cancelRefill()
            removeUpcomingAutoplay()
        } else if (repeatMode == RepeatMode.OFF) {
            checkAutoplayRefill()
        }
        publishSnapshot()
        repeatMode
    }

    /**
     * Toggle Autoplay.
     */
    suspend fun toggleAutoplay(): Boolean = mutate { applyAutoplay(!isAutoplay) }

    internal suspend fun setAutoplayEnabled(enabled: Boolean) = mutate {
        if (enabled != isAutoplay) applyAutoplay(enabled)
    }

    private suspend fun applyAutoplay(enabled: Boolean): Boolean {
        isAutoplay = enabled
        if (enabled) {
            clearedRecommendationsFor = null
            checkAutoplayRefill()
        } else {
            contextRevision++
            cancelRefill()
            removeUpcomingAutoplay()
        }
        publishSnapshot()
        return isAutoplay
    }

    internal suspend fun excludeSuggestion(trackKey: String) = mutate {
        rejectedTracks.add(trackKey)
        contextRevision++
        cancelRefill()
        removeUpcomingAutoplay(trackKey)
        publishSnapshot()
        checkAutoplayRefill()
    }

    internal suspend fun restoreSuggestion(trackKey: String) = mutate {
        if (rejectedTracks.remove(trackKey)) publishSnapshot()
        lastAttemptEntry = null
        checkAutoplayRefill()
    }

    private fun cancelRefill() {
        autoplayJob?.cancel()
        autoplayJob = null
        lastAttemptEntry = null
    }

    private fun sameRecording(first: String, second: String): Boolean =
        first == second || recordingIdentity(first)?.let { identity ->
            recordingIdentity(second)?.let(identity::matches)
        } == true

    private suspend fun removeUpcomingAutoplay(trackKey: String? = null, rememberRemoved: Boolean = false) {
        for (index in items.lastIndex downTo currentIndex + 1) {
            val item = items[index]
            if (item.origin == QueueOrigin.AUTOPLAY && (trackKey == null || sameRecording(item.trackKey, trackKey))) {
                if (rememberRemoved) rejectedTracks.add(item.trackKey)
                items.removeAt(index)
                diffListener?.onMediaItemRemoved(index)
            }
        }
    }

    suspend fun clearRecommendations() = mutate {
        contextRevision++
        cancelRefill()
        clearedRecommendationsFor = items.getOrNull(currentIndex)?.queueItemId
        removeUpcomingAutoplay(rememberRemoved = true)
        publishSnapshot()
    }

    suspend fun refreshRecommendations() = mutate {
        if (!isAutoplay || repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE) return@mutate
        contextRevision++
        cancelRefill()
        clearedRecommendationsFor = null
        removeUpcomingAutoplay(rememberRemoved = true)
        publishSnapshot()
        refillAutoplay()
    }

    /**
     * Reorder within a section (USER, CONTEXT, AUTOPLAY).
     */
    suspend fun reorderWithinSection(
        section: QueueOrigin,
        fromSectionIndex: Int,
        toSectionIndex: Int
    ): Boolean = mutate {
        val sectionIndices = items.indices.filter { it > currentIndex && items[it].origin == section }
        if (fromSectionIndex !in sectionIndices.indices || toSectionIndex !in sectionIndices.indices) {
            return@mutate false
        }

        val absFrom = sectionIndices[fromSectionIndex]
        val absTo = sectionIndices[toSectionIndex]

        val movedItem = items.removeAt(absFrom)
        items.add(absTo, movedItem)
        if (section == QueueOrigin.CONTEXT && !isShuffle) {
            originalContextUpcoming.clear()
            originalContextUpcoming.addAll(items.drop(currentIndex + 1).filter { it.origin == QueueOrigin.CONTEXT })
        }

        diffListener?.onMediaItemMoved(absFrom, absTo)
        publishSnapshot()
        true
    }

    /**
     * Save queue as playlist: returns track keys of current + all upcoming items.
     */
    fun getTracksForPlaylist(): List<String> {
        val state = snapshot.value
        return state.items.drop((state.currentIndex + 1).coerceAtLeast(0)).map { it.trackKey }
    }

    private fun checkAutoplayRefill() {
        if (!isAutoplay || repeatMode != RepeatMode.OFF || (onlineAutoplay && diffListener == null)) return
        val current = items.getOrNull(currentIndex) ?: return
        if (clearedRecommendationsFor == current.queueItemId) return
        if (autoplayJob?.isActive == true && lastAttemptEntry != current.queueItemId) cancelRefill()
        val upcoming = items.drop(currentIndex + 1)
        if (upcoming.count { it.origin != QueueOrigin.AUTOPLAY } <= 2 &&
            upcoming.count { it.origin == QueueOrigin.AUTOPLAY } < 6
        ) refillAutoplay()
    }

    private fun refillAutoplay(allowRepeatOne: Boolean = false) {
        val provider = autoplayProvider ?: return
        if (autoplayJob?.isActive == true || (onlineAutoplay && diffListener == null)) return
        val current = items.getOrNull(currentIndex) ?: return
        val anchor = sessionAnchor ?: current.trackKey
        if (anchor.startsWith(com.example.laya.data.remote.LayaOnlineTrack.KEY_PREFIX) != onlineAutoplay ||
            lastAttemptEntry == current.queueItemId
        ) return
        lastAttemptEntry = current.queueItemId
        val revision = contextRevision
        val upcoming = items.drop(currentIndex + 1)
        val needed = 12 - upcoming.count { it.origin == QueueOrigin.AUTOPLAY }
        if (needed <= 0) return
        val request = AutoplayRequest(
            anchor, current.trackKey, (playedEntryIds.mapNotNull { id -> items.firstOrNull { it.queueItemId == id }?.trackKey } + current.trackKey).takeLast(6),
            upcoming.filter { it.origin == QueueOrigin.AUTOPLAY }.map { it.trackKey },
            items.mapTo(rejectedTracks.toMutableSet()) { it.trackKey }, needed
        )
        autoplayJob = scope.launch {
            val suggestions = try {
                if (provider is SessionAutoplayProvider) provider.provideSuggestions(request)
                else provider.provideSuggestions(anchor, request.excludedKeys, needed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            mutate {
                if (revision != contextRevision || !isAutoplay || repeatMode == RepeatMode.ALL ||
                    (repeatMode == RepeatMode.ONE && !allowRepeatOne)
                ) return@mutate
                if (items.getOrNull(currentIndex)?.queueItemId != current.queueItemId) {
                    autoplayJob = null
                    checkAutoplayRefill()
                    return@mutate
                }
                val excluded = items.mapTo(rejectedTracks.toMutableSet()) { it.trackKey }
                val recordings = RecordingIndex(excluded.mapNotNull(recordingIdentity))
                val additions = suggestions.asSequence()
                    .filter { it.startsWith(com.example.laya.data.remote.LayaOnlineTrack.KEY_PREFIX) == onlineAutoplay }
                    .filter(suggestionAllowed)
                    .filter { key -> excluded.add(key) && recordingIdentity(key)?.let(recordings::add) != false }
                    .take(needed)
                    .map { QueueItem(trackKey = it, origin = QueueOrigin.AUTOPLAY) }.toList()
                if (additions.isNotEmpty()) {
                    val start = items.size
                    items.addAll(additions)
                    diffListener?.onMediaItemsAdded(start, additions)
                    publishSnapshot()
                }
                autoplayJob = null
            }
        }
    }

    internal suspend fun awaitAutoplay() {
        mutate { autoplayJob }?.join()
    }

    /**
     * Restore queue from persistence WITHOUT autoplaying.
     */
    suspend fun restoreFromPersistence(
        persistedItems: List<QueueItem>,
        savedCurrentIndex: Int,
        savedIsShuffle: Boolean,
        savedRepeatMode: RepeatMode,
        savedIsAutoplay: Boolean,
        savedSourceTitle: String,
        savedPositionMs: Long = 0L,
        savedOriginalContextOrder: List<String> = emptyList(),
        savedContextTrackKeys: List<String>? = null,
        savedAnchor: String? = null,
        savedRejectedTracks: Set<String> = emptySet()
    ) = mutate {
        contextRevision++
        cancelRefill()
        clearedRecommendationsFor = null
        rejectedTracks.clear()
        rejectedTracks.addAll(savedRejectedTracks)
        playedEntryIds.clear()
        resumePositionMs = savedPositionMs.coerceAtLeast(0L)
        items.clear()
        items.addAll(persistedItems)
        currentIndex = savedCurrentIndex.coerceIn(-1, items.lastIndex)
        isShuffle = savedIsShuffle
        repeatMode = savedRepeatMode
        isAutoplay = savedIsAutoplay
        contextSourceTitle = savedSourceTitle
        sessionAnchor = savedAnchor ?: items.firstOrNull()?.trackKey

        originalContextUpcoming.clear()
        val order = savedOriginalContextOrder.withIndex().associate { (index, id) -> id to index }
        val upcoming = items.drop(currentIndex + 1).filter { it.origin == QueueOrigin.CONTEXT }
        originalContextUpcoming.addAll(upcoming.sortedBy { order[it.queueItemId] ?: Int.MAX_VALUE })
        initialContextTrackKeys.clear()
        initialContextTrackKeys.addAll(
            savedContextTrackKeys ?: items.filter { it.origin == QueueOrigin.CONTEXT }.map { it.trackKey }
        )

        diffListener?.onRepeatModeChanged(repeatMode)
        diffListener?.onPlaylistReplaced(items.toList(), currentIndex, resumePositionMs, autoPlay = false)
        publishSnapshot()
    }
}
