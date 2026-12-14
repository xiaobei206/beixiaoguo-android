package com.beixiaoguo.player

import com.beixiaoguo.coreadapter.DiagnosticPayloadSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDiagnosticsRedactionTest {
    @Test
    fun redactionKeepsSignedUrlJsonParseableAndHidesSensitiveFields() {
        val raw = """{"cover_url":"https://cdn.example.invalid/cover.heic?x-signature=sig-secret&n80_tk=tk-secret","device_id_str":"911915574904224","install_id_str":"911915574908320","klink_egdi":"klink-secret"}"""
        val sanitized = PlaybackDiagnostics.sanitizeDiagnosticMessage(raw)
        val parsed = JSONObject(sanitized)
        val cover = parsed.getString("cover_url")

        assertTrue(cover.contains("x-signature=[REDACTED]"))
        assertTrue(cover.contains("n80_tk=[REDACTED]"))
        assertFalse(sanitized.contains("sig-secret"))
        assertFalse(sanitized.contains("tk-secret"))
        assertEquals("[REDACTED]", parsed.getString("device_id_str"))
        assertEquals("[REDACTED]", parsed.getString("install_id_str"))
        assertEquals("[REDACTED]", parsed.getString("klink_egdi"))
    }

    @Test
    fun repeatedRedactionDoesNotGrowBracketsOrConsumeEventSeparators() {
        val raw = "url=https://api.example.invalid/video?x-signature=sig-secret&n80_tk=tk-secret&klink_egdi=egdi-secret; timeoutMs=15000; contentType=application/json"
        val firstPass = PlaybackDiagnostics.sanitizeDiagnosticMessage(raw)
        val sanitized = DiagnosticPayloadSummary.sanitizeText(firstPass)

        assertTrue(sanitized.contains("x-signature=[REDACTED]"))
        assertTrue(sanitized.contains("n80_tk=[REDACTED]"))
        assertTrue(sanitized.contains("klink_egdi=[REDACTED]; timeoutMs=15000; contentType=application/json"))
        assertFalse(sanitized.contains("[REDACTED]]]"))
        assertFalse(sanitized.contains("sig-secret"))
        assertFalse(sanitized.contains("tk-secret"))
        assertFalse(sanitized.contains("egdi-secret"))
    }

    @Test
    fun exportedPlaybackSnapshotRedactsSignedVariantUrls() {
        val raw = """PlaybackSnapshot=status=paused
Variant[0] url=https://cdn.example.invalid/video.mp4?quality=1080p&n80_tk=tk-secret&x-signature=sig-secret"""
        val sanitized = PlaybackDiagnostics.sanitizePlaybackSnapshot(raw)

        assertTrue(sanitized.contains("quality=1080p"))
        assertTrue(sanitized.contains("n80_tk=[REDACTED]"))
        assertTrue(sanitized.contains("x-signature=[REDACTED]"))
        assertFalse(sanitized.contains("tk-secret"))
        assertFalse(sanitized.contains("sig-secret"))
    }

    @Test
    fun sdkHeadersAndEgressIpsAreRedacted() {
        val raw = "x-helios: sdk-secret\nx-medusa: medusa-secret\nx-request-ip: 203.0.113.10\nx-response-cinfo: 203.0.113.11"
        val sanitized = PlaybackDiagnostics.sanitizeDiagnosticMessage(raw)
        assertFalse(sanitized.contains("sdk-secret"))
        assertFalse(sanitized.contains("medusa-secret"))
        assertFalse(sanitized.contains("203.0.113.10"))
        assertFalse(sanitized.contains("203.0.113.11"))
    }
}
