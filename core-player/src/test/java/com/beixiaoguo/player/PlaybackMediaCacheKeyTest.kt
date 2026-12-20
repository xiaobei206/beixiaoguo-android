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
    fun unprotectedMediaStillUsesCanonicalResourceKey() {
        val key = playbackResourceKey("https://media.example/video.m3u8", false, "series#0") {
            assertTrue(it.startsWith("https://"))
            "canonical-key"
        }
        assertEquals("canonical-key", key)
    }
}
