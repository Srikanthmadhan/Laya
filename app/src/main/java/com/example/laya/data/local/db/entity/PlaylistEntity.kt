package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.SmartPlaylistType

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val isSmart: Boolean = false,
    val smartType: String? = null,
    val customCoverUri: String? = null,
    val isPinned: Boolean = false
) {
    fun toDomain(songCount: Int = 0): Playlist = Playlist(
        id = id,
        name = name,
        isSmart = isSmart,
        smartType = smartType?.let { runCatching { SmartPlaylistType.valueOf(it) }.getOrNull() },
        createdAt = createdAt,
        songCount = songCount,
        customCoverUri = customCoverUri,
        isPinned = isPinned
    )
}

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songKey"],
    indices = [Index(value = ["playlistId"]), Index(value = ["songKey"])],
    foreignKeys = [ForeignKey(
        entity = PlaylistEntity::class,
        parentColumns = ["id"],
        childColumns = ["playlistId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class PlaylistSongCrossRef(
    val playlistId: Long,
    val songKey: String,
    val position: Int
)
