package com.beixiaoguo.coreadapter

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreBridgeTest {
    @Test
    fun getAndHeadNeverSendOrDecodeAnyBody() {
        for (method in listOf("GET", "HEAD")) {
            assertEquals(0, decodeRequestBody(method, "null", false).size)
            assertEquals(0, decodeRequestBody(method, "YWJj", false).size)
            assertEquals(0, decodeRequestBody(method, null, true).size)
        }
    }

    @Test
    fun jsonNullIsAnEmptyBodyRatherThanLiteralBase64() {
        assertEquals(0, decodeRequestBody("POST", null, true).size)
        assertEquals(0, decodeRequestBody("POST", "null", false).size)
    }

    @Test
    fun mediaBodiesAreOmittedInsteadOfDecodedAsText() {
        val bytes = ByteArray(64 * 1024) { 0x7f.toByte() }
        val summary = DiagnosticPayloadSummary.summarizeHttpBody(bytes, "video/mp4")
        assertTrue(summary.contains("body omitted"))
        assertTrue(summary.contains("bytes=65536"))
        assertFalse(summary.contains(String(bytes, Charsets.UTF_8)))
    }

    @Test
    fun largeJsonIsBoundedAndSignedQueryValuesAreRedacted() {
        val episodes = (0 until 500).joinToString(",") { index ->
            """{"episode_id":"episode-$index","cover_url":"https://cdn.example/e$index.jpg?quality=1080p&x-signature=secret-$index"}"""
        }
        val raw = """{"data":{"video_list":[$episodes]}}"""
        val summary = DiagnosticPayloadSummary.summarizeJson(raw)
        assertTrue(summary.length <= 12_000)
        assertTrue(summary.contains("json bytes="))
        assertFalse(summary.contains("secret-0"))
        assertTrue(summary.contains("[REDACTED]"))
    }

    @Test
    fun megabyteScaleJsonIsSummarizedWithoutCopyingThePayloadIntoTheLog() {
        val largeValue = "z".repeat(3_000)
        val rows = (0 until 60).joinToString(",") { "\"$it-$largeValue\"" }
        val raw = """{"data":{"video_list":[$rows]}}"""
        val summary = DiagnosticPayloadSummary.summarizeJson(raw)
        assertTrue(raw.length > 128 * 1024)
        assertTrue(summary.contains("largePayload=true"))
        assertTrue(summary.contains("video_list=60"))
        assertFalse(summary.contains(largeValue))
        assertTrue(summary.length < 2_000)
    }

    @Test
    fun boundedEventKeepsBothEndsAndDigest() {
        val raw = "head-" + "x".repeat(20_000) + "-tail"
        val safe = DiagnosticPayloadSummary.boundText(raw, 4_096)
        assertTrue(safe.length <= 4_096)
        assertTrue(safe.startsWith("head-"))
        assertTrue(safe.endsWith("-tail"))
        assertTrue(safe.contains("sha256="))
    }

    @Test
    fun mediaRangeRequestsUseCompactIdentityWithoutLoggingSignedUrlValues() {
        val headers = JSONArray()
            .put(JSONArray().put("Range").put("bytes=65536-131071"))
            .put(JSONArray().put("Accept-Encoding").put("identity"))
        val info = DiagnosticPayloadSummary.compactMediaRequestInfo(
            "https://cdn.example.invalid/video/tos/asset.mp4?n80_tk=private-token&quality=1080p",
            headers
        )

        assertTrue(info != null)
        assertEquals("cdn.example.invalid", info?.host)
        assertEquals("bytes=65536-131071", info?.range)
        assertTrue(info?.pathSha256?.matches(Regex("[0-9a-f]{16}")) == true)
        assertFalse(info.toString().contains("private-token"))
        assertFalse(info.toString().contains("asset.mp4"))
    }

    @Test
    fun mediaHeadProbeWithoutRangeIsCompactAndCatalogRequestsRemainDetailed() {
        val media = DiagnosticPayloadSummary.compactMediaRequestInfo(
            "https://cdn.example.invalid/video/tos/asset.mp4?mime_type=video_mp4",
            JSONArray()
        )
        val catalog = DiagnosticPayloadSummary.compactMediaRequestInfo(
            "https://api.example.invalid/reading/bookapi/catalog/v1/",
            JSONArray()
        )

        assertTrue(media != null)
        assertTrue(media?.range == null)
        assertEquals(null, catalog)
    }

    @Test
    fun safeUrlPreservesQualityAndRedactsSignedParameters() {
        val safe = DiagnosticPayloadSummary.safeUrl(
            "https://cdn.example/video.mp4?quality=1080p&x-signature=secret-signature&x-argus=opaque"
        )
        assertTrue(safe.contains("quality=1080p"))
        assertFalse(safe.contains("secret-signature"))
        assertFalse(safe.contains("opaque"))
        assertTrue(safe.contains("[REDACTED]"))
        val location = DiagnosticPayloadSummary.sanitizeText(
            "Location: https://cdn.example/next.mp4?quality=720p&x-signature=private-value"
        )
        assertTrue(location.contains("quality=720p"))
        assertFalse(location.contains("private-value"))
    }
}
