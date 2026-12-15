package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.laya.domain.model.Song

@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["stableSongKey"], unique = true),
        Index(value = ["mediaStoreId"]),
        Index(value = ["artist"]),
        Index(value = ["album"]),
        Index(value = ["genre"]),
        Index(value = ["isLiked"])
    ]
)
data class SongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaStoreId: Long = 0,
    val stableSongKey: String,
    val title: String,
    val artist: String,
    val artistId: Long = 0,
    val album: String,
    val albumId: Long = 0,
    val durationMs: Long = 0,
    val path: String = "",
    val contentUri: String = "",
    val dateAdded: Long = 0,
    val size: Long = 0,
    val trackNumber: Int = 0,
    val year: Int = 0,
    val genre: String = "Unknown",
    val mimeType: String = "audio/mpeg",
    val isLiked: Boolean = false,
    val isOnline: Boolean = false,
    val streamUrl: String? = null,
    val artworkUri: String? = null,
    val playCount: Int = 0,
    val lastPlayedTime: Long = 0,
    val lyricsSyncOffsetMs: Long = 0,
    val isHidden: Boolean = false,
    @ColumnInfo(defaultValue = "1") val isAvailable: Boolean = true
) {
    fun toDomain(): Song = Song(
        id = id,
        mediaStoreId = mediaStoreId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        path = path,
        contentUri = contentUri,
        dateAdded = dateAdded,
        size = size,
        trackNumber = trackNumber,
        year = year,
        genre = genre,
        mimeType = mimeType,
        isLiked = isLiked,
        isOnline = isOnline,
        streamUrl = streamUrl,
        artworkUri = artworkUri,
        playCount = playCount,
        lyricsSyncOffsetMs = lyricsSyncOffsetMs,
        storedKey = stableSongKey,
        isAvailable = isAvailable
    )

    companion object {
        fun fromDomain(song: Song, lastPlayedTime: Long = 0, isHidden: Boolean = false): SongEntity = SongEntity(
            id = song.id,
            mediaStoreId = song.mediaStoreId,
            stableSongKey = song.stableSongKey,
            title = song.title,
            artist = song.artist,
            artistId = song.artistId,
            album = song.album,
            albumId = song.albumId,
            durationMs = song.durationMs,
            path = song.path,
            contentUri = song.contentUri,
            dateAdded = song.dateAdded,
            size = song.size,
            trackNumber = song.trackNumber,
            year = song.year,
            genre = song.genre,
            mimeType = song.mimeType,
            isLiked = song.isLiked,
            isOnline = song.isOnline,
            streamUrl = song.streamUrl,
            artworkUri = song.artworkUri,
            playCount = song.playCount,
            lastPlayedTime = lastPlayedTime,
            lyricsSyncOffsetMs = song.lyricsSyncOffsetMs,
            isHidden = isHidden,
            isAvailable = song.isAvailable
        )
    }
}
