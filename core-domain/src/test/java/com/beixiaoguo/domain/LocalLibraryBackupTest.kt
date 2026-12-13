package com.beixiaoguo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class LocalLibraryBackupTest {
    private fun sample() = LocalLibraryBackupDocument(
        createdAtMs = 1_765_000_000_000L,
        favorites = listOf(WorkCard("42", "测试短剧", "简介", "https://img.invalid/42.jpg", 24)),
        followUps = listOf(WorkCard("43", "追更短剧", episodeCount = 12)),
        history = listOf(WorkCard("44", "历史短剧", episodeCount = 8)),
        ignoredWorkKeys = listOf("beixiaoguo-core:45"),
        seenIds = listOf("42", "43"),
        searchHistory = listOf("重生", "总裁"),
        progress = listOf(
            LocalLibraryBackupProgress(
                key = "progress:beixiaoguo-core:42",
                episodeId = "episode-3",
                episodeIndex = 2,
                positionMs = 187_000L,
                updatedAtMs = 1_765_000_001_000L
            )
        )
    )

    @Test fun backupRoundTripsLibraryAndProgressFields() {
        val encoded = LocalLibraryBackupCodec.encode(sample())
        val decoded = LocalLibraryBackupCodec.decode(encoded)

        assertEquals(1, decoded.favorites.size)
        assertEquals("42", decoded.favorites.single().id)
        assertEquals("测试短剧", decoded.favorites.single().title)
        assertEquals("https://img.invalid/42.jpg", decoded.favorites.single().coverUrl)
        assertEquals(1, decoded.followUps.size)
        assertEquals("43", decoded.followUps.single().id)
        assertEquals(listOf("beixiaoguo-core:45"), decoded.ignoredWorkKeys)
        assertEquals(listOf("42", "43"), decoded.seenIds)
        assertEquals(listOf("重生", "总裁"), decoded.searchHistory)
        assertEquals("episode-3", decoded.progress.single().episodeId)
        assertEquals(187_000L, decoded.progress.single().positionMs)
    }

    @Test fun backupRejectsUnknownFormatAndFutureSchema() {
        val encoded = LocalLibraryBackupCodec.encode(sample())
        val root = JSONObject(encoded).put("schema_version", 99)
        val error = runCatching { LocalLibraryBackupCodec.decode(root.toString()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Unsupported backup version"))
        assertFalse(runCatching {
            LocalLibraryBackupCodec.decode(encoded.replace("beixiaoguo-local-library-backup", "other-format"))
        }.isSuccess)
    }

    @Test fun backupRejectsMalformedRowsBeforeImportCanMutatePreferences() {
        val root = JSONObject(LocalLibraryBackupCodec.encode(sample()))
        root.put("favorites", org.json.JSONArray().put(JSONObject().put("id", "42")))
        val error = runCatching { LocalLibraryBackupCodec.decode(root.toString()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Invalid work title"))
    }

    @Test fun backupRejectsPayloadLargerThanEightMiBBeforeParsing() {
        val raw = " ".repeat(LocalLibraryBackupCodec.MAX_BACKUP_BYTES + 1)
        val error = runCatching { LocalLibraryBackupCodec.decode(raw) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("8 MiB"))
    }

    @Test fun backupRejectsProgressWithNegativePosition() {
        val root = JSONObject(LocalLibraryBackupCodec.encode(sample()))
        val progress = root.optJSONArray("progress")!!
        progress.put(0, JSONObject()
            .put("key", "progress:beixiaoguo-core:42")
            .put("episode_id", "episode-3")
            .put("episode_index", 2)
            .put("position_ms", -1)
            .put("updated_at_ms", 1_765_000_001_000L))
        val error = runCatching { LocalLibraryBackupCodec.decode(root.toString()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Invalid playback progress"))
    }
}