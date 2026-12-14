package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackLabConfigTest {
    @Test fun homeFeedBufferCountIsBoundedAndPersistsInLocalConfigJson() {
        assertEquals(0, PlaybackLabConfig(homeFeedBufferCount = -3).normalized().homeFeedBufferCount)
        assertEquals(8, PlaybackLabConfig(homeFeedBufferCount = 99).normalized().homeFeedBufferCount)
        val config = PlaybackLabConfig(
            profileId = PlaybackLabPreset.CUSTOM.id,
            homeFeedBufferCount = 6,
        ).normalized()
        assertEquals(6, PlaybackLabConfig.fromJson(config.toJson()).homeFeedBufferCount)
    }

    @Test fun presetsExposeDifferentUsefulFeedBufferBudgets() {
        assertEquals(3, PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT).homeFeedBufferCount)
        assertEquals(5, PlaybackLabConfig.forPreset(PlaybackLabPreset.OPTIMIZED).homeFeedBufferCount)
        assertEquals(8, PlaybackLabConfig.forPreset(PlaybackLabPreset.FLAGSHIP).homeFeedBufferCount)
    }
}
