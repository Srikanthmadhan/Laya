package com.example.laya

import com.example.laya.data.repository.OnlineListening
import com.example.laya.domain.model.Song
import com.example.laya.playlistmigration.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlaylistMigrationTest {
    private val header = """
        "Track URI","Track Name","Artist URI(s)","Artist Name(s)","Album URI","Album Name","Album Artist URI(s)","Album Artist Name(s)","Album Release Date","Album Image URL","Disc Number","Track Number","Track Duration (ms)","Track Preview URL","Explicit","Popularity","ISRC","Added By","Added At"
    """.trimIndent()

    @Test
    fun exportifyFixtureRetainsMetadataAndOrder() {
        val titles = listOf("O.M Special Duty (From \"O.M: Operation Mole\")", "Annakiliye", "தமிழ்\nபாடல்") +
            (4..12).map { "Fixture $it" }
        val rows = titles.mapIndexed { index, title ->
            listOf("spotify:track:fixture$index", title, "spotify:artist:one,spotify:artist:two",
                "Sushin Shyam, Santhosh Narayanan", "spotify:album:${index % 7}", "Album ${index % 7}",
                "spotify:artist:one", "Sushin Shyam", listOf("2020", "2023-02", "2024-02-29")[index % 3], "",
                "1", "${12 - index}", if (index == 11) "180178" else "176000",
                if (index == 1) "" else "https://example.invalid/preview", if (index == 1) "" else "false",
                "25", "INFIX${(2500000 + index)}", "", "2024-07-01T23:30:00-04:00")
                .joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }
        }
        val playlist = parse("Fixture.csv", "\uFEFF" + (listOf(header) + rows).joinToString("\r\n")).single()
        val tracks = playlist.tracks
        assertEquals(12, tracks.size)
        assertEquals(12, tracks.map { it.sourceTrackUri }.distinct().size)
        assertEquals(7, tracks.map { it.sourceAlbumUri }.distinct().size)
        assertEquals(2_116_178L, tracks.sumOf { it.durationMs ?: 0 })
        assertEquals(12, tracks.mapNotNull(ImportTrack::isrc).size)
        assertEquals(titles, tracks.map(ImportTrack::title))
        assertEquals((0..11).toList(), tracks.map(ImportTrack::playlistPosition))
        assertEquals(listOf("Sushin Shyam", "Santhosh Narayanan"), tracks.first().artists)
        assertEquals("2020", tracks[0].albumReleaseDate)
        assertEquals("2023-02", tracks[1].albumReleaseDate)
        assertEquals("2024-02-29", tracks[2].albumReleaseDate)
        assertNull(tracks[1].explicit)
        val stats = PlaylistStatistics(tracks.map { InsightTrack(it, null) }, ZoneId.of("UTC"))
        assertEquals(2_116_178L, stats.totalDuration)
        assertEquals(176_000.0, stats.medianDuration ?: 0.0, 0.001)
        assertEquals(12, stats.unique)
        assertEquals(0, stats.duplicates)
        assertEquals(listOf("2024-07-02" to 12), stats.dayCounts)
        assertEquals(1.0, stats.normalizedDiversity, .0001)
        assertEquals(0.5, stats.topArtistConcentration, .0001)
    }

    @Test
    fun acceptsSupportedSizesAndKeepsDuplicates() {
        for (count in listOf(10, 100, 500, 1_000, 5_000)) {
            val body = "duration (s),ignored,artist,title\n" + List(count) { "12.5,x,A,Song" }.joinToString("\n")
            val playlist = parse("large.csv", body).single()
            val stats = PlaylistStatistics(playlist.tracks.map { InsightTrack(it, null) })
            assertEquals(count, stats.tracks.size)
            assertEquals(1, stats.unique)
            assertEquals(count - 1, stats.duplicates)
            assertEquals(12_500L * count, stats.totalDuration)
        }
    }

    @Test
    fun validatesQuotingOptionalColumnsAndDurationUnits() {
        assertTrue(parse("empty.csv", "title\n").single().tracks.isEmpty())
        val track = parse("List.csv", "duration,title,album release date,explicit\n510,Sample,2024-02-30,unknown")
            .single().tracks.single()
        assertNull(track.durationMs)
        assertNull(track.albumReleaseDate)
        assertNull(track.explicit)
        assertNull(track.isrc)
        assertThrows(IllegalArgumentException::class.java) { parse("broken.csv", "title\n\"Unclosed") }
        assertThrows(IllegalArgumentException::class.java) { parse("broken.csv", "title\nInvalid\"quote") }
        assertThrows(IllegalArgumentException::class.java) { parse("broken.csv", "album\nMissing title") }
    }

    @Test
    fun handlesArchivesAndSpotifyDataWithoutReadingUnrelatedAccountFields() {
        val spotify = """{"playlists":[{"name":"Mix","items":[{"track":{"trackName":"A","artistName":"Artist","spotifyTrackUri":"spotify:track:1"},"addedDate":"2024-03-02"}]}],"email":"private@example.invalid"}"""
        val files = archive("mix.json" to spotify, "second.txt" to "Artist - Another track", "skip.json" to """{"email":"private"}""")
        val lists = PlaylistFiles.read("mix.zip", files.inputStream())
        assertEquals(listOf("Mix", "second"), lists.map(ImportPlaylist::name))
        assertEquals("spotify:track:1", lists.first().tracks.single().sourceTrackUri)
        assertEquals("2024-03-02", lists.first().tracks.single().sourceAddedAt)
        assertThrows(IllegalArgumentException::class.java) {
            PlaylistFiles.read("bad.zip", archive("../bad.txt" to "x").inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            PlaylistFiles.read("many.zip", archive(*Array(65) { "$it.txt" to "x" }).inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            PlaylistFiles.read("big.zip", archive("big.txt" to "x".repeat(16 * 1024 * 1024 + 1)).inputStream())
        }
    }

    @Test
    fun ranksCreditOverlapAndStableRecordings() = runBlocking {
        val source = source()
        val calls = mutableListOf<String>()
        val engine = PlaylistMatchingEngine { query ->
            calls += query
            listOf(song("wrong", title = "Theme (Live)"), song("correct", isrc = "INFIX2500001"))
        }
        val result = engine.match(source)
        assertEquals(MatchStatus.MATCHED, result.status)
        assertEquals("correct", result.selected?.id)
        assertEquals(100, result.candidates.first().score)
        assertEquals(listOf("Theme First"), calls)
    }

    @Test
    fun rejectsVersionConflictsAndUsesOriginalOrderForEqualScores() {
        val source = source()
        val conflict = PlaylistMatchingEngine.rank(source, listOf(song("conflict", isrc = "INFIX2500002")))
        assertEquals(MatchStatus.REVIEW, conflict.status)
        assertTrue(conflict.candidates.first().reasons.contains("Conflicting ISRC"))
        val remix = PlaylistMatchingEngine.rank(source, listOf(song("remix", title = "Theme (Remix)")))
        assertNotEquals(MatchStatus.MATCHED, remix.status)
        val ambiguous = PlaylistMatchingEngine.rank(source, listOf(song("z-first"), song("a-second")))
        assertEquals(MatchStatus.MATCHED, ambiguous.status)
        assertEquals("z-first", ambiguous.selected?.id)
        assertEquals(listOf("z-first", "a-second"), ambiguous.candidates.map { it.track.id })
        val highest = PlaylistMatchingEngine.rank(source, listOf(
            song("first", duration = 183_000), song("higher"), song("tied"), song("unavailable").copy(isAvailable = false)
        ))
        assertEquals("higher", highest.selected?.id)
        val album = (1..30).joinToString(" ") { "word$it" }
        val roundedTie = PlaylistMatchingEngine.rank(source.copy(album = album), listOf(
            song("rounded-first").copy(album = "$album extra"),
            song("precise-highest").copy(album = album)
        ))
        assertEquals(roundedTie.candidates[0].score, roundedTie.candidates[1].score)
        assertEquals("precise-highest", roundedTie.selected?.id)
        val unknown = PlaylistMatchingEngine.rank(source.copy(artists = emptyList(), durationMs = null, album = null),
            listOf(song("title-only")))
        assertEquals(MatchStatus.REVIEW, unknown.status)
        val wrong = PlaylistMatchingEngine.rank(source, listOf(song("far", duration = 120_000)))
        assertNotEquals(MatchStatus.MATCHED, wrong.status)
    }

    @Test
    fun calculatesListeningForUniqueKeysAndExportsWithoutMediaUrls() {
        val song = song("one").copy(streamUrl = "https://example.invalid/private?token=secret")
        val activity = PlaylistListening(listOf(
            OnlineListening("2026-12-15", song.stableSongKey, listenedMs = 4_000, plays = 2, completions = 1),
            OnlineListening("2026-12-08", song.stableSongKey, listenedMs = 1_000, plays = 1),
            OnlineListening("2026-12-15", "other", listenedMs = 3_000, plays = 1)
        ), setOf(song.stableSongKey), LocalDate.parse("2026-12-10"))
        assertEquals(4_000L, activity.duration)
        assertEquals(2, activity.plays)
        assertEquals(.5, activity.completionRate ?: 0.0, .0001)
        assertEquals("2026-12-15", activity.lastPlayed)
        val entries = List(2, song::insightTrack)
        for (format in PlaylistExportFormat.entries) {
            val exported = PlaylistExports.encode("Mix", entries, format)
            assertFalse(exported.contains("secret"))
            assertEquals(2, parse("Mix.${format.extension}", exported).single().tracks.size)
        }
    }

    private fun source() = ImportTrack("Theme", listOf("First", "Second"), "Movie (Original Soundtrack)",
        durationMs = 180_000, isrc = "IN-FIX-25-00001", playlistPosition = 0)

    private fun song(key: String, title: String = "Theme", duration: Long = 180_000, isrc: String? = null) =
        Song(title = title, artist = "Second", album = "Movie OST", durationMs = duration,
            isOnline = true, storedKey = "jiosaavn:$key", recordingId = isrc)

    private fun parse(name: String, input: String) = PlaylistFiles.read(name, input.byteInputStream())

    private fun archive(vararg files: Pair<String, String>): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
