package com.beixiaoguo.mobile

import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeColdStartCacheTest {
    @Test
    fun currentAndNextUnviewedCardsArePrioritizedAndBounded() {
        val cards = (0 until 30).map { WorkCard(it.toString(), "剧$it") }
        val result = HomeFeedSnapshotPolicy.prioritize(
            cards = cards,
            currentIndex = 12,
            unviewedKeys = setOf(cards[13].hardKey, cards[14].hardKey, cards[15].hardKey),
        )
        assertEquals(24, result.size)
        assertEquals(cards[12].hardKey, result[0].hardKey)
        assertEquals(cards[13].hardKey, result[1].hardKey)
        assertEquals(cards[14].hardKey, result[2].hardKey)
        assertEquals(24, result.distinctBy { it.hardKey }.size)
    }

    @Test
    fun episodeHintsPersistOnlyTheFourWhitelistedMetadataFields() {
        val card = WorkCard("w", "剧")
        val detail = WorkDetail(
            card,
            listOf(
                Episode("ep-1", "第1集", 0, 12_000, rawJson = """{"url":"https://secret.invalid"}"""),
                Episode("ep-2", "第2集", 1, 24_000, rawJson = """{"url":"https://secret.invalid/2"}"""),
                Episode("ep-3", "第3集", 2, 36_000, rawJson = """{"url":"https://secret.invalid/3"}"""),
            ),
        )
        val rows = JSONObject(HomeColdStartCache.encodeEpisodeHints(mapOf(card.hardKey to detail), mapOf(card.hardKey to 2)))
            .getJSONArray(card.hardKey)
        assertEquals(1, rows.length())
        val row = rows.getJSONObject(0)
        assertEquals("ep-3", row.getString("episodeId"))
        assertEquals(setOf("episodeId", "episodeIndex", "episodeTitle", "durationMs"), row.keys().asSequence().toSet())
        assertFalse(row.toString().contains("secret.invalid"))
        assertFalse(row.toString().contains("headers"))
        assertFalse(row.toString().contains("X-BXG-Capability"))
    }

    @Test
    fun offModeDoesNotPrioritizeAnyCard() {
        val cards = listOf(WorkCard("a", "A"), WorkCard("b", "B"))
        assertTrue(HomeFeedSnapshotPolicy.prioritize(cards, 0, emptySet(), 0).isEmpty())
    }
}
