package com.beixiaoguo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchRelevanceTest {
    @Test
    fun filtersOutCoreFallbackItemsThatDoNotMatchTheQuery() {
        val cards = listOf(
            WorkCard(id = "1", title = "伪人归来"),
            WorkCard(id = "2", title = "豪门千金", description = "伪人身份曝光"),
            WorkCard(id = "3", title = "总裁别追了"),
        )

        val relevant = CatalogSearchRelevance.filterRelevant(cards, "伪人")

        assertEquals(listOf("1", "2"), relevant.map { it.id })
        assertEquals(2, CatalogSearchRelevance.matchCount(cards, "伪人"))
    }

    @Test
    fun groupsSeasonTitlesInNumericalOrderWithoutDroppingCards() {
        val cards = listOf(
            WorkCard(id = "a", title = "重生之我在豪门当保姆第3季"),
            WorkCard(id = "b", title = "无关短剧"),
            WorkCard(id = "c", title = "重生之我在豪门当保姆第1季"),
            WorkCard(id = "d", title = "重生之我在豪门当保姆第2季"),
        )

        val ordered = CatalogSearchRelevance.orderSeasons(cards)

        assertEquals(listOf("c", "d", "a", "b"), ordered.map { it.id })
        assertEquals(cards.size, ordered.size)
        assertTrue(ordered.all { it in cards })
    }
}
