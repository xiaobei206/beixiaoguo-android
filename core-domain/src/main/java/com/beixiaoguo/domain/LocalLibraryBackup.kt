package com.beixiaoguo.domain

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

internal data class LocalLibraryBackupProgress(
    val key: String,
    val episodeId: String,
    val episodeIndex: Int,
    val positionMs: Long,
    val updatedAtMs: Long
)

internal data class LocalLibraryBackupDocument(
    val createdAtMs: Long,
    val favorites: List<WorkCard>,
    val followUps: List<WorkCard>,
    val history: List<WorkCard>,
    val ignoredWorkKeys: List<String>,
    val seenIds: List<String>,
    val searchHistory: List<String>,
    val progress: List<LocalLibraryBackupProgress>
)

data class LocalLibraryImportSummary(
    val favoritesAdded: Int,
    val followUpsAdded: Int,
    val historyAdded: Int,
    val searchTermsAdded: Int,
    val progressUpdated: Int
)

/** Versioned, bounded JSON export format. Import always merges; it never clears local data. */
internal object LocalLibraryBackupCodec {
    const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
    const val MAX_FAVORITES = 500
    const val MAX_FOLLOW_UPS = 500
    const val MAX_HISTORY = 100
    const val MAX_IGNORED = 2_000
    const val MAX_SEEN = 5_000
    const val MAX_SEARCH_HISTORY = 30
    const val MAX_PROGRESS = 2_000

    private const val FORMAT = "beixiaoguo-local-library-backup"
    private const val SCHEMA_VERSION = 1

    fun encode(document: LocalLibraryBackupDocument): String {
        require(document.favorites.size <= MAX_FAVORITES) { "Too many favorites in backup" }
        require(document.followUps.size <= MAX_FOLLOW_UPS) { "Too many follow-up entries in backup" }
        require(document.history.size <= MAX_HISTORY) { "Too many history entries in backup" }
        require(document.ignoredWorkKeys.size <= MAX_IGNORED) { "Too many ignored IDs in backup" }
        require(document.seenIds.size <= MAX_SEEN) { "Too many seen IDs in backup" }
        require(document.searchHistory.size <= MAX_SEARCH_HISTORY) { "Too many search terms in backup" }
        require(document.progress.size <= MAX_PROGRESS) { "Too many progress entries in backup" }

        val root = JSONObject()
            .put("format", FORMAT)
            .put("schema_version", SCHEMA_VERSION)
            .put("created_at_ms", document.createdAtMs.coerceAtLeast(0L))
            .put("favorites", cardArray(document.favorites))
            .put("followups", cardArray(document.followUps))
            .put("history", cardArray(document.history))
            .put("ignored_work_keys", stringArray(document.ignoredWorkKeys))
            .put("seen_ids", stringArray(document.seenIds))
            .put("search_history", stringArray(document.searchHistory))
            .put("progress", JSONArray().apply {
                document.progress.forEach { row ->
                    put(JSONObject()
                        .put("key", row.key)
                        .put("episode_id", row.episodeId)
                        .put("episode_index", row.episodeIndex.coerceAtLeast(0))
                        .put("position_ms", row.positionMs.coerceAtLeast(0L))
                        .put("updated_at_ms", row.updatedAtMs.coerceAtLeast(0L)))
                }
            })
        val output = root.toString()
        require(output.toByteArray(StandardCharsets.UTF_8).size <= MAX_BACKUP_BYTES) {
            "Backup exceeds the 8 MiB size limit"
        }
        return output
    }

    fun decode(raw: String): LocalLibraryBackupDocument {
        require(raw.toByteArray(StandardCharsets.UTF_8).size <= MAX_BACKUP_BYTES) {
            "Backup exceeds the 8 MiB size limit"
        }
        val root = try {
            JSONObject(raw)
        } catch (_: Exception) {
            throw IllegalArgumentException("Backup is not valid JSON")
        }
        require(root.optString("format") == FORMAT) { "This is not a Beixiaoguo library backup" }
        require(root.optInt("schema_version", -1) == SCHEMA_VERSION) { "Unsupported backup version" }
        val createdAt = root.optLong("created_at_ms", 0L)
        require(createdAt >= 0L) { "Invalid backup timestamp" }

        val favorites = readCards(root, "favorites", MAX_FAVORITES)
        val followUps = readCards(root, "followups", MAX_FOLLOW_UPS)
        val history = readCards(root, "history", MAX_HISTORY)
        val ignored = readStrings(root, "ignored_work_keys", MAX_IGNORED, 512)
        val seen = readStrings(root, "seen_ids", MAX_SEEN, 256)
        val search = readStrings(root, "search_history", MAX_SEARCH_HISTORY, 128)
        val progressArray = root.optJSONArray("progress")
            ?: throw IllegalArgumentException("Backup is missing progress data")
        require(progressArray.length() <= MAX_PROGRESS) { "Too many progress entries in backup" }
        val progress = LinkedHashMap<String, LocalLibraryBackupProgress>()
        for (index in 0 until progressArray.length()) {
            val row = progressArray.optJSONObject(index)
                ?: throw IllegalArgumentException("Malformed progress entry at index $index")
            val key = row.optString("key", "")
            val episodeId = row.optString("episode_id", "")
            val episodeIndex = row.optInt("episode_index", -1)
            val positionMs = row.optLong("position_ms", -1L)
            val updatedAtMs = row.optLong("updated_at_ms", -1L)
            require(key.startsWith("progress:") && key.length in 11..520 && !hasControlChars(key)) {
                "Invalid progress key"
            }
            require(episodeId.length <= 256 && !hasControlChars(episodeId)) { "Invalid episode ID in progress" }
            require(episodeIndex in 0..100_000) { "Invalid episode index in progress" }
            require(positionMs >= 0L && updatedAtMs >= 0L) { "Invalid playback progress value" }
            val record = LocalLibraryBackupProgress(key, episodeId, episodeIndex, positionMs, updatedAtMs)
            val previous = progress[key]
            if (previous == null || record.updatedAtMs > previous.updatedAtMs) progress[key] = record
        }
        return LocalLibraryBackupDocument(
            createdAtMs = createdAt,
            favorites = favorites,
            followUps = followUps,
            history = history,
            ignoredWorkKeys = ignored,
            seenIds = seen,
            searchHistory = search,
            progress = progress.values.toList()
        )
    }

    private fun readCards(root: JSONObject, key: String, limit: Int): List<WorkCard> {
        val array = root.optJSONArray(key) ?: throw IllegalArgumentException("Backup is missing $key")
        require(array.length() <= limit) { "Too many $key entries in backup" }
        val cards = mutableListOf<WorkCard>()
        val seen = HashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: throw IllegalArgumentException("Malformed $key entry at index $index")
            val rawId = item.opt("id")
            val rawTitle = item.opt("title")
            require(rawId is String && rawId.isNotBlank() && rawId.length <= 256 && !hasControlChars(rawId)) {
                "Invalid work ID in $key"
            }
            require(rawTitle is String && rawTitle.isNotBlank() && rawTitle.length <= 512 && !hasControlChars(rawTitle)) {
                "Invalid work title in $key"
            }
            val card = try {
                WorkCard.fromStoredJson(item)
            } catch (_: Exception) {
                throw IllegalArgumentException("Malformed $key entry at index $index")
            }
            require(card.sourceId.isNotBlank() && card.sourceId.length <= 128 && !hasControlChars(card.sourceId)) {
                "Invalid source ID in $key"
            }
            require(card.description.length <= 8_192 && card.coverUrl.length <= 8_192) {
                "Work metadata is too large in $key"
            }
            require(card.episodeCount in 0..100_000) { "Invalid episode count in $key" }
            if (seen.add(card.hardKey)) cards += card
        }
        return cards
    }

    private fun readStrings(root: JSONObject, key: String, limit: Int, maxLength: Int): List<String> {
        val array = root.optJSONArray(key) ?: throw IllegalArgumentException("Backup is missing $key")
        require(array.length() <= limit) { "Too many $key entries in backup" }
        val values = LinkedHashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.opt(index)
            require(item is String) { "Malformed $key entry at index $index" }
            val value = item.trim()
            if (value.isEmpty()) continue
            require(value.length <= maxLength && !hasControlChars(value)) { "Invalid value in $key" }
            values += value
        }
        return values.toList()
    }

    private fun cardArray(cards: List<WorkCard>) = JSONArray().apply {
        cards.forEach { put(JSONObject(it.storedJson())) }
    }

    private fun stringArray(values: List<String>) = JSONArray().apply {
        values.forEach { put(it) }
    }

    private fun hasControlChars(value: String): Boolean = value.any { it.code < 0x20 || it.code == 0x7f }
}

/** Storage Access Framework bridge; all JSON and file I/O is kept off the UI thread. */
object LocalLibraryBackupIO {
    suspend fun exportToUri(context: Context, uri: Uri, library: LocalLibraryStore) =
        withContext(Dispatchers.IO) {
            val bytes = library.exportBackup().toByteArray(StandardCharsets.UTF_8)
            require(bytes.size <= LocalLibraryBackupCodec.MAX_BACKUP_BYTES) { "Backup exceeds the 8 MiB size limit" }
            val output = context.applicationContext.contentResolver.openOutputStream(uri, "wt")
                ?: throw IllegalStateException("Could not open the selected backup destination")
            output.use { it.write(bytes) }
        }

    suspend fun importFromUri(context: Context, uri: Uri, library: LocalLibraryStore): LocalLibraryImportSummary =
        withContext(Dispatchers.IO) {
            val input = context.applicationContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open the selected backup file")
            val bytes = input.use { readBounded(it, LocalLibraryBackupCodec.MAX_BACKUP_BYTES) }
            library.importBackup(String(bytes, StandardCharsets.UTF_8))
        }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "Backup exceeds the 8 MiB size limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}