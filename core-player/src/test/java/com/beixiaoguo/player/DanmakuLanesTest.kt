package com.beixiaoguo.player

import com.beixiaoguo.domain.DanmakuComment
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuLanesTest {
    @Test
    fun sameLaneFlightsDoNotOverlapOrOvertake() {
        val comments = listOf(
            DanmakuComment("a", "第一条弹幕", 0L),
            DanmakuComment("b", "第二条弹幕", 10_000L),
            DanmakuComment("c", "第三条弹幕", 20_000L),
        )
        val lanes = DanmakuLanes(comments, screenEms = 100f, laneCount = 1)

        assertTrue(lanes.flights.size == 3)
        lanes.flights.zipWithNext().forEach { (first, next) ->
            assertTrue("next flight overlaps previous", next.enterMs >= first.leaveMs)
            assertTrue("flight leave time must follow entry", first.leaveMs > first.enterMs)
        }
    }
}
