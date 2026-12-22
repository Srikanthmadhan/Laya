package com.example.laya

import com.example.laya.domain.model.Song
import com.example.laya.update.*
import com.example.laya.ui.common.PlaylistSort
import com.example.laya.ui.common.playlistRows
import com.example.laya.ui.common.playlistDurationLabel
import org.junit.Assert.*
import org.junit.Test

class UpdateAndPlaylistTest {
    private val apk = ReleaseAsset("Laya-v1.3.1.apk", 100, "https://github.com/Srikanthmadhan/Laya/releases/download/v1.3.1/Laya-v1.3.1.apk")
    @Test fun stableReleaseSelectionAndNumericVersionComparison() {
        val release = GitHubRelease("v1.3.1", assets = listOf(apk, ReleaseAsset("Laya-debug.apk", 200, apk.url)))
        assertEquals(apk, releaseApk(release))
        assertNull(releaseApk(release.copy(prerelease = true)))
        assertNull(releaseApk(release.copy(draft = true)))
        val update = AvailableUpdate("1.10.0", null, filename = apk.name, url = apk.url, size = 100)
        assertTrue(isNewerVersion(update, "1.9.9", 7))
        assertFalse(isNewerVersion(update.copy(versionCode = 6), "1.9.9", 7))
        assertFalse(isNewerVersion(update.copy(versionName = "1.10.0-beta"), "1.9.9", 7))
        assertEquals("a".repeat(64), validSha256("sha256:" + "A".repeat(64)))
        assertNull(validSha256("bad"))
    }

    @Test fun sortingKeepsOccurrenceIdentityAndHumanDuration() {
        val first = Song(title = "Z", artist = "Artist", album = "Album", storedKey = "same")
        val second = Song(title = "A", artist = "Artist", album = "Album", storedKey = "second")
        val rows = playlistRows(listOf(first, second, first), "", PlaylistSort.TITLE)
        assertEquals(listOf(1, 0, 2), rows.map { it.index })
        assertEquals(listOf(0, 2), playlistRows(listOf(first, second, first), "Z", PlaylistSort.ORIGINAL).map { it.index })
        assertEquals("22 hr 57 min", playlistDurationLabel(1377L * 60_000))
    }
    @Test fun packageSignerAndVersionMustMatch() {
        val update = AvailableUpdate("1.3.1", 7, filename = apk.name, url = apk.url, size = 100)
        validateUpdateIdentity(update, "com.example.laya", "com.example.laya", 6, 7, "1.3.1", setOf("same"), setOf("same"))
        for ((pkg, code, signer) in listOf(Triple("unrelated", 7L, "same"), Triple("com.example.laya", 6L, "same"), Triple("com.example.laya", 7L, "other"))) {
            assertTrue(runCatching { validateUpdateIdentity(update, "com.example.laya", pkg, 6, code, "1.3.1", setOf("same"), setOf(signer)) }.isFailure)
        }
    }
}
