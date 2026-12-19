package com.beixiaoguo.player

import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiagnosticEngineTest {
    @Before
    fun reset() {
        PlaybackDiagnostics.clear()
    }

    @Test
    fun foldsSuccessfulMediaRangesAndStaysUnderCompactCap() {
        repeat(200) { index ->
            PlaybackDiagnostics.record(
                "MEDIA_HTTP_REQUEST method=GET; host=v3.example.invalid; pathSha256=0123456789abcdef; rangeRequest=bytes=" +
                    (index * 65536) + "-" + (index * 65536 + 65535)
            )
            PlaybackDiagnostics.record(
                "MEDIA_HTTP_RESPONSE status=206; elapsedMs=35; host=v3.example.invalid; pathSha256=0123456789abcdef; rangeRequest=bytes=" +
                    (index * 65536) + "-" + (index * 65536 + 65535) + "; bytes=65536; cache=HIT"
            )
        }
        val overview = PlaybackDiagnostics.healthOverview()
        assertTrue(overview.mediaRangeSuccesses == 200)
        val report = PlaybackDiagnostics.buildReport(null, DiagnosticExportMode.COMPACT)
        assertTrue(report.contains("=== BEIXIAOGUO DIAGNOSTIC REPORT v1 ==="))
        assertTrue(report.contains("ok=200"))
        assertTrue(report.contains("bytes=13107200"))
        assertTrue(report.toByteArray(Charsets.UTF_8).size <= DiagnosticExportMode.COMPACT.maxBytes)
    }

    @Test
    fun detectsCleartextImageFailureAndDeduplicatesSamples() {
        repeat(15) {
            PlaybackDiagnostics.onImageStart("http://img.example.invalid/a.heic?x-signature=secret")
            PlaybackDiagnostics.onImageError(
                "http://img.example.invalid/a.heic?x-signature=secret",
                java.io.IOException("Cleartext HTTP traffic to img.example.invalid not permitted")
            )
        }
        PlaybackDiagnostics.record("FEED_PLAY_DISPATCH workId=123")
        val overview = PlaybackDiagnostics.healthOverview()
        assertTrue(overview.imageCleartextFailed == 15)
        assertTrue(overview.findings.any { it.contains("IMAGE_CLEARTEXT_HTTP") })
        assertTrue(overview.findings.any { it.contains("FEED_NO_FIRST_FRAME") })
        val report = PlaybackDiagnostics.buildReport(null, DiagnosticExportMode.COMPACT)
        assertTrue(report.contains("count=15"))
        assertTrue(!report.contains("secret"))
    }
}
