package com.beixiaoguo.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLabCachePolicyTest {
    @Test
    fun presetsConfigureSafeDiskCacheModesAndLimits() {
        val default = PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT)
        val optimized = PlaybackLabConfig.forPreset(PlaybackLabPreset.OPTIMIZED)
        val flagship = PlaybackLabConfig.forPreset(PlaybackLabPreset.FLAGSHIP)

        assertEquals(DiskCacheMode.ON_DEMAND, default.diskMode)
        assertTrue(default.diskLimitMiB > 0)

        assertEquals(DiskCacheMode.ACTIVE, optimized.diskMode)
        assertEquals(2048, optimized.diskLimitMiB)

        assertEquals(DiskCacheMode.OFF, flagship.diskMode)
        assertEquals(0, flagship.diskLimitMiB)
    }

    @Test
    fun normalizationBoundsDiskCapacityAndResourcePrewarmSettings() {
        val normalized = PlaybackLabConfig(
            profileId = PlaybackLabPreset.CUSTOM.id,
            delaySeconds = 90,
            resourceDepth = 9,
            ramLimitMiB = 8192,
            diskLimitMiB = 65_000
        ).normalized()

        assertEquals(60, normalized.delaySeconds)
        assertEquals(9, normalized.resourceDepth)
        assertEquals(8192, normalized.ramLimitMiB)
        assertEquals(16 * 1024, normalized.diskLimitMiB)
    }
}
