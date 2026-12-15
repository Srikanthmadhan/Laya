package com.example.laya.data.local.mediastore

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.example.laya.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

internal data class AudioInventory(
    val songs: List<Song>,
    val completedVolumes: Set<String>,
    val requestedVolumes: Set<String>
)

@Singleton
class MediaStoreScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val supportedMimeTypes = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/flac",
        "audio/x-flac",
        "audio/wav",
        "audio/x-wav",
        "audio/aac",
        "audio/mp4",
        "audio/m4a",
        "audio/ogg",
        "audio/x-ogg",
        "audio/alac", "audio/opus", "audio/aiff", "audio/x-aiff", "audio/wave"
    )

    private val supportedExtensions = setOf(
        "mp3", "flac", "wav", "aac", "ogg", "oga", "m4a", "alac", "opus", "aif", "aiff"
    )

    @OptIn(FlowPreview::class)
    internal fun changes() = callbackFlow {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        trySend(Unit)
        try {
            resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.debounce(400L)

    internal suspend fun scanAudio(
        excludedFolders: Set<String> = emptySet(),
        minDurationSec: Int = 30,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): AudioInventory = withContext(Dispatchers.IO) {
        val volumes = mountedVolumes()
        if (!hasAudioAccess()) return@withContext AudioInventory(emptyList(), emptySet(), volumes)
        val scannedByVolume = volumes.mapNotNull { volume ->
            val collection = MediaStore.Audio.Media.getContentUri(volume)
            scanVolume(collection, excludedFolders, minDurationSec, onProgress)?.let { volume to it }
        }.toMap()
        if (!hasAudioAccess()) return@withContext AudioInventory(emptyList(), emptySet(), volumes)
        val stillMounted = mountedVolumes()
        val completed = scannedByVolume.filterKeys { it in stillMounted }
        AudioInventory(completed.values.flatten(), completed.keys, volumes)
    }

    private fun mountedVolumes(): Set<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context)
        } else {
            setOf("external")
        }

    private fun hasAudioAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    private suspend fun scanVolume(
        collection: Uri,
        excludedFolders: Set<String>,
        minDurationSec: Int,
        onProgress: (Int, Int) -> Unit
    ): List<Song>? {
        val songs = mutableListOf<Song>()

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.IS_MUSIC
        )

        val nonMusic = listOf(
            MediaStore.Audio.Media.IS_RINGTONE, MediaStore.Audio.Media.IS_ALARM,
            MediaStore.Audio.Media.IS_NOTIFICATION, MediaStore.Audio.Media.IS_PODCAST
        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listOf(MediaStore.Audio.Media.IS_AUDIOBOOK) else emptyList()
        val published = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> "${MediaStore.MediaColumns.IS_PENDING} = 0"
            else -> null
        }
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        try {
            context.contentResolver.query(
                collection,
                projection + nonMusic,
                published,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val artistIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST_ID)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val dateAddedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val musicCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val nonMusicColumns = nonMusic.map(cursor::getColumnIndex).filter { it >= 0 }

                val total = cursor.count
                var count = 0

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    count++
                    if (count % 20 == 0 || count == total) {
                        onProgress(count, total)
                    }

                    if ((musicCol < 0 || cursor.getInt(musicCol) == 0) && nonMusicColumns.any { cursor.getInt(it) != 0 }) continue
                    val mediaStoreId = if (idCol >= 0) cursor.getLong(idCol) else 0L
                    val path = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    val name = cursor.getString(nameCol).orEmpty().ifBlank { File(path).name }
                    val durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val mimeType = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty().lowercase() else ""

                    // Minimum duration check
                    if (durationMs < minDurationSec * 1000L) continue

                    // Extension / MIME validation
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (!supportedExtensions.contains(extension) && !supportedMimeTypes.contains(mimeType)) {
                        continue
                    }

                    // Excluded folders check
                    if (excludedFolders.isNotEmpty()) {
                        val parentFolder = File(path).parent ?: ""
                        if (excludedFolders.any { excluded ->
                                val folder = excluded.trimEnd('/')
                                parentFolder.equals(folder, ignoreCase = true) ||
                                    parentFolder.startsWith("$folder/", ignoreCase = true)
                            }
                        ) {
                            continue
                        }
                    }

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = rawTitle?.trim()?.ifEmpty { null } ?: name.substringBeforeLast('.').ifBlank { "Unknown track" }
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val artist = rawArtist?.trim()?.ifEmpty { null } ?: "Unknown Artist"
                    val artistId = if (artistIdCol >= 0) cursor.getLong(artistIdCol) else 0L
                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val album = rawAlbum?.trim()?.ifEmpty { null } ?: "Unknown Album"
                    val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else 0L
                    val dateAdded = if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) else 0L
                    val trackNumber = if (trackCol >= 0) cursor.getInt(trackCol) else 0
                    val year = if (yearCol >= 0) cursor.getInt(yearCol) else 0

                    val contentUri = ContentUris.withAppendedId(collection, mediaStoreId).toString()
                    val artworkUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    ).toString()

                    val song = Song(
                        id = 0,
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
                        genre = "Unknown",
                        mimeType = mimeType,
                        isLiked = false,
                        isOnline = false,
                        streamUrl = null,
                        artworkUri = artworkUri
                    )
                    songs.add(song)
                }
            } ?: return null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RuntimeException) {
            Log.w("LayaLibrary", "MediaStore volume scan did not finish", failure)
            return null
        }

        return songs
    }
}
