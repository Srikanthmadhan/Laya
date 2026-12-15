package com.example.laya.playback.service

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.laya.data.remote.LayaOnlineTrack
import com.example.laya.playback.player.QueueDiffListener
import com.example.laya.playback.player.QueueItem
import com.example.laya.playback.player.RepeatMode

/** Applies queue commands on the player's application looper. */
@OptIn(UnstableApi::class)
internal class Media3QueueProjection(
    private val player: ExoPlayer,
    private val resolve: suspend (List<QueueItem>) -> List<MediaItem>
) : QueueDiffListener {
    private var closed = false

    fun close() {
        closed = true
    }

    override suspend fun onPlaylistReplaced(
        items: List<QueueItem>,
        startIndex: Int,
        positionMs: Long,
        autoPlay: Boolean
    ) {
        val resolved = resolve(items)
        if (closed) return
        if (!autoPlay || resolved.isEmpty()) player.pause()
        if (resolved.isEmpty()) {
            player.clearMediaItems()
        } else {
            val index = startIndex.coerceIn(resolved.indices)
            player.setMediaItems(resolved, index, positionMs)
            val deferredOnlineRestore = !autoPlay &&
                resolved[index].localConfiguration?.uri?.scheme == LayaOnlineTrack.SCHEME
            if (!deferredOnlineRestore) player.prepare()
            if (autoPlay) player.play()
        }
    }

    override suspend fun onMediaItemAdded(index: Int, item: QueueItem) {
        onMediaItemsAdded(index, listOf(item))
    }

    override suspend fun onMediaItemsAdded(index: Int, items: List<QueueItem>) {
        val resolved = resolve(items)
        if (!closed) player.addMediaItems(index, resolved)
    }

    override suspend fun onMediaItemRemoved(index: Int) {
        if (!closed) player.removeMediaItem(index)
    }

    override suspend fun onMediaItemsCleared(fromIndex: Int, count: Int) {
        if (!closed) player.removeMediaItems(fromIndex, fromIndex + count)
    }

    override suspend fun onMediaItemMoved(fromIndex: Int, toIndex: Int) {
        if (!closed) player.moveMediaItem(fromIndex, toIndex)
    }

    override suspend fun onUpcomingItemsReplaced(fromIndex: Int, items: List<QueueItem>) {
        if (closed) return
        // Move the existing entries. This preserves the current item's position and loaded media.
        val end = fromIndex + items.size
        val order = (fromIndex until end.coerceAtMost(player.mediaItemCount))
            .map { player.getMediaItemAt(it).mediaId }.toMutableList()
        if (order.size != items.size || order.toSet() != items.mapTo(mutableSetOf()) { it.queueItemId }) {
            val repaired = resolve(items)
            if (!closed) player.replaceMediaItems(fromIndex.coerceAtMost(player.mediaItemCount), player.mediaItemCount, repaired)
            return
        }
        for ((target, item) in items.withIndex()) {
            val source = order.indexOf(item.queueItemId)
            if (source != target) {
                player.moveMediaItem(fromIndex + source, fromIndex + target)
                order.add(target, order.removeAt(source))
            }
        }
    }

    override suspend fun onSeekToTrack(index: Int, positionMs: Long) {
        if (closed) return
        player.seekTo(index, positionMs)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    override fun onRepeatModeChanged(mode: RepeatMode) {
        if (!closed) {
            player.repeatMode = if (mode == RepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        }
    }
}
