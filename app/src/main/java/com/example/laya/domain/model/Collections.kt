package com.example.laya.domain.model

data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long = 0,
    val songCount: Int = 0,
    val artworkUri: String? = null,
    val year: Int = 0,
    val key: String = generateKey(id, title, artist)
) {
    companion object {
        fun generateKey(id: Long, title: String, artist: String): String {
            return if (id > 0) "id_$id" else "${title.trim().lowercase()}_${artist.trim().lowercase()}"
        }
    }
}

data class Artist(
    val id: Long,
    val name: String,
    val songCount: Int = 0,
    val albumCount: Int = 0,
    val artworkUri: String? = null,
    val isFollowed: Boolean = false,
    val key: String = if (id > 0) "id_$id" else name.trim().lowercase()
)

data class Playlist(
    val id: Long = 0,
    val name: String,
    val isSmart: Boolean = false,
    val smartType: SmartPlaylistType? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val songCount: Int = 0,
    val customCoverUri: String? = null,
    val isPinned: Boolean = false
)

enum class SmartPlaylistType {
    LIKED_SONGS,
    MOST_PLAYED,
    RECENTLY_ADDED,
    NEVER_PLAYED,
    NOT_PLAYED_LATELY
}
