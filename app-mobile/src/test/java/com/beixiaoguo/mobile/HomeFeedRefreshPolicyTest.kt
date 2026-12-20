package com.beixiaoguo.mobile

import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedRefreshPolicyTest {
    @Test
    fun nonEmptyFirstPageStopsSequentialRefreshImmediately() {
        assertFalse(HomeFeedRefreshPolicy.shouldFetchAnotherPage(8, true, 1))
        assertFalse(HomeFeedRefreshPolicy.shouldFetchAnotherPage(1, true, 1))
    }

    @Test
    fun emptyFirstPageMayRetryOnceButNeverLoops() {
        assertTrue(HomeFeedRefreshPolicy.shouldFetchAnotherPage(0, true, 1))
        assertFalse(HomeFeedRefreshPolicy.shouldFetchAnotherPage(0, true, 2))
        assertFalse(HomeFeedRefreshPolicy.shouldFetchAnotherPage(0, false, 1))
    }

    @Test
    fun refreshPinsCurrentCardAndDeduplicatesNewCardsAfterIt() {
        val a=WorkCard("a","A"); val b=WorkCard("b","B"); val c=WorkCard("c","C"); val d=WorkCard("d","D")
        assertEquals(listOf(a,b,c,d), HomeFeedRefreshPolicy.mergeAfterCurrent(listOf(a,b,c), listOf(a,d,d), 1, false))
        assertEquals(listOf(d), HomeFeedRefreshPolicy.mergeAfterCurrent(listOf(a,b,c), listOf(d,d), 1, true))
    }

    @Test
    fun playbackAndPrewarmShareResumeEpisodeAndSafePosition() {
        val card=WorkCard("w","短剧")
        val detail=WorkDetail(card, listOf(
            Episode("e0","第1集",0, playable=false, playabilityKnown=true),
            Episode("e1","第2集",1),
            Episode("e2","第3集",2),
        ))
        assertEquals(2, HomeFeedRefreshPolicy.targetEpisodeIndex(detail,2))
        assertEquals(1, HomeFeedRefreshPolicy.targetEpisodeIndex(detail,99))
        assertEquals(-1, HomeFeedRefreshPolicy.targetEpisodeIndex(WorkDetail(card, emptyList()), null))
        assertEquals(0L, HomeFeedRefreshPolicy.resumePositionMs(90_000L,89_000L))
        assertEquals(17_000L, HomeFeedRefreshPolicy.resumePositionMs(90_000L,20_000L))
    }
}
