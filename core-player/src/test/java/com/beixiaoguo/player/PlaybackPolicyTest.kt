package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class PlaybackPolicyTest {
    @Test fun networkFailuresDoNotTriggerDecoderFallback() {
        assertEquals(PlaybackFailureLayer.RESOURCE, PlaybackRecoveryPolicy.classify(IOException("HTTP timeout")))
        assertNull(PlaybackRecoveryPolicy.nextDecoderFallback(0, 3, PlaybackRecoveryPolicy.MAX_DECODER_FALLBACKS))
    }
    @Test fun decoderFallbackIsBounded() {
        assertEquals(1, PlaybackRecoveryPolicy.nextDecoderFallback(0, 3, 0))
        assertEquals(2, PlaybackRecoveryPolicy.nextDecoderFallback(1, 3, 1))
        assertNull(PlaybackRecoveryPolicy.nextDecoderFallback(2, 3, 2))
    }
}
