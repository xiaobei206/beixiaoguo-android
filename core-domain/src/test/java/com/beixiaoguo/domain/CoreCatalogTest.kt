package com.beixiaoguo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger

class CoreCatalogTest {
    @Test fun hardKeysAreSourceScoped() {
        assertNotEquals(ContentIdentity.hardWorkKey("a", "42"), ContentIdentity.hardWorkKey("b", "42"))
        assertNotEquals(ContentIdentity.hardEpisodeKey("a", "ep1"), ContentIdentity.hardEpisodeKey("b", "ep1"))
    }
    @Test fun softDedupIsConservative() {
        assertEquals(ContentIdentity.softDedupKey(" 重生后，我成了总裁！ ", 24),
            ContentIdentity.softDedupKey("重生后，我成了总裁", 24))
        assertNotEquals(ContentIdentity.softDedupKey("同名短剧", 24), ContentIdentity.softDedupKey("同名短剧", 25))
        assertEquals("", ContentIdentity.softDedupKey("同名但集数未知", 0))
    }

    @Test fun sourceReportedEpisodeCountWinsOverOnlyPlayableEpisodes() {
        assertEquals(60, EpisodeCountResolution.resolve(reported = 60, parsedPlayableEpisodes = 12, fallback = 48))
        assertEquals(12, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 12, fallback = 48))
        assertEquals(48, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 0, fallback = 48))
        assertEquals(0, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 0, fallback = 0))
    }

    @Test fun shortRankGroupIdsKeepContentAndBoardBoundTogether() {
        val id = ShortRankGroupId.encode("human", "human_hot_play")
        assertEquals(ShortRankGroupSelection("human", "human_hot_play"), ShortRankGroupId.decode(id))
        assertEquals(ShortRankGroupSelection("all", ""), ShortRankGroupId.decode(ShortRankGroupId.encode("all", "")))
        assertEquals(null, ShortRankGroupId.decode("7224069876808155173"))
    }

    @Test fun detailLoadCoordinatorDeduplicatesCachesAndSurvivesWaiterCancellation() = runBlocking {
        var now = 1_000L
        val requests = AtomicInteger()
        val release = CompletableDeferred<String>()
        val coordinator = DetailLoadCoordinator<String>(
            ttlMs = 30_000L,
            maxEntries = 4,
            clockMs = { now }
        )
        val first = async {
            coordinator.load("work-1", cacheable = { it.isNotBlank() }) {
                requests.incrementAndGet()
                release.await()
            }
        }
        val second = async {
            coordinator.load("work-1", cacheable = { it.isNotBlank() }) {
                requests.incrementAndGet()
                "unexpected second request"
            }
        }
        withTimeout(3_000L) {
            while (requests.get() == 0) delay(5L)
        }
        assertEquals(1, requests.get())
        first.cancelAndJoin()
        release.complete("loaded-detail")
        assertEquals("loaded-detail", second.await())
        assertEquals("loaded-detail", coordinator.load("work-1") {
            requests.incrementAndGet()
            "cached-detail-miss"
        })
        assertEquals(1, requests.get())
        now += 30_001L
        assertEquals("fresh-detail", coordinator.load("work-1") {
            requests.incrementAndGet()
            "fresh-detail"
        })
        assertEquals(2, requests.get())
    }

    @Test fun detailDiagnosticSummaryContainsOnlyPayloadSizeAndDigest() {
        val privateDescription = "PRIVATE_DETAIL_TEXT_" + "x".repeat(20_000)
        val raw = """{"id":"work-1","title":"demo","description":"$privateDescription","video_list":[{"url":"https://cdn.example.invalid/video.mp4?n80_tk=private-token"}]}"""

        val summary = detailDiagnosticSummary(raw)

        assertTrue(summary.startsWith("detailPayload=json bytes="))
        assertTrue(summary.contains("sha256="))
        assertFalse(summary.contains("PRIVATE_DETAIL_TEXT"))
        assertFalse(summary.contains("private-token"))
        assertFalse(summary.contains("video_list"))
        assertTrue(summary.length < 128)
    }

    @Test fun rankGroupFallbackIsOnlyForTheKnownCoreTreeParserError() {        assertTrue(RankGroupFallbackPolicy.shouldFallback("beixiaoguo:catalog.rank_groups.tree:protocol"))
        assertTrue(RankGroupFallbackPolicy.shouldFallback("beixiaoguo:catalog.rank_groups.tress:protocol"))
        assertFalse(RankGroupFallbackPolicy.shouldFallback("HTTP timeout while loading catalog.rank_groups"))
        assertEquals(listOf(ShortRankGroupId.encode("all", "all_hot")), RankGroupFallbackPolicy.fallbackGroups().map { it.id })
        assertTrue(RankGroupFallbackPolicy.fallbackGroups().all { it.isFallback })
    }
}
