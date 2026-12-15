package com.example.laya.playback.audiofx

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.laya.domain.model.AudioMetadata
import com.example.laya.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioMetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun extract(song: Song): AudioMetadata = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        var codec = "Unknown"
        var bitrate = 0
        var sampleRate = 0
        var channels = 2
        var bitDepth = 16

        try {
            if (song.isOnline && song.streamUrl != null) {
                retriever.setDataSource(song.streamUrl, HashMap())
            } else if (song.path.isNotEmpty() && File(song.path).exists()) {
                retriever.setDataSource(song.path)
            } else if (song.contentUri.isNotEmpty()) {
                retriever.setDataSource(context, Uri.parse(song.contentUri))
            }

            val bitrateStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            bitrate = bitrateStr?.toIntOrNull()?.let { it / 1000 } ?: 0

            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: song.mimeType
            codec = when {
                mime.contains("flac", ignoreCase = true) -> "FLAC (Lossless)"
                mime.contains("alac", ignoreCase = true) -> "ALAC (Lossless Apple)"
                mime.contains("wav", ignoreCase = true) -> "PCM / WAV"
                mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true) || mime.contains("aac", ignoreCase = true) -> "AAC"
                mime.contains("ogg", ignoreCase = true) -> "Vorbis / OGG"
                mime.contains("opus", ignoreCase = true) -> "Opus"
                mime.contains("mp3", ignoreCase = true) || mime.contains("mpeg", ignoreCase = true) -> "MP3"
                else -> mime.substringAfterLast('/')
            }

            // Extract sample rate and channels via MediaExtractor if local file
            if (song.path.isNotEmpty() && File(song.path).exists()) {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(song.path)
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val trackMime = format.getString(MediaFormat.KEY_MIME) ?: ""
                        if (trackMime.startsWith("audio/")) {
                            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (format.containsKey("bit-width")) {
                                bitDepth = format.getInteger("bit-width")
                            }
                            break
                        }
                    }
                } finally {
                    extractor.release()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // ignore
            }
        }

        AudioMetadata(
            codec = codec,
            bitrateKbps = bitrate,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            mimeType = song.mimeType
        )
    }
}
