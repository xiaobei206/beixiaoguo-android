package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PlaybackPolicyTest {
    @Test fun coreResolverFailuresRetainTheFailureAndAttemptSummary() {
        val summary = formatCoreErrorParts(
            listOf(
                "failure=Signature(Legacy/build)",
                "attempts=[VideoTab:select=NoCompatibleStream,SingleV5:select=NoCompatibleStream]"
            )
        )
        assertTrue(summary.contains("Signature(Legacy/build)"))
        assertTrue(summary.contains("VideoTab:select=NoCompatibleStream"))
        assertEquals(
            PlaybackFailureLayer.DECODER,
            PlaybackRecoveryPolicy.classify(IllegalStateException("NoCompatibleStream"))
        )
        assertEquals(
            PlaybackFailureLayer.RESOURCE,
            PlaybackRecoveryPolicy.classify(IllegalStateException("Legacy signature failed"))
        )
    }

    @Test fun networkFailuresDoNotTriggerDecoderFallback() {
        assertEquals(PlaybackFailureLayer.RESOURCE, PlaybackRecoveryPolicy.classify(IOException("HTTP timeout")))
        assertNull(PlaybackRecoveryPolicy.nextDecoderFallback(0, 3, PlaybackRecoveryPolicy.MAX_DECODER_FALLBACKS))
    }

    @Test fun errorCodeClassificationMatchesMedia3Ranges() {
        assertEquals(PlaybackFailureLayer.RESOURCE, PlaybackRecoveryPolicy.classifyErrorCode(2004))
        assertEquals(PlaybackFailureLayer.SECURITY_POLICY, PlaybackRecoveryPolicy.classifyErrorCode(2007))
        assertEquals(PlaybackFailureLayer.CONTAINER_OR_DECRYPTION, PlaybackRecoveryPolicy.classifyErrorCode(3001))
        assertEquals(PlaybackFailureLayer.DECODER, PlaybackRecoveryPolicy.classifyErrorCode(4001))
        assertEquals(PlaybackFailureLayer.OUTPUT, PlaybackRecoveryPolicy.classifyErrorCode(5002))
        assertEquals(PlaybackFailureLayer.CONTAINER_OR_DECRYPTION, PlaybackRecoveryPolicy.classifyErrorCode(6002))
        assertEquals(PlaybackFailureLayer.OUTPUT, PlaybackRecoveryPolicy.classifyErrorCode(7001))
        assertEquals(null, PlaybackRecoveryPolicy.classifyErrorCode(9999))
    }

    @Test fun mediaUrlPolicyAllowsHttpsAndLoopbackOnly() {
        assertTrue(PlaybackRecoveryPolicy.isAllowedMediaUrl("https://cdn.example.com/video.mp4"))
        assertTrue(PlaybackRecoveryPolicy.isAllowedMediaUrl("http://127.0.0.1:18080/stream"))
        assertTrue(PlaybackRecoveryPolicy.isAllowedMediaUrl("http://localhost:18080/stream"))
        assertFalse(PlaybackRecoveryPolicy.isAllowedMediaUrl("http://cdn.example.com/video.mp4"))
        assertFalse(PlaybackRecoveryPolicy.isAllowedMediaUrl("file:///sdcard/video.mp4"))
        assertFalse(PlaybackRecoveryPolicy.isAllowedMediaUrl("not a URL"))
    }

    @Test fun decoderFallbackIsBounded() {
        assertEquals(1, PlaybackRecoveryPolicy.nextDecoderFallback(0, 3, 0))
        assertEquals(2, PlaybackRecoveryPolicy.nextDecoderFallback(1, 3, 1))
        assertNull(PlaybackRecoveryPolicy.nextDecoderFallback(2, 3, 2))
    }

    @Test fun diagnosticsAreVerbatimAndDoNotRedactUrlsHeadersOrMessages() {
        val raw = "Stage=resolve_playback_done; url=https://stream.example.com/v1/play.mp4?quality=1080p&episode=3&sign=abc123&token=xyz\n" +
            "Cookie: sid999; X-BXG-Capability: secret_cap_value\nAuthorization: Bearer bearer_secret_123"
        assertEquals(raw, PlaybackDiagnostics.diagnosticText(raw))
    }
    @Test fun diagnosticJournalRedactsCredentialsButPreservesSignedMediaUrls() {
        val raw = """Stage=detail raw={"access_token":"secret-token","cookie":"session-cookie","cover_url":"https://cdn.example/cover.jpg?x-signature=signed-value&x-expires=1800000000"}"""
        val safe = PlaybackDiagnostics.sanitizeDiagnosticMessage(raw)
        assertFalse(safe.contains("secret-token"))
        assertFalse(safe.contains("session-cookie"))
        assertFalse(safe.contains("signed-value"))
        assertTrue(safe.contains("x-signature=[REDACTED]"))
        assertTrue(safe.contains("x-expires=1800000000"))
    }

    @Test fun variantShortSideParsesResolutionFromTitle() {
        val v1080 = PlaybackVariant("https://a/1.mp4", "1080P 超清", 0, 0, false, emptyMap())
        val v720 = PlaybackVariant("https://a/2.mp4", "720p", 0, 0, false, emptyMap())
        assertEquals(1080, v1080.shortSide)
        assertEquals(720, v720.shortSide)
    }

    @Test fun decoderFallbackPrefersSameResolutionAvcBeforeLowerResolution() {
        val hevc1080 = PlaybackVariant("https://a/hevc.mp4", "1080p HEVC", 1920, 1080, false, emptyMap(), codec = "hvc1")
        val avc1080 = PlaybackVariant("https://a/avc.mp4", "1080p AVC", 1920, 1080, false, emptyMap(), codec = "avc1")
        val avc720 = PlaybackVariant("https://a/720.mp4", "720p AVC", 1280, 720, false, emptyMap(), codec = "avc1")
        val candidates = listOf(hevc1080, avc1080, avc720)
        assertEquals(1, PlaybackVariantSelector.decoderFallbackIndex(0, candidates, 0))
        assertEquals(2, PlaybackVariantSelector.decoderFallbackIndex(0, candidates, 1))
        assertNull(PlaybackVariantSelector.decoderFallbackIndex(0, candidates, 2))
    }

    @Test fun variantOrderingPreservesCoreSelectedStream() {
        val high = PlaybackVariant("https://a/1080.mp4", "1080p", 1080, 1920, false, emptyMap())
        val safe = PlaybackVariant("https://a/720.mp4", "720p", 720, 1280, false, emptyMap())
        val ordered = PlaybackVariantSelector.orderVariants(listOf(high, safe), selectedUrl = safe.url)
        assertEquals(safe.url, ordered.first().url)
    }
}
