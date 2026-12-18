package com.example.laya.domain.model

import java.security.MessageDigest

data class Song(
    val id: Long = 0,
    val mediaStoreId: Long = 0,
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
    val lyricsSyncOffsetMs: Long = 0,
    val storedKey: String? = null,
    val isAvailable: Boolean = true,
    val recordingId: String? = null,
    val catalogueLanguage: String? = null,
    val catalogueAlbumId: String? = null,
    val catalogueArtistId: String? = null,
    val downloadAllowed: Boolean = true
) {
    /** True strictly for eligible online catalogue tracks whose provider metadata allows downloading. */
    fun isDownloadPermitted(): Boolean =
        isOnline && isAvailable && downloadAllowed && stableSongKey.startsWith("jiosaavn:")
    /**
     * Generates a stable unique key across app restarts, rescans, and file moves.
     */
    val stableSongKey: String
        get() {
            storedKey?.let { return it }
            return if (isOnline && streamUrl != null) {
                // Online song keyed by stable online ID / URL hash
                val raw = "online_${title.trim().lowercase()}_${artist.trim().lowercase()}"
                sha256(raw)
            } else {
                // Local song hash of title + artist + duration + file size
                val raw = "${title.trim().lowercase()}_${artist.trim().lowercase()}_${durationMs / 1000}_$size"
                sha256(raw)
            }
        }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
