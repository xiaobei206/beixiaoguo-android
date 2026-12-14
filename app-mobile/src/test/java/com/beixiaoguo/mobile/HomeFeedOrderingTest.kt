package com.beixiaoguo.mobile

import com.beixiaoguo.domain.WorkCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedOrderingTest {
    private fun card(id: String) = WorkCard(id = id, title = "剧$id")

    @Test fun unseenWorksArePlacedBeforeRecentlySeenAndDuplicatesAreRemoved() {
        val a = card("a")
        val b = card("b")
        val c = card("c")
        val ordered = HomeFeedOrdering.shuffle(listOf(a, b, c, a), setOf(b.hardKey), seed = 101L)
        assertEquals(3, ordered.size)
        assertTrue(ordered.dropLast(1).none { it.hardKey == b.hardKey })
        assertEquals(b.hardKey, ordered.last().hardKey)
    }

    @Test fun shuffleIsRepeatableForASeedButDifferentBetweenSessions() {
        val cards = (0 until 12).map { card(it.toString()) }
        val first = HomeFeedOrdering.shuffle(cards, emptySet(), seed = 1L).map { it.id }
        val second = HomeFeedOrdering.shuffle(cards, emptySet(), seed = 2L).map { it.id }
        assertEquals(first, HomeFeedOrdering.shuffle(cards, emptySet(), seed = 1L).map { it.id })
        assertTrue(first != second)
    }
}
