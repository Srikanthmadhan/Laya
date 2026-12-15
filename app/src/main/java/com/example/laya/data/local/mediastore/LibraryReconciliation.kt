package com.example.laya.data.local.mediastore

import com.example.laya.data.local.db.entity.SongEntity

internal data class LibraryChanges(
    val indexed: List<SongEntity>,
    val unavailableIds: List<Long>
)

/** Retains database identities and user fields independently of MediaStore metadata. */
internal fun reconcileLibrary(existing: List<SongEntity>, inventory: AudioInventory): LibraryChanges {
    val byUri = existing.groupBy { it.contentUri }
    val byLegacyLocation = existing.filter { volumeOf(it.contentUri) == "external" && it.path.isNotBlank() }
        .groupBy { it.mediaStoreId to it.path }
    val matchedIds = mutableSetOf<Long>()
    val indexed = inventory.songs.distinctBy { it.contentUri }.mapNotNull { scanned ->
        val previous = byUri[scanned.contentUri].orEmpty().firstOrNull {
            it.dateAdded == scanned.dateAdded && it.id !in matchedIds
        } ?: byLegacyLocation[scanned.mediaStoreId to scanned.path].orEmpty().singleOrNull {
            it.dateAdded == scanned.dateAdded && it.id !in matchedIds
        }
        if (previous != null) matchedIds += previous.id
        val merged = scanned.copy(
            id = previous?.id ?: 0L,
            storedKey = previous?.stableSongKey ?: "mediastore:${scanned.contentUri}:${scanned.dateAdded}",
            isLiked = previous?.isLiked ?: false,
            playCount = previous?.playCount ?: 0,
            lyricsSyncOffsetMs = previous?.lyricsSyncOffsetMs ?: 0L
        )
        SongEntity.fromDomain(merged, previous?.lastPlayedTime ?: 0L, previous?.isHidden ?: false)
            .takeUnless { it == previous }
    }
    val unavailable = existing.filter { it.isAvailable && it.id !in matchedIds }
        .filter { indexedVolume(it, inventory.completedVolumes) }
        .map { it.id }
    return LibraryChanges(indexed, unavailable)
}

private fun volumeOf(uri: String): String =
    uri.removePrefix("content://media/").substringBefore('/')

private fun indexedVolume(song: SongEntity, completedVolumes: Set<String>): Boolean {
    val volume = volumeOf(song.contentUri)
    if (volume in completedVolumes) return true
    if (volume != "external") return false

    // Old scans used the aggregate Uri for local volumes on Android 10 and later.
    val legacyVolume = when {
        song.path.startsWith("/storage/emulated/") -> "external_primary"
        song.path.startsWith("/storage/") -> song.path.removePrefix("/storage/").substringBefore('/')
        else -> return false
    }
    return completedVolumes.any { it.equals(legacyVolume, ignoreCase = true) }
}
