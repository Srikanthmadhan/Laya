package com.example.laya

import com.example.laya.data.local.db.dao.MissingArtworkDao
import com.example.laya.data.local.db.entity.MissingArtworkEntity
import com.example.laya.data.repository.ArtworkRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class ArtworkRobustnessTest {

    private lateinit var fakeDao: FakeMissingArtworkDao

    class FakeMissingArtworkDao : MissingArtworkDao {
        val keys = mutableSetOf<String>()
        override suspend fun getAllMissingKeys(): List<String> = keys.toList()
        override suspend fun insertMissingKey(entity: MissingArtworkEntity) {
            keys.add(entity.trackKey)
        }
        override suspend fun removeMissingKey(trackKey: String) {
            keys.remove(trackKey)
        }
        override suspend fun clearAll() {
            keys.clear()
        }
    }

    class TestableArtworkRepository(
        dao: MissingArtworkDao,
        private val providerProber: (String) -> Boolean
    ) : ArtworkRepository(dao) {
        var providerCallCount = 0

        override suspend fun verifyArtworkAccessible(trackKey: String, artworkUri: String?): Boolean {
            if (artworkUri.isNullOrBlank() || isArtworkMissing(trackKey)) {
                return false
            }
            providerCallCount++
            val ok = try {
                providerProber(artworkUri)
            } catch (_: FileNotFoundException) {
                false
            } catch (_: IOException) {
                false
            } catch (_: Exception) {
                false
            }
            if (!ok) {
                markArtworkMissing(trackKey)
            }
            return ok
        }
    }

    @Before
    fun setup() {
        fakeDao = FakeMissingArtworkDao()
    }

    @Test
    fun testNegativeCacheMarksMissingOnFailure() = runBlocking {
        val repo = ArtworkRepository(fakeDao)
        val trackKey = "local_track_123"
        assertFalse(repo.isArtworkMissing(trackKey))

        repo.markArtworkMissing(trackKey)

        assertTrue(repo.isArtworkMissing(trackKey))
        assertEquals(1, repo.getMissingCount())
    }

    @Test
    fun testNegativeCacheRestoresOnArtworkPresent() = runBlocking {
        val repo = ArtworkRepository(fakeDao)
        val trackKey = "local_track_456"
        repo.markArtworkMissing(trackKey)
        assertTrue(repo.isArtworkMissing(trackKey))

        repo.markArtworkPresent(trackKey)
        assertFalse(repo.isArtworkMissing(trackKey))
        assertEquals(0, repo.getMissingCount())
    }

    @Test
    fun testPlaceholderArtworkBytesReturned() {
        val repo = ArtworkRepository(fakeDao)
        val bytes = repo.getPlaceholderArtworkBytes()
        assertNotNull(bytes)
        assertTrue(bytes.isNotEmpty())
    }

    @Test
    fun testFakeThrowingSourceNegativeCachedWithSingleCall() = runBlocking {
        // Simulates MediaProvider throwing IOException (e.g. No album art found)
        val repo = TestableArtworkRepository(fakeDao) { uri ->
            if (uri.contains("missing_album")) {
                throw IOException("No album art found")
            }
            true
        }

        val trackKey = "track_throw_ioe"
        val artworkUri = "content://media/external/audio/albumart/missing_album"

        // First probe: calls provider, catches IOException, negative caches result
        val firstCheck = repo.verifyArtworkAccessible(trackKey, artworkUri)
        assertFalse(firstCheck)
        assertEquals(1, repo.providerCallCount)
        assertTrue(repo.isArtworkMissing(trackKey))

        // Second probe: should return cached negative result without querying provider again
        val secondCheck = repo.verifyArtworkAccessible(trackKey, artworkUri)
        assertFalse(secondCheck)
        assertEquals("Provider should NOT be called again after negative cache hit", 1, repo.providerCallCount)
    }

    @Test
    fun testFileNotFoundExceptionNegativeCached() = runBlocking {
        val repo = TestableArtworkRepository(fakeDao) { uri ->
            throw FileNotFoundException("File not found")
        }

        val trackKey = "track_fnfe"
        val ok = repo.verifyArtworkAccessible(trackKey, "content://media/external/audio/albumart/999")
        assertFalse(ok)
        assertTrue(repo.isArtworkMissing(trackKey))
        assertEquals(1, repo.providerCallCount)

        // Subsequent query
        repo.verifyArtworkAccessible(trackKey, "content://media/external/audio/albumart/999")
        assertEquals(1, repo.providerCallCount)
    }
}
