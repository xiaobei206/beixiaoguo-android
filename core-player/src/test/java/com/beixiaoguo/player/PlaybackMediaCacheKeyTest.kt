package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMediaCacheKeyTest {
    @Test
    fun protectedLoopbackKeyIsStableAcrossRandomProxyPorts() {
        val scopeKey = "7437024669514877977#0|1080p"
        var canonicalizeCalls = 0

        val first = playbackResourceKey("http://127.0.0.1:36743/v1/media/stream", true, scopeKey) {
            canonicalizeCalls++
            "hash:$it"
        }
        val second = playbackResourceKey("http://127.0.0.1:43707/v1/media/stream", true, scopeKey) {
            canonicalizeCalls++
            "hash:$it"
        }

        assertEquals("cenc-loopback:$scopeKey", first)
        assertEquals(first, second)
        assertEquals(0, canonicalizeCalls)
    }

    @Test
    fun protectedWrapSelectorUsesStableCencKeyRegardlessOfRamOnlyFlag() {
        val scopeKey = "work#3|1080p"
        val first = playbackResourceKey("http://127.0.0.1:50001/v1/media", true, scopeKey) { "hash:$it" }
        val second = playbackResourceKey("http://127.0.0.1:59999/v1/media", true, scopeKey) { "hash:$it" }
        assertEquals("cenc-loopback:$scopeKey", first)
        assertEquals(first, second)
    }

    @Test
    fun protectedProxyIsDeferredOnlyWhenStartBytesAreCachedAndInstantModeIsSelected() {
        assertTrue(shouldDeferProtectedProxy(true, true, "instant_ram"))
        assertEquals(false, shouldDeferProtectedProxy(false, true, "instant_ram"))
        assertEquals(false, shouldDeferProtectedProxy(true, false, "instant_ram"))
        assertEquals(false, shouldDeferProtectedProxy(true, true, "classic"))
    }

    @Test
    fun wholeResourcePrefetchRequiresKnownLengthWithinAvailableBudget() {
        assertTrue(canPrefetchWholeResource(1024L, 1024L))
        assertEquals(false, canPrefetchWholeResource(1025L, 1024L))
        assertEquals(false, canPrefetchWholeResource(androidx.media3.common.C.LENGTH_UNSET.toLong(), 4096L))
        assertEquals(false, canPrefetchWholeResource(0L, 4096L))
    }

    @Test
    fun unprotectedMediaStillUsesCanonicalResourceKey() {
        val key = playbackResourceKey("https://media.example/video.m3u8", false, "series#0") {
            assertTrue(it.startsWith("https://"))
            "canonical-key"
        }
        assertEquals("canonical-key", key)
    }
}
