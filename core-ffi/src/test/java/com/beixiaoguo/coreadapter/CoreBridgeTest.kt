package com.beixiaoguo.coreadapter

import org.junit.Assert.assertEquals
import org.junit.Test

class CoreBridgeTest {
    @Test
    fun getAndHeadNeverSendOrDecodeAnyBody() {
        for (method in listOf("GET", "HEAD")) {
            assertEquals(0, decodeRequestBody(method, "null", false).size)
            assertEquals(0, decodeRequestBody(method, "YWJj", false).size)
            assertEquals(0, decodeRequestBody(method, null, true).size)
        }
    }

    @Test
    fun jsonNullIsAnEmptyBodyRatherThanLiteralBase64() {
        assertEquals(0, decodeRequestBody("POST", null, true).size)
        assertEquals(0, decodeRequestBody("POST", "null", false).size)
    }
}
