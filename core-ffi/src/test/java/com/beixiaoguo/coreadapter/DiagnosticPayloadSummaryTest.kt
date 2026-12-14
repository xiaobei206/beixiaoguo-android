package com.beixiaoguo.coreadapter

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticPayloadSummaryTest {
    @Test
    fun signedUrlRedactionPreservesValidJsonAndHidesIdentityFields() {
        val raw = """{"cover_url":"https://cdn.example.invalid/cover.heic?x-signature=secret-sign&n80_tk=secret-n80","device_id_str":"911915574904224","install_id_str":"911915574908320","klink_egdi":"secret-klink"}"""
        val summary = DiagnosticPayloadSummary.summarizeJson(raw)
        val json = summary.substringAfter("; summary=")
        val parsed = JSONObject(json)
        assertTrue("Expected cover_url in summarized JSON: " + json, parsed.has("cover_url"))

        val cover = parsed.optString("cover_url", "")
        assertTrue("Unexpected cover_url value: " + cover, cover.contains("x-signature=[REDACTED]"))
        assertTrue(cover.contains("n80_tk=[REDACTED]"))
        assertFalse(cover.contains("secret-sign"))
        assertFalse(cover.contains("secret-n80"))
        assertEquals("[REDACTED]", parsed.getString("device_id_str"))
        assertEquals("[REDACTED]", parsed.getString("install_id_str"))
        assertEquals("[REDACTED]", parsed.getString("klink_egdi"))
    }

    @Test
    fun repeatedSanitizationPreservesPlaceholderAndSemicolonBoundary() {
        val raw = "url=https://api.example.invalid/video?x-signature=sig-secret&klink_egdi=egdi-secret; timeoutMs=15000; contentType=application/json"
        val once = DiagnosticPayloadSummary.sanitizeText(raw)
        val twice = DiagnosticPayloadSummary.sanitizeText(once)

        assertTrue(twice.contains("x-signature=[REDACTED]"))
        assertTrue(twice.contains("klink_egdi=[REDACTED]; timeoutMs=15000; contentType=application/json"))
        assertFalse(twice.contains("[REDACTED]]]"))
        assertFalse(twice.contains("sig-secret"))
        assertFalse(twice.contains("egdi-secret"))
    }

    @Test
    fun sensitiveSdkHeadersAndEgressIpAreRecognized() {
        for (name in listOf("x-helios", "x-medusa", "x-request-ip", "X-Response-Cinfo")) {
            assertTrue("expected sensitive header: $name", DiagnosticPayloadSummary.isSensitiveKey(name))
        }
        val safe = DiagnosticPayloadSummary.sanitizeText("x-helios: raw-sdk-token")
        assertFalse(safe.contains("raw-sdk-token"))
    }
}
