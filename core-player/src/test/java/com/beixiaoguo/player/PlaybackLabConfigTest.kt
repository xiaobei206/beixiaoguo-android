package com.beixiaoguo.player

import org.json.JSONObject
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

    @Test fun schemaV8PersistsTransitionParametersAndMigratesLegacyToClassic() {
        val legacy = JSONObject()
            .put("schemaVersion", 7)
            .put("profileId", PlaybackLabPreset.CUSTOM.id)
            .put("backCacheEpisodes", 99)
        val migrated = PlaybackLabConfig.fromJson(legacy)
        assertEquals(EpisodeTransitionMode.CLASSIC.id, migrated.transitionModeId)
        assertEquals(50, migrated.backCacheEpisodes)
        assertEquals(8, migrated.toJson().optInt("schemaVersion"))

        val configured = PlaybackLabConfig(
            profileId = PlaybackLabPreset.CUSTOM.id,
            transitionModeId = EpisodeTransitionMode.QUEUE.id,
            queueLeadSeconds = 999,
            relayLeadSeconds = 0,
            relayHandoffLeadMs = 306,
            suppressControlsOnAutoNext = false,
        ).normalized()
        assertEquals(120, configured.queueLeadSeconds)
        assertEquals(3, configured.relayLeadSeconds)
        assertEquals(300, configured.relayHandoffLeadMs)
        assertEquals(false, PlaybackLabConfig.fromJson(configured.toJson()).suppressControlsOnAutoNext)
        assertEquals(EpisodeTransitionMode.QUEUE.id, PlaybackLabConfig.fromJson(configured.toJson()).transitionModeId)
    }

    @Test fun presetsExposeDifferentUsefulFeedBufferBudgets() {
        assertEquals(3, PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT).homeFeedBufferCount)
        assertEquals(5, PlaybackLabConfig.forPreset(PlaybackLabPreset.OPTIMIZED).homeFeedBufferCount)
        assertEquals(8, PlaybackLabConfig.forPreset(PlaybackLabPreset.FLAGSHIP).homeFeedBufferCount)
    }
}
