package com.beixiaoguo.mobile.cast

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class PhoneHandoffReceiverTest {
    @Test
    fun deviceInfoRequestIsSideEffectFreeAndStrictlyVersioned() {
        val valid = JSONObject()
            .put("protocol", 1)
            .put("type", "device_info")
            .put("transferId", "probe-123")
        assertEquals("probe-123", parsePhoneHandoffDeviceInfoRequest(valid.toString()))
        assertNull(parsePhoneHandoffDeviceInfoRequest(valid.put("protocol", 2).toString()))
        assertNull(parsePhoneHandoffDeviceInfoRequest(valid.put("protocol", 1).put("type", "play").toString()))
    }

    @Test
    fun playRequestUsesSevenDayLimitAndValidatesTarget() {
        val request = JSONObject()
            .put("protocol", 1)
            .put("type", "play")
            .put("transferId", "transfer-1")
            .put("targetDeviceId", "target-device")
            .put("seriesId", "series-7")
            .put("seriesTitle", "测试短剧")
            .put("episode", 31)
            .put("positionMs", 604_800_000L)
            .put("senderDeviceType", "phone")
            .put("senderPlatform", "android")
        assertNotNull(parsePhoneHandoffRequest(request.toString(), "target-device"))
        assertNull(parsePhoneHandoffRequest(request.put("positionMs", 604_800_001L).toString(), "target-device"))
        assertNull(parsePhoneHandoffRequest(request.put("positionMs", 1000L).toString(), "other-device"))
    }
}
