package com.beixiaoguo.mobile

/** A non-empty first page must render immediately; only one empty-page retry is allowed. */
internal object HomeFeedRefreshPolicy {
    fun shouldFetchAnotherPage(collectedCardCount: Int, hasMore: Boolean, attempts: Int): Boolean =
        collectedCardCount == 0 && hasMore && attempts < 2
}
