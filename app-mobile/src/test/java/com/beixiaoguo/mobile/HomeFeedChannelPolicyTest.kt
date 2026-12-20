package com.beixiaoguo.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeFeedChannelPolicyTest {
    @Test
    fun restoredUnsupportedChannelsFallBackToRecommendation() {
        assertEquals("推荐", normalizeHomeFeedChannel("电影"))
        assertEquals("推荐", normalizeHomeFeedChannel("经典"))
        assertEquals("推荐", normalizeHomeFeedChannel("unknown"))
    }

    @Test
    fun allSupportedShortDramaChannelsRemainSelectable() {
        assertEquals(listOf("推荐", "真人剧", "漫剧", "找剧"), HOME_FEED_CHANNELS)
        HOME_FEED_CHANNELS.forEach { channel ->
            assertEquals(channel, normalizeHomeFeedChannel(channel))
        }
    }
}
