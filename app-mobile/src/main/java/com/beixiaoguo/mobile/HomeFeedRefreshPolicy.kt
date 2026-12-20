package com.beixiaoguo.mobile

import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail

/** Keep first paint immediate and prevent refresh from changing the card under playback. */
internal object HomeFeedRefreshPolicy {
    fun shouldFetchAnotherPage(collectedCardCount: Int, hasMore: Boolean, attempts: Int): Boolean =
        collectedCardCount == 0 && hasMore && attempts < 2

    fun mergeAfterCurrent(
        current: List<WorkCard>,
        incoming: List<WorkCard>,
        currentIndex: Int,
        replace: Boolean,
    ): List<WorkCard> {
        val fresh = incoming.distinctBy { it.hardKey }
        if (replace || current.isEmpty()) return fresh
        val pinCount = (currentIndex.coerceAtLeast(0) + 1).coerceAtMost(current.size)
        val pinned = current.take(pinCount)
        val tail = (current.drop(pinCount) + fresh).distinctBy { it.hardKey }
        return (pinned + tail).distinctBy { it.hardKey }
    }

    /** Use one policy for feed prewarm and the actual play action. */
    fun targetEpisodeIndex(detail: WorkDetail, savedIndex: Int?): Int {
        val playable = detail.episodes.withIndex()
            .filter { it.value.playable || !it.value.playabilityKnown }
            .map { it.index }
        if (playable.isEmpty()) return -1
        return savedIndex?.takeIf { it in playable } ?: playable.first()
    }

    fun resumePositionMs(durationMs: Long, rawPositionMs: Long): Long {
        if (rawPositionMs <= 3_000L || (durationMs > 6_000L && rawPositionMs >= durationMs - 3_000L)) return 0L
        return (rawPositionMs - 3_000L).coerceAtLeast(0L)
    }
}
