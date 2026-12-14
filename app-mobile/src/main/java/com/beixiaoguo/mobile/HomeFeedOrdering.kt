package com.beixiaoguo.mobile

import com.beixiaoguo.domain.WorkCard
import kotlin.random.Random

internal object HomeFeedOrdering {
    fun shuffle(
        cards: List<WorkCard>,
        recentlySeenKeys: Set<String>,
        seed: Long = System.nanoTime(),
    ): List<WorkCard> {
        val unique = cards.distinctBy { it.hardKey }
        val fresh = unique.filterNot { it.hardKey in recentlySeenKeys }.shuffled(Random(seed))
        val seen = unique.filter { it.hardKey in recentlySeenKeys }
            .shuffled(Random(seed xor -7046029254386353131L))
        return fresh + seen
    }
}
