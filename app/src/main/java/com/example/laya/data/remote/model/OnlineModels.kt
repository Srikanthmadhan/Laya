package com.example.laya.data.remote.model

import com.example.laya.domain.model.Album
import com.example.laya.domain.model.Playlist
import com.example.laya.domain.model.Song
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class JioSaavnApiResponse<T>(
    val status: String? = null,
    val success: Boolean? = null,
    val message: String? = null,
    val data: T? = null
)

@Serializable
data class JioSaavnQualityUrl(
    val quality: String? = null,
    val url: String? = null,
    val link: String? = null
)

@Serializable
data class JioSaavnImage(
    val quality: String? = null,
    val url: String? = null,
    val link: String? = null
)

@Serializable
data class JioSaavnSongItem(
    val id: String? = null,
    val name: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val duration: String? = null,
    val year: String? = null,
    val language: String? = null,
    val genre: String? = null,
    val image: JsonElement? = null,
    val downloadUrl: JsonElement? = null,
    val album: JsonElement? = null,
    val artists: JsonElement? = null,
    val primaryArtists: String? = null
) {
    fun toDomainSong(preferredQualityKbps: Int = 320): Song {
        val songTitle = (title ?: name ?: "Unknown Song").cleanHtml()
        val artistName = (primaryArtists ?: parseArtists(artists) ?: subtitle ?: "Unknown Artist").cleanHtml()
        val albumName = parseAlbumName(album).cleanHtml()
        val durationSeconds = duration?.toLongOrNull() ?: 0L
        val songYear = year?.toIntOrNull() ?: 0
        val artwork = parseArtworkUrl(image)
        val stream = parseStreamUrl(downloadUrl, preferredQualityKbps)

        return Song(
            id = 0,
            mediaStoreId = 0,
            title = songTitle,
            artist = artistName,
            artistId = 0,
            album = albumName,
            albumId = 0,
            durationMs = durationSeconds * 1000L,
            path = "",
            contentUri = stream ?: "",
            dateAdded = System.currentTimeMillis() / 1000L,
            size = 0,
            trackNumber = 0,
            year = songYear,
            genre = genre ?: language ?: "Pop",
            mimeType = "audio/mp4",
            isLiked = false,
            isOnline = true,
            streamUrl = stream,
            artworkUri = artwork
        )
    }

    private fun parseAlbumName(elem: JsonElement?): String {
        if (elem == null) return "Single"
        return when (elem) {
            is JsonObject -> elem["name"]?.jsonPrimitive?.content ?: "Single"
            else -> elem.jsonPrimitive.content
        }
    }

    private fun parseArtists(elem: JsonElement?): String? {
        if (elem == null) return null
        return runCatching {
            when (elem) {
                is JsonObject -> {
                    elem["primary"]?.jsonArray?.joinToString(", ") {
                        it.jsonObject["name"]?.jsonPrimitive?.content ?: ""
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun parseArtworkUrl(elem: JsonElement?): String? {
        if (elem == null) return null
        return runCatching {
            when {
                elem is JsonObject -> elem["url"]?.jsonPrimitive?.content ?: elem["link"]?.jsonPrimitive?.content
                elem.isJsonArray() -> {
                    val arr = elem.jsonArray
                    // Pick the highest quality (last in array)
                    arr.lastOrNull()?.let { item ->
                        if (item is JsonObject) item["url"]?.jsonPrimitive?.content ?: item["link"]?.jsonPrimitive?.content
                        else item.jsonPrimitive.content
                    }
                }
                else -> elem.jsonPrimitive.content
            }
        }.getOrNull()
    }

    private fun parseStreamUrl(elem: JsonElement?, targetKbps: Int): String? {
        if (elem == null) return null
        return runCatching {
            if (elem.isJsonArray()) {
                val arr = elem.jsonArray
                var chosenUrl: String? = null
                var closestDiff = Int.MAX_VALUE
                for (item in arr) {
                    val obj = item.jsonObject
                    val qualityStr = obj["quality"]?.jsonPrimitive?.content ?: ""
                    val kbps = qualityStr.filter { it.isDigit() }.toIntOrNull() ?: 160
                    val diff = kotlin.math.abs(kbps - targetKbps)
                    if (diff < closestDiff) {
                        closestDiff = diff
                        chosenUrl = obj["url"]?.jsonPrimitive?.content ?: obj["link"]?.jsonPrimitive?.content
                    }
                }
                chosenUrl ?: arr.lastOrNull()?.jsonObject?.let { it["url"]?.jsonPrimitive?.content ?: it["link"]?.jsonPrimitive?.content }
            } else if (elem is JsonObject) {
                elem["url"]?.jsonPrimitive?.content ?: elem["link"]?.jsonPrimitive?.content
            } else {
                elem.jsonPrimitive.content
            }
        }.getOrNull()
    }

    private fun JsonElement.isJsonArray(): Boolean = runCatching { this.jsonArray; true }.getOrDefault(false)

    private fun String.cleanHtml(): String =
        this.replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#039;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
}

@Serializable
data class JioSaavnSearchData(
    val results: List<JioSaavnSongItem> = emptyList(),
    val total: Int? = null,
    val start: Int? = null
)
