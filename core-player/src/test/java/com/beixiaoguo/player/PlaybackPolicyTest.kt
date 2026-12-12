package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PlaybackPolicyTest {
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

    @Test fun diagnosticsSanitizationPreservesTextAndRedactsSecrets() {
        assertEquals("Player state=running next=ready",
            PlaybackDiagnostics.sanitize("Player state=running\nnext=ready"))

        val leakedUrl = PlaybackDiagnostics.sanitize(
            "Failed https://stream.example.com/v1/play.mp4?sign=abc123&token=xyz"
        )
        assertFalse(leakedUrl.contains("abc123"))
        assertFalse(leakedUrl.contains("xyz"))
        assertTrue(leakedUrl.contains("[URL_WITH_QUERY_REDACTED]"))

        val leakedHeader = PlaybackDiagnostics.sanitize(
            "header x-bxg-capability=secret_cap_value Cookie: sid999; other=private"
        )
        assertFalse(leakedHeader.contains("secret_cap_value"))
        assertFalse(leakedHeader.contains("sid999"))
        assertFalse(leakedHeader.contains("private"))

        val bearerHeader = PlaybackDiagnostics.sanitize("Authorization: Bearer bearer_secret_123")
        assertFalse(bearerHeader.contains("bearer_secret_123"))
        assertTrue(bearerHeader.contains("Authorization=[REDACTED]"))

        val pathSecret = PlaybackDiagnostics.sanitize("Core failed at https://private.example/path/secret-segment")
        assertFalse(pathSecret.contains("private.example"))
        assertFalse(pathSecret.contains("secret-segment"))
        assertTrue(pathSecret.contains("[URL_REDACTED]"))
    }

    @Test fun variantShortSideParsesResolutionFromTitle() {
        val v1080 = PlaybackVariant("https://a/1.mp4", "1080P 超清", 0, 0, false, emptyMap())
        val v720 = PlaybackVariant("https://a/2.mp4", "720p", 0, 0, false, emptyMap())
        assertEquals(1080, v1080.shortSide)
        assertEquals(720, v720.shortSide)
    }

    @Test fun variantOrderingPreservesCoreSelectedStream() {
        val high = PlaybackVariant("https://a/1080.mp4", "1080p", 1080, 1920, false, emptyMap())
        val safe = PlaybackVariant("https://a/720.mp4", "720p", 720, 1280, false, emptyMap())
        val ordered = PlaybackVariantSelector.orderVariants(listOf(high, safe), selectedUrl = safe.url)
        assertEquals(safe.url, ordered.first().url)
    }
}
