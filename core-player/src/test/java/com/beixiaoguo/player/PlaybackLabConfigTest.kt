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

    @Test fun schemaV9PersistsHomeFeedParametersAndMigratesV7V8() {
        val legacy = JSONObject()
            .put("schemaVersion", 7)
            .put("profileId", PlaybackLabPreset.CUSTOM.id)
            .put("backCacheEpisodes", 99)
        val migrated = PlaybackLabConfig.fromJson(legacy)
        assertEquals(EpisodeTransitionMode.CLASSIC.id, migrated.transitionModeId)
        assertEquals(50, migrated.backCacheEpisodes)
        assertEquals(9, migrated.toJson().optInt("schemaVersion"))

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

    @Test fun presetsExposeRealMediaPrefetchDepthAndHomeFeedBudget() {
        val default = PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT)
        val optimized = PlaybackLabConfig.forPreset(PlaybackLabPreset.OPTIMIZED)
        val flagship = PlaybackLabConfig.forPreset(PlaybackLabPreset.FLAGSHIP)
        assertEquals(true, default.ramCacheEnabled)
        assertEquals(256, default.ramLimitMiB)
        assertEquals(2, default.homeFeedBodyDepth)
        assertEquals(0, default.mediaPrefetchDepth)
        assertEquals(2, optimized.mediaPrefetchDepth)
        assertEquals(8, flagship.mediaPrefetchDepth)
        assertEquals(3, default.homeFeedMetaDepth)
        assertEquals(6, optimized.homeFeedMetaDepth)
        assertEquals(15, flagship.homeFeedMetaDepth)
        assertEquals(1024, optimized.ramLimitMiB)
        assertEquals(4096, flagship.ramLimitMiB)
        assertEquals(10, flagship.homeFeedBackCacheWorks)
    }

    @Test fun schemaV9NormalizesExpandedBoundsAndRoundTripsHomeFields() {
        val config = PlaybackLabConfig(
            resourceDepth = 99, mediaPrefetchDepth = 18, ramLimitMiB = 9000,
            homeFeedMetaDepth = 30, homeFeedBodyDepth = 20, homeFeedBodyCapMiB = 128,
            homeFeedBackCacheWorks = 20, homeColdStartCacheModeId = "metadata_and_clear_starter",
            homeColdStartStarterLimitMiB = 256,
        ).normalized()
        assertEquals(20, config.resourceDepth)
        assertEquals(8192, config.ramLimitMiB)
        val roundTrip = PlaybackLabConfig.fromJson(config.toJson())
        assertEquals(30, roundTrip.homeFeedMetaDepth)
        assertEquals(20, roundTrip.homeFeedBodyDepth)
        assertEquals(128, roundTrip.homeFeedBodyCapMiB)
        assertEquals("metadata_and_clear_starter", roundTrip.homeColdStartCacheModeId)
        assertEquals(256, roundTrip.homeColdStartStarterLimitMiB)
    }
}
