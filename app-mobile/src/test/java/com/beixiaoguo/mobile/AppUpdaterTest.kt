package com.beixiaoguo.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun comparesNumericVersionsInsteadOfLexicographicText() {
        assertTrue(AppUpdater.compareVersions("0.1.10", "0.1.9") > 0)
        assertTrue(AppUpdater.compareVersions("1.10.0", "1.9.99") > 0)
        assertEquals(0, AppUpdater.compareVersions("v0.1.7", "0.1.7"))
        assertTrue(AppUpdater.compareVersions("0.1.7", "0.1.8") < 0)
    }
}
