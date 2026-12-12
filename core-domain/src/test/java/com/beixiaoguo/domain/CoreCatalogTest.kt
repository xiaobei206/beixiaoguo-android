package com.beixiaoguo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CoreCatalogTest {
    @Test fun hardKeysAreSourceScoped() {
        assertNotEquals(ContentIdentity.hardWorkKey("a", "42"), ContentIdentity.hardWorkKey("b", "42"))
        assertNotEquals(ContentIdentity.hardEpisodeKey("a", "ep1"), ContentIdentity.hardEpisodeKey("b", "ep1"))
    }
    @Test fun softDedupIsConservative() {
        assertEquals(ContentIdentity.softDedupKey(" 重生后，我成了总裁！ ", 24),
            ContentIdentity.softDedupKey("重生后，我成了总裁", 24))
        assertNotEquals(ContentIdentity.softDedupKey("同名短剧", 24), ContentIdentity.softDedupKey("同名短剧", 25))
        assertEquals("", ContentIdentity.softDedupKey("同名但集数未知", 0))
    }
}
