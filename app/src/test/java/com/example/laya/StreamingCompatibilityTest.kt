package com.example.laya

import com.example.laya.data.remote.StreamingCache
import com.example.laya.data.remote.authorizationBitrates
import com.example.laya.data.remote.retryAfterMs
import com.example.laya.data.remote.signedExpiryMs
import com.example.laya.data.remote.validMediaType
import com.example.laya.data.remote.validStreamRange
import com.example.laya.playback.service.streamRetryDelay
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class StreamingCompatibilityTest {
    @Test
    fun usesAuthorizationBitratesInReferenceOrder() {
        assertEquals(listOf(320, 128, 64), authorizationBitrates(320, false))
        assertEquals(listOf(128, 64, 32), authorizationBitrates(160, false))
        assertEquals(listOf(64), authorizationBitrates(64, true))
        assertTrue(authorizationBitrates(160, true).isEmpty())
    }

    @Test
    fun requiresCorrectRangeAndMediaType() {
        assertTrue(validStreamRange(206, "bytes 100-120/200", 100))
        assertTrue(validStreamRange(200, "", 0))
        assertFalse(validStreamRange(206, "bytes 0-20/200", 100))
        assertFalse(validStreamRange(206, "bytes 100-200/200", 100))
        assertFalse(validStreamRange(200, "", 100))
        assertTrue(validMediaType("audio/mp4; charset=UTF-8"))
        assertFalse(validMediaType("text/html"))
    }

    @Test
    fun signedExpiryShortensCacheLifetimeAndCapacityIsBounded() {
        val url = "https://example.com/a?expires=1999999999&hdnea=exp%3D1899999999~acl%3D%2F".toHttpUrl()
        assertEquals(1_899_999_999_000L, signedExpiryMs(url))
        var now = 0L
        val cache = StreamingCache<String, String>(2, 300_000) { now }
        cache.put("first", "one", 100)
        cache.put("second", "two")
        now = 100
        assertNull(cache.get("first"))
        cache.put("third", "three")
        cache.put("fourth", "four")
        assertNull(cache.get("second"))
        cache.removeMatching { it == "third" }
        assertNull(cache.get("third"))
        assertEquals("four", cache.get("fourth"))
    }

    @Test
    fun retriesAreBounded() {
        assertEquals(700L, streamRetryDelay(true, 1))
        assertEquals(1400L, streamRetryDelay(true, 2))
        assertNull(streamRetryDelay(true, 3))
        assertNull(streamRetryDelay(false, 1))
        assertEquals(3000L, retryAfterMs("3", 0))
    }
}
