package com.beixiaoguo.mobile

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
}
