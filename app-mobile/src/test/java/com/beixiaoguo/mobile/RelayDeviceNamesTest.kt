package com.beixiaoguo.mobile

import com.beixiaoguo.mobile.cast.RelayDeviceNames
import org.junit.Assert.assertEquals
import org.junit.Test

class RelayDeviceNamesTest {
    @Test
    fun mapsRedmiModelCodesToSalesNames() {
        assertEquals("Redmi K50", RelayDeviceNames.readableModelName("Xiaomi 22041211AC"))
        assertEquals("REDMI K80 Pro ALSC", RelayDeviceNames.readableModelName("24127RK2CC"))
        assertEquals("REDMI K90 Pro Max ALSC", RelayDeviceNames.readableModelName("25102RK69C"))
        assertEquals("iPhone 11", RelayDeviceNames.readableModelName("iPhone12,1"))
        assertEquals("iPhone 17 Pro Max", RelayDeviceNames.readableModelName("iPhone18,2"))
    }

    @Test
    fun displaysOnlyTheExistingShortCodeUnderAPhoneModel() {
        assertEquals("编号 a21521", RelayDeviceNames.detail("Redmi K50", "Xiaomi", "Redmi K50", "a21521", true))
    }

    @Test
    fun keepsTvNamesUntouched() {
        assertEquals("客厅电视", RelayDeviceNames.discoveredDisplayName("客厅电视", "Example", "TV-1", false, "tv-service"))
    }
}
