package com.example.laya

import com.example.laya.data.remote.LrcLibClient
import com.example.laya.data.remote.LrcLibLookupResult
import com.example.laya.data.remote.LrcLibRecord
import com.example.laya.domain.model.Song
import com.example.laya.ui.lyrics.LyricsMatcher
import com.example.laya.ui.lyrics.LyricsParser
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class LrcLibAndLyricsTest {

    @Test
    fun clientSendsUserAgentAndHandles404_429_Malformed_Timeout_AndOffline() = runBlocking {
        var nextCode = 200
        var nextBody = """{"id":1,"trackName":"Vaseegara","artistName":"Bombay Jayashri","duration":299.0,"instrumental":false,"syncedLyrics":"[00:10.00] Line"}"""
        var nextException: IOException? = null
        var retryHeader: String? = null
        val capturedAgents = mutableListOf<String?>()

        val client = OkHttpClient.Builder().addInterceptor { chain ->
            capturedAgents += chain.request().header("User-Agent")
            nextException?.let { throw it }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(nextCode)
                .message("OK")
                .apply { if (retryHeader != null) header("Retry-After", retryHeader!!) }
                .body(nextBody.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

        var fakeNow = 100_000L
        val api = LrcLibClient.forTesting(client, "https://lrclib.test", nowMs = { fakeNow })

        val ok = api.getExact("Vaseegara", "Bombay Jayashri", "Minnale", 299)
        assertTrue(ok is LrcLibLookupResult.Match)
        assertEquals(LrcLibClient.USER_AGENT, capturedAgents.first())

        nextCode = 404
        assertTrue(api.getExact("Missing", "Artist", null, 180) is LrcLibLookupResult.NotFound)

        nextCode = 200
        nextBody = "{not json"
        assertTrue(api.getExact("Bad", "Artist", null, 180) is LrcLibLookupResult.Malformed)

        nextException = SocketTimeoutException("slow")
        assertTrue(api.getExact("Slow", "Artist", null, 180) is LrcLibLookupResult.Timeout)

        nextException = IOException("offline")
        assertTrue(api.getExact("Offline", "Artist", null, 180) is LrcLibLookupResult.Offline)

        // 429 rate limit with Retry-After honors backoff
        nextException = null
        nextCode = 429
        retryHeader = "5"
        nextBody = ""
        val limited = api.getExact("Rate", "Artist", null, 180)
        assertTrue(limited is LrcLibLookupResult.RateLimited)
        val countBefore = capturedAgents.size
        // Subsequent call during backoff returns RateLimited immediately without network call
        val stillLimited = api.getExact("Rate2", "Artist", null, 180)
        assertTrue(stillLimited is LrcLibLookupResult.RateLimited)
        assertEquals(countBefore, capturedAgents.size)
    }

    @Test
    fun matcherRejectsMashupsAndDurationMismatchesAndKeepsExactRecording() {
        val song = Song(
            title = "Vaseegara",
            artist = "Bombay Jayashri",
            album = "Minnale",
            durationMs = 299_000L,
            isOnline = true,
            storedKey = "jiosaavn:1"
        )
        val mashup = LrcLibRecord(
            id = 1,
            trackName = "Vaseegara X Zara Zara Mashup",
            artistName = "Harish, Bombay Jayashri",
            duration = 299.0,
            syncedLyrics = "[00:05.00] Mashup"
        )
        val wrongLength = LrcLibRecord(
            id = 2,
            trackName = "Vaseegara",
            artistName = "Bombay Jayashri",
            duration = 240.0,
            syncedLyrics = "[00:05.00] Short"
        )
        val exact = LrcLibRecord(
            id = 3,
            trackName = "Vaseegara",
            artistName = "Bombay Jayashri",
            albumName = "Minnale",
            duration = 299.0,
            syncedLyrics = "[00:26.18] வசீகரா"
        )

        assertNull(LyricsMatcher.scoreCandidate(song, mashup))
        assertNull(LyricsMatcher.scoreCandidate(song, wrongLength))
        val best = LyricsMatcher.selectBest(song, listOf(mashup, wrongLength, exact))
        assertNotNull(best)
        assertEquals(3L, best!!.id)
    }

    @Test
    fun parserSkipsMetadataHeadersAndRetainsPlainVsSyncedTruthfully() {
        val lrc = """
            [ti:Vaseegara]
            [au:Thamarai]
            [00:10.50] Line one
            [00:20.25] Line two
        """.trimIndent()
        val parsed = LyricsParser.parse("k1", lrc, isLrcFile = true)
        assertTrue(parsed.isSynced)
        assertEquals(2, parsed.lines.size)
        assertEquals(10_500L, parsed.lines[0].startMs)
        assertTrue(parsed.lines[0].words.isEmpty())

        val plain = LyricsParser.parse("k2", "Line A\n\nLine B", isLrcFile = false)
        assertTrue(!plain.isSynced)
        assertEquals(2, plain.lines.size)
    }
    @Test
    fun accuratelyMatchedSyncedLyricsTakePriorityOverPlain() {
        val song = Song(title = "Song", artist = "Artist", album = "Album", durationMs = 180_000)
        val plain = LrcLibRecord(id = 1, trackName = "Song", artistName = "Artist", albumName = "Album",
            duration = 180.0, plainLyrics = "Line")
        val synced = plain.copy(id = 2, albumName = "Other", duration = 183.0, syncedLyrics = "[00:10.00] Line")
        assertEquals(synced, LyricsMatcher.selectBest(song, listOf(plain, synced)))
        assertFalse(LyricsMatcher.hasValidSync(synced.copy(syncedLyrics = "Invalid")))
    }
}
