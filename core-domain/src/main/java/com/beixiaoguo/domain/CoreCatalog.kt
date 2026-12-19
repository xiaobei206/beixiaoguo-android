package com.beixiaoguo.domain

import android.content.Context
import com.beixiaoguo.core.BeixiaoguoClient
import com.beixiaoguo.core.CoreException
import com.beixiaoguo.coreadapter.DiagnosticPayloadSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Android org.json may stringify explicit JSON null as the literal "null". */
internal fun JSONObject.optNonNullString(key: String): String {
    if (isNull(key)) return ""
    return optString(key, "").trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
}

data class WorkCard(
    val id: String,
    val title: String,
    val description: String = "",
    val coverUrl: String = "",
    val episodeCount: Int = 0,
    /** Hard identities remain source-scoped; title similarity is only a display hint. */
    val sourceId: String = "beixiaoguo-core",
    val rawJson: String = "{}"
) {
    val hardKey: String get() = sourceId + ":" + id
    fun storedJson(): String = JSONObject()
        .put("id", id).put("title", title).put("description", description)
        .put("cover_url", coverUrl).put("episode_count", episodeCount)
        .put("source_id", sourceId).toString()

    companion object {
        fun fromStoredJson(value: JSONObject) = WorkCard(
            id = value.optString("id"),
            title = value.optString("title", "未命名短剧"),
            description = value.optString("description"),
            coverUrl = value.optString("cover_url"),
            episodeCount = value.optInt("episode_count"),
            sourceId = value.optString("source_id", "beixiaoguo-core"),
            rawJson = value.optString("raw_json", "{}")
        )
    }
}

data class Episode(
    val id: String,
    val title: String,
    val index: Int,
    val durationMs: Long = 0L,
    val rawJson: String = "{}",
    val playable: Boolean = true,
    val playabilityKnown: Boolean = false
)
internal fun detailDiagnosticSummary(raw: String): String {
    val summary = DiagnosticPayloadSummary.summarizeJson(raw)
    val metadata = Regex("""json bytes=[0-9]+; sha256=[0-9a-f]{64}""").find(summary)?.value
    return if (metadata != null) "detailPayload=" + metadata
    else "detailPayloadChars=" + raw.length
}

data class WorkDetail(
    val card: WorkCard,
    val episodes: List<Episode>,
    val synopsis: String = "",
    val rawJson: String = "{}",
    /** Bounded payload metadata only; never raw detail JSON, URLs, or headers. */
    val diagnosticSummary: String = ""
)
data class PlaybackProgress(val workId: String, val episodeId: String, val episodeIndex: Int, val positionMs: Long, val updatedAtMs: Long)
data class FollowUpNotice(val card: WorkCard, val previousEpisodeCount: Int, val currentEpisodeCount: Int)

internal object EpisodeCountResolution {
    fun resolve(reported: Int, parsedPlayableEpisodes: Int, fallback: Int): Int =
        reported.takeIf { it > 0 }
            ?: parsedPlayableEpisodes.takeIf { it > 0 }
            ?: fallback.coerceAtLeast(0)
}
data class CatalogPage(val items: List<WorkCard>, val cursor: String, val hasMore: Boolean)
data class RankGroup(val id: String, val name: String, val isFallback: Boolean = false)

data class RankBoardTab(val id: String, val name: String, val groupId: String, val selected: Boolean = false)
data class RankContentTab(
    val id: String,
    val name: String,
    val selected: Boolean = false,
    val boards: List<RankBoardTab> = emptyList()
)
data class HotBoard(val name: String, val items: List<RankedWork>)

/** A selector-backed short-drama fallback, never an ebook/classic tab. */
internal object RankGroupFallbackPolicy {
    private val defaults = listOf(
        RankGroup(ShortRankGroupId.encode("all", "all_hot"), "短剧热搜榜", isFallback = true)
    )

    fun fallbackGroups(): List<RankGroup> = defaults

    fun shouldFallback(message: String): Boolean {
        val normalized = message.lowercase(Locale.ROOT)
        return normalized.contains("catalog.rank_groups.tree") ||
            normalized.contains("catalog.rank_groups.tress") ||
            (normalized.contains("rank_groups") && normalized.contains("protocol") &&
                (normalized.contains("tree") || normalized.contains("tress") || normalized.contains("node limit")))
    }
}
data class RankedWork(val card: WorkCard, val rank: Int, val score: String = "", val author: String = "")
data class RankPage(val items: List<RankedWork>, val hasMore: Boolean, val nextOffset: Int)
data class ReleaseEntry(
    val card: WorkCard,
    val online: Boolean,
    val publishAt: String = "",
    val heat: String = "",
    val note: String = "",
    val categories: List<String> = emptyList()
)
data class ReleasePage(
    val date: String,
    val dates: List<String>,
    val items: List<ReleaseEntry>,
    val hasMore: Boolean,
    val cursor: String
)

data class DanmakuComment(
    val id: String,
    val text: String,
    val offsetMs: Long,
    val likes: Long = 0L,
    val plusOnes: Long = 0L
)

data class DanmakuPage(
    val items: List<DanmakuComment>,
    val cursor: String,
    val hasMore: Boolean,
    val startMs: Long,
    val endMs: Long,
    val total: Long
)

/** Do not use soft keys for persisted progress, bookmarks, or episode identity. */
object ContentIdentity {
    fun hardWorkKey(sourceId: String, sourceWorkId: String) = sourceId.trim() + ":" + sourceWorkId.trim()
    fun hardEpisodeKey(sourceId: String, sourceEpisodeId: String) = sourceId.trim() + ":" + sourceEpisodeId.trim()
    fun softDedupKey(title: String, episodeCount: Int): String {
        val normalized = Normalizer.normalize(title, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return if (normalized.isBlank() || episodeCount <= 0) "" else normalized + "#" + episodeCount
    }
}

/**
 * Shares one independent in-flight loader per key and caches successful values briefly.
 * Awaiter cancellation must not cancel a request shared by another UI effect.
 */
internal class DetailLoadCoordinator<T>(
    private val ttlMs: Long = 30_000L,
    private val maxEntries: Int = 64,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private data class Entry<T>(val value: T, val fetchedAtMs: Long)

    private val lock = Any()
    private val cache = LinkedHashMap<String, Entry<T>>()
    private val inFlight = HashMap<String, Deferred<T>>()

    init {
        require(ttlMs > 0L)
        require(maxEntries > 0)
    }

    suspend fun load(key: String, cacheable: (T) -> Boolean = { true }, loader: suspend () -> T): T {
        require(key.isNotBlank())
        val pending = synchronized(lock) {
            val now = clockMs()
            val cached = cache[key]
            if (cached != null) {
                if (now >= cached.fetchedAtMs && now - cached.fetchedAtMs < ttlMs) {
                    return cached.value
                }
                cache.remove(key)
            }
            inFlight[key] ?: run {
                lateinit var created: Deferred<T>
                created = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        val value = loader()
                        if (cacheable(value)) {
                            synchronized(lock) {
                                cache[key] = Entry(value, clockMs())
                                while (cache.size > maxEntries) {
                                    val oldest = cache.entries.firstOrNull()?.key ?: break
                                    cache.remove(oldest)
                                }
                            }
                        }
                        value
                    } finally {
                        synchronized(lock) {
                            if (inFlight[key] === created) inFlight.remove(key)
                        }
                    }
                }
                inFlight[key] = created
                created
            }
        }
        pending.start()
        return pending.await()
    }
}

internal data class ShortRankGroupSelection(val content: String, val board: String)

internal object ShortRankGroupId {
    private const val SEPARATOR = "::"

    fun encode(content: String, board: String): String = content + SEPARATOR + board

    fun decode(value: String): ShortRankGroupSelection? {
        val separator = value.indexOf(SEPARATOR)
        if (separator <= 0) return null
        val content = value.substring(0, separator)
        val board = value.substring(separator + SEPARATOR.length)
        if (content.isBlank() || board.contains(SEPARATOR)) return null
        return ShortRankGroupSelection(content, board)
    }
}

/** Local-first library with synchronized in-memory snapshots to keep Compose reads cheap. */
class LocalLibraryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("beixiaoguo-library-v1", Context.MODE_PRIVATE)
    private var favoritesCache: List<WorkCard>? = null
    private var followUpsCache: List<WorkCard>? = null
    private var historyCache: List<WorkCard>? = null
    private var ignoredCache: Set<String>? = null
    private var seenCache: Set<String>? = null
    private var searchHistoryCache: List<String>? = null

    @Synchronized fun isFavorite(card: WorkCard) = favorites().any { it.hardKey == card.hardKey }
    @Synchronized fun isFollowing(card: WorkCard) = followUps().any { it.hardKey == card.hardKey }

    @Synchronized fun toggleFavorite(card: WorkCard): Boolean {
        val rows = favorites().toMutableList()
        val removed = rows.removeAll { it.hardKey == card.hardKey }
        if (!removed) rows.add(0, card)
        saveCards("favorites", rows.take(500))
        return !removed
    }

    @Synchronized fun toggleFollowUp(card: WorkCard): Boolean {
        val rows = followUps().toMutableList()
        val removed = rows.removeAll { it.hardKey == card.hardKey }
        if (!removed) rows.add(0, card)
        saveCards("followups", rows.take(500))
        return !removed
    }

    @Synchronized fun favorites(): List<WorkCard> =
        favoritesCache ?: readCards("favorites").also { favoritesCache = it }

    @Synchronized fun followUps(): List<WorkCard> =
        followUpsCache ?: readCards("followups").also { followUpsCache = it }

    @Synchronized fun history(): List<WorkCard> =
        historyCache ?: readCards("history").also { historyCache = it }

    @Synchronized fun isIgnored(card: WorkCard): Boolean = ignoredWorkKeys().contains(card.hardKey)

    @Synchronized fun markNotInterested(card: WorkCard) {
        val keys = ignoredWorkKeys().toMutableSet()
        keys.add(card.hardKey)
        while (keys.size > 2_000) keys.remove(keys.first())
        ignoredCache = keys.toSet()
        prefs.edit().putStringSet("feed_ignored_work_keys", keys).apply()
    }

    @Synchronized fun followUpScanDue(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - prefs.getLong("last_followup_scan_ms", 0L) >= FOLLOWUP_SCAN_INTERVAL_MS

    @Synchronized fun markFollowUpScanComplete(
        nowMs: Long = System.currentTimeMillis(),
        succeeded: Boolean = true
    ) {
        val nextDueBase = if (succeeded) nowMs else nowMs - FOLLOWUP_SCAN_INTERVAL_MS + 30L * 60L * 1000L
        prefs.edit().putLong("last_followup_scan_ms", nextDueBase).apply()
    }

    @Synchronized fun updateFollowUpSnapshot(card: WorkCard) {
        val rows = followUps().toMutableList()
        val index = rows.indexOfFirst { it.hardKey == card.hardKey }
        if (index >= 0) {
            rows[index] = card
            saveCards("followups", rows)
        }
    }

    private fun ignoredWorkKeys(): Set<String> = ignoredCache
        ?: (prefs.getStringSet("feed_ignored_work_keys", emptySet())?.toSet() ?: emptySet()).also { ignoredCache = it }

    @Synchronized fun progress(card: WorkCard): PlaybackProgress? {
        val raw = prefs.getString("progress:" + card.hardKey, null) ?: return null
        return runCatching {
            val value = JSONObject(raw)
            PlaybackProgress(
                card.id, value.optString("episode_id"), value.optInt("episode_index"),
                value.optLong("position_ms").coerceAtLeast(0L), value.optLong("updated_at_ms")
            )
        }.getOrNull()
    }

    @Synchronized fun recordProgress(card: WorkCard, episodeId: String, episodeIndex: Int, positionMs: Long) {
        prefs.edit().putString("progress:" + card.hardKey, JSONObject()
            .put("episode_id", episodeId)
            .put("episode_index", episodeIndex.coerceAtLeast(0))
            .put("position_ms", positionMs.coerceAtLeast(0L))
            .put("updated_at_ms", System.currentTimeMillis()).toString()).apply()
        val rows = history().toMutableList()
        rows.removeAll { it.hardKey == card.hardKey }
        rows.add(0, card)
        saveCards("history", rows.take(100))
    }

    @Synchronized fun removeHistory(card: WorkCard) {
        saveCards("history", history().filterNot { it.hardKey == card.hardKey })
    }

    @Synchronized fun watchedEpisodeIndices(card: WorkCard): Set<Int> =
        prefs.getStringSet("watched:" + card.hardKey, emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull()?.takeIf { index -> index >= 0 } }.toSet()

    @Synchronized fun markEpisodeWatched(card: WorkCard, episodeIndex: Int) {
        if (episodeIndex < 0) return
        val key = "watched:" + card.hardKey
        val next = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (next.add(episodeIndex.toString())) prefs.edit().putStringSet(key, next).apply()
    }

    @Synchronized fun seenIds(): Set<String> = seenCache
        ?: (prefs.getStringSet("feed_seen_ids", emptySet())?.toSet() ?: emptySet()).also { seenCache = it }

    @Synchronized fun markFeedSeen(card: WorkCard) {
        val ids = seenIds().toMutableSet()
        ids.add(card.id)
        if (ids.size > 5_000) {
            val keep = ids.toList().takeLast(4_000).toSet()
            ids.clear()
            ids.addAll(keep)
        }
        seenCache = ids.toSet()
        prefs.edit().putStringSet("feed_seen_ids", ids).apply()
    }

    @Synchronized fun searchHistory(): List<String> = searchHistoryCache ?: runCatching {
        val array = JSONArray(prefs.getString("search_history", "[]"))
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList()).also { searchHistoryCache = it }

    @Synchronized fun recordSearch(query: String) {
        val value = query.trim().take(128)
        if (value.isEmpty()) return
        val rows = (listOf(value) + searchHistory().filterNot { it.equals(value, true) }).take(30)
        searchHistoryCache = rows
        prefs.edit().putString("search_history", JSONArray(rows).toString()).apply()
    }

    @Synchronized fun clearSearchHistory() {
        searchHistoryCache = emptyList()
        prefs.edit().remove("search_history").apply()
    }

    @Synchronized fun floatSetting(key: String, defaultValue: Float): Float {
        require(key.matches(Regex("[a-z0-9_]{1,64}"))) { "Invalid local setting key" }
        return prefs.getFloat("setting:" + key, defaultValue)
    }

    @Synchronized fun setFloatSetting(key: String, value: Float) {
        require(key.matches(Regex("[a-z0-9_]{1,64}"))) { "Invalid local setting key" }
        prefs.edit().putFloat("setting:" + key, value).apply()
    }

    @Synchronized fun booleanSetting(key: String, defaultValue: Boolean = false): Boolean {
        require(key.matches(Regex("[a-z0-9_]{1,64}"))) { "Invalid local setting key" }
        return prefs.getBoolean("setting:" + key, defaultValue)
    }

    @Synchronized fun setBooleanSetting(key: String, value: Boolean) {
        require(key.matches(Regex("[a-z0-9_]{1,64}"))) { "Invalid local setting key" }
        prefs.edit().putBoolean("setting:" + key, value).apply()
    }

    @Synchronized fun exportBackup(): String {
        val progressRows = prefs.all.entries.asSequence()
            .filter { it.key.startsWith("progress:") }
            .mapNotNull { entry ->
                val raw = entry.value as? String ?: return@mapNotNull null
                runCatching {
                    val value = JSONObject(raw)
                    LocalLibraryBackupProgress(
                        key = entry.key,
                        episodeId = value.optString("episode_id"),
                        episodeIndex = value.optInt("episode_index").coerceAtLeast(0),
                        positionMs = value.optLong("position_ms").coerceAtLeast(0L),
                        updatedAtMs = value.optLong("updated_at_ms").coerceAtLeast(0L)
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.updatedAtMs }
            .take(LocalLibraryBackupCodec.MAX_PROGRESS)
            .toList()
        return LocalLibraryBackupCodec.encode(
            LocalLibraryBackupDocument(
                createdAtMs = System.currentTimeMillis(),
                favorites = favorites().take(LocalLibraryBackupCodec.MAX_FAVORITES),
                followUps = followUps().take(LocalLibraryBackupCodec.MAX_FOLLOW_UPS),
                history = history().take(LocalLibraryBackupCodec.MAX_HISTORY),
                ignoredWorkKeys = ignoredWorkKeys().take(LocalLibraryBackupCodec.MAX_IGNORED),
                seenIds = seenIds().take(LocalLibraryBackupCodec.MAX_SEEN),
                searchHistory = searchHistory().take(LocalLibraryBackupCodec.MAX_SEARCH_HISTORY),
                progress = progressRows
            )
        )
    }

    @Synchronized fun importBackup(raw: String): LocalLibraryImportSummary {
        // Decode and validate the entire file before touching SharedPreferences.
        val incoming = LocalLibraryBackupCodec.decode(raw)
        val oldFavorites = favorites()
        val oldFollowUps = followUps()
        val oldHistory = history()
        val oldSearchHistory = searchHistory()

        fun mergeCards(current: List<WorkCard>, imported: List<WorkCard>, limit: Int): Pair<List<WorkCard>, Int> {
            val oldKeys = current.map { it.hardKey }.toHashSet()
            val merged = (current + imported).distinctBy { it.hardKey }.take(limit)
            return merged to merged.count { it.hardKey !in oldKeys }
        }
        val (mergedFavorites, favoritesAdded) = mergeCards(
            oldFavorites, incoming.favorites, LocalLibraryBackupCodec.MAX_FAVORITES
        )
        val (mergedFollowUps, followUpsAdded) = mergeCards(
            oldFollowUps, incoming.followUps, LocalLibraryBackupCodec.MAX_FOLLOW_UPS
        )
        val (mergedHistory, historyAdded) = mergeCards(
            oldHistory, incoming.history, LocalLibraryBackupCodec.MAX_HISTORY
        )
        fun mergeTerms(current: List<String>, imported: List<String>, limit: Int): Pair<List<String>, Int> {
            val oldKeys = current.map { it.trim().lowercase(Locale.ROOT) }.toHashSet()
            val merged = (current + imported)
                .filter { it.isNotBlank() }
                .distinctBy { it.trim().lowercase(Locale.ROOT) }
                .take(limit)
            return merged to merged.count { it.trim().lowercase(Locale.ROOT) !in oldKeys }
        }
        val (mergedSearchHistory, searchTermsAdded) = mergeTerms(
            oldSearchHistory, incoming.searchHistory, LocalLibraryBackupCodec.MAX_SEARCH_HISTORY
        )
        val mergedIgnored = (ignoredWorkKeys() + incoming.ignoredWorkKeys)
            .distinct().take(LocalLibraryBackupCodec.MAX_IGNORED).toCollection(LinkedHashSet())
        val mergedSeen = (seenIds() + incoming.seenIds)
            .distinct().take(LocalLibraryBackupCodec.MAX_SEEN).toCollection(LinkedHashSet())

        val existingProgressKeys = prefs.all.keys.filter { it.startsWith("progress:") }.toHashSet()
        var addedProgressKeys = 0
        var progressUpdated = 0
        val editor = prefs.edit()
            .putString("favorites", encodeCards(mergedFavorites))
            .putString("followups", encodeCards(mergedFollowUps))
            .putString("history", encodeCards(mergedHistory))
            .putString("search_history", JSONArray(mergedSearchHistory).toString())
            .putStringSet("feed_ignored_work_keys", mergedIgnored)
            .putStringSet("feed_seen_ids", mergedSeen)

        for (row in incoming.progress) {
            val currentRaw = prefs.getString(row.key, null)
            val currentUpdatedAt = currentRaw?.let { value ->
                runCatching { JSONObject(value).optLong("updated_at_ms", 0L) }.getOrDefault(0L)
            } ?: -1L
            if (currentRaw == null && existingProgressKeys.size + addedProgressKeys >= LocalLibraryBackupCodec.MAX_PROGRESS) {
                continue
            }
            if (currentRaw == null || row.updatedAtMs >= currentUpdatedAt) {
                editor.putString(row.key, JSONObject()
                    .put("episode_id", row.episodeId)
                    .put("episode_index", row.episodeIndex)
                    .put("position_ms", row.positionMs)
                    .put("updated_at_ms", row.updatedAtMs).toString())
                if (currentRaw == null) addedProgressKeys++
                progressUpdated++
            }
        }

        check(editor.commit()) { "Could not save imported local library data" }
        favoritesCache = mergedFavorites
        followUpsCache = mergedFollowUps
        historyCache = mergedHistory
        searchHistoryCache = mergedSearchHistory
        ignoredCache = mergedIgnored.toSet()
        seenCache = mergedSeen.toSet()
        return LocalLibraryImportSummary(
            favoritesAdded = favoritesAdded,
            followUpsAdded = followUpsAdded,
            historyAdded = historyAdded,
            searchTermsAdded = searchTermsAdded,
            progressUpdated = progressUpdated
        )
    }

    private fun encodeCards(rows: List<WorkCard>): String = JSONArray().apply {
        rows.forEach { put(JSONObject(it.storedJson())) }
    }.toString()

    private fun readCards(key: String): List<WorkCard> = runCatching {
        val array = JSONArray(prefs.getString(key, "[]"))
        (0 until array.length()).mapNotNull { i ->
            runCatching { WorkCard.fromStoredJson(array.getJSONObject(i)) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    private fun saveCards(key: String, rows: List<WorkCard>) {
        val snapshot = rows.toList()
        when (key) {
            "favorites" -> favoritesCache = snapshot
            "followups" -> followUpsCache = snapshot
            "history" -> historyCache = snapshot
        }
        val array = JSONArray()
        snapshot.forEach { array.put(JSONObject(it.storedJson())) }
        prefs.edit().putString(key, array.toString()).apply()
    }

    private companion object {
        const val FOLLOWUP_SCAN_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}

/**
 * Strict, bounded adapters for the stable JSON returned by the Core catalog APIs.
 * Do not turn an unrecognized non-empty response into a successful empty search.
 */
internal object CatalogSearchPayloadParser {
    private val collectionKeys = listOf(
        "items", "list", "series", "feed", "cards", "works", "results", "videos",
        "series_list", "seriesList", "series_items", "seriesItems",
        "video_list", "videoList", "video_data", "videoData",
        "short_plays", "shortPlays", "short_play_list", "shortPlayList",
        "search_items", "searchItems", "search_result_list", "searchResultList",
        "search_results", "searchResults", "book_list", "bookList", "book_data", "bookData",
        "cell_data", "cellData", "data_list", "dataList", "short_drama_list", "shortDramaList"
    )
    private val termKeys = listOf(
        "suggestions", "items", "words", "query_result", "query_result_v2", "suggest_result",
        "data_v1", "guesses"
    )

    private data class ResultCandidate(
        val container: JSONObject,
        val key: String,
        val rows: JSONArray,
        val cards: List<WorkCard>
    )

    fun parsePage(raw: String): CatalogPage {
        val root = parseRoot(raw)
        val containers = containers(root)
        throwIfFailure(containers)

        // Search responses can include empty metadata/result arrays before the actual
        // nested short-play list. Score all recognized arrays and choose the one that
        // contains the most usable series rows instead of blindly accepting the first
        // "items" array. This prevents a valid response being shown as zero results.
        val candidates = buildList {
            for (container in containers) {
                for (key in collectionKeys) {
                    val rows = container.optJSONArray(key) ?: continue
                    val cards = (0 until rows.length()).mapNotNull { index ->
                        val item = rows.optJSONObject(index) ?: return@mapNotNull null
                        val itemRows = listOfNotNull(
                            item,
                            item.optJSONObject("series"),
                            item.optJSONObject("series_info"),
                            item.optJSONObject("seriesInfo"),
                            item.optJSONObject("book"),
                            item.optJSONObject("book_info"),
                            item.optJSONObject("bookInfo"),
                            item.optJSONObject("video_detail"),
                            item.optJSONObject("videoDetail"),
                            item.optJSONObject("detail"),
                            item.optJSONObject("work"),
                            item.optJSONObject("card"),
                            item.optJSONObject("item")
                        )
                        val id = firstText(
                            itemRows, "id", "series_id", "seriesId", "series_id_str",
                            "book_id", "bookId", "short_id", "vid", "video_id",
                            "videoId", "item_id", "itemId", "id_str"
                        )
                        val title = firstText(
                            itemRows, "title", "series_title", "seriesTitle", "name", "seriesName",
                            "book_name", "bookName", "video_title", "videoTitle"
                        )
                        if (id.isBlank() || title.isBlank()) return@mapNotNull null
                        WorkCard(
                            id = id,
                            title = title,
                            description = firstText(itemRows, "description", "intro", "series_intro", "abstract", "synopsis"),
                            coverUrl = firstText(
                                itemRows, "cover_url", "cover_uri", "cover", "coverUrl",
                                "series_cover", "image_url", "thumb", "thumb_url"
                            ),
                            episodeCount = firstInt(
                                itemRows, "episode_count", "episodeCount", "episode_cnt",
                                "episodes_count", "total_episodes", "serial_count"
                            ),
                            sourceId = "beixiaoguo-core",
                            rawJson = item.toString()
                        )
                    }.distinctBy { it.hardKey }
                    add(ResultCandidate(container, key, rows, cards))
                }
            }
        }

        val chosen = candidates
            .filter { it.cards.isNotEmpty() }
            .maxByOrNull { it.cards.size }
            ?: candidates.firstOrNull { it.rows.length() > 0 }
            ?: candidates.firstOrNull()
            ?: throw IllegalStateException("Search response did not contain a recognized result list")

        if (chosen.rows.length() > 0 && chosen.cards.isEmpty()) {
            throw IllegalStateException("Search result rows were present but none had a usable series ID and title")
        }

        val metadata = listOf(chosen.container) + containers.filterNot { it === chosen.container }
        val cursor = firstText(
            metadata, "cursor", "next_cursor", "nextCursor", "next_offset", "nextOffset",
            "page_token", "pageToken", "page_cursor", "pageCursor", "next"
        )
        val declaredHasMore = firstBoolean(metadata, "has_more", "hasMore") ?: cursor.isNotBlank()
        val effectiveHasMore = declaredHasMore && cursor.isNotBlank()
        return CatalogPage(chosen.cards, if (effectiveHasMore) cursor else "", effectiveHasMore)
    }

    fun parseRankContentTabs(raw: String): List<RankContentTab> {
        val root = parseRoot(raw)
        val allContainers = containers(root)
        throwIfFailure(allContainers)
        val contents = allContainers.asSequence()
            .mapNotNull { it.optJSONArray("contents") ?: it.optJSONArray("content_tabs") }
            .maxByOrNull { it.length() } ?: JSONArray()
        val tabs = buildList {
            for (index in 0 until contents.length()) {
                val content = contents.optJSONObject(index) ?: continue
                val contentId = firstText(content, "id", "selector_item_id", "content_id", "contentId")
                val contentName = firstText(content, "name", "show_name", "title")
                if (contentId.isBlank() || contentName.isBlank() || contentName.contains("演员")) continue
                val sourceBoards = content.optJSONArray("boards") ?: content.optJSONArray("children")
                    ?: content.optJSONArray("tabs") ?: JSONArray()
                val boards = buildList {
                    for (boardIndex in 0 until sourceBoards.length()) {
                        val board = sourceBoards.optJSONObject(boardIndex) ?: continue
                        val boardId = firstText(board, "id", "selector_item_id", "board_id", "boardId")
                        val boardName = firstText(board, "name", "show_name", "title")
                        if (boardId.isBlank() || boardName.isBlank()) continue
                        add(RankBoardTab(boardId, boardName, ShortRankGroupId.encode(contentId, boardId),
                            board.optBoolean("selected", boardIndex == 0)))
                    }
                }.ifEmpty {
                    listOf(RankBoardTab("", contentName, ShortRankGroupId.encode(contentId, ""), true))
                }
                add(RankContentTab(contentId, contentName, content.optBoolean("selected", index == 0), boards))
            }
        }
        return tabs.ifEmpty {
            val fallback = RankGroupFallbackPolicy.fallbackGroups()
            listOf(RankContentTab("all", "短剧", true, fallback.mapIndexed { index, group ->
                RankBoardTab(ShortRankGroupId.decode(group.id)?.board.orEmpty(), group.name, group.id, index == 0)
            }))
        }
    }

    fun parseHotBoards(raw: String): List<HotBoard> {
        val root = parseRoot(raw)
        val allContainers = containers(root)
        throwIfFailure(allContainers)
        val sourceBoards = allContainers.asSequence().mapNotNull { container ->
            container.optJSONArray("boards") ?: container.optJSONArray("hot_search_boards")
                ?: container.optJSONArray("board_list") ?: container.optJSONArray("tabs")
                ?: container.optJSONArray("groups")
        }.maxByOrNull { it.length() } ?: return emptyList()
        return buildList {
            for (boardIndex in 0 until sourceBoards.length()) {
                val board = sourceBoards.optJSONObject(boardIndex) ?: continue
                val boardName = firstText(board, "name", "title", "tab_name").ifBlank { "热搜榜" }
                val rows = board.optJSONArray("items") ?: board.optJSONArray("list")
                    ?: board.optJSONArray("series") ?: board.optJSONArray("works")
                    ?: board.optJSONArray("cards") ?: continue
                val ranked = buildList {
                    for (itemIndex in 0 until rows.length()) {
                        val item = rows.optJSONObject(itemIndex) ?: continue
                        val itemRows = listOfNotNull(item, item.optJSONObject("series"),
                            item.optJSONObject("series_info"), item.optJSONObject("book"),
                            item.optJSONObject("book_info"), item.optJSONObject("bookInfo"),
                            item.optJSONObject("video_detail"), item.optJSONObject("videoDetail"),
                            item.optJSONObject("detail"), item.optJSONObject("work"), item.optJSONObject("card"))
                        val id = firstText(itemRows, "series_id", "seriesId", "id", "book_id", "bookId",
                            "short_id", "vid", "item_id", "itemId")
                        val title = firstText(itemRows, "title", "series_title", "seriesTitle", "name",
                            "seriesName", "book_name", "bookName", "video_title")
                        if (id.isBlank() || title.isBlank()) continue
                        val card = WorkCard(
                            id = id, title = title,
                            description = firstText(itemRows, "description", "intro", "series_intro", "abstract", "synopsis"),
                            coverUrl = firstText(itemRows, "cover_url", "coverUrl", "cover", "cover_uri",
                                "series_cover", "thumb_url", "thumb", "image_url"),
                            episodeCount = firstInt(itemRows, "episode_count", "episodeCount", "episode_cnt",
                                "episodes_count", "total_episodes", "serial_count"),
                            sourceId = "beixiaoguo-core", rawJson = item.toString()
                        )
                        add(RankedWork(card, firstInt(item, "position", "rank").takeIf { it > 0 } ?: itemIndex + 1,
                            firstText(listOf(item), "search_score", "searchScore", "heat", "score"),
                            firstText(listOf(item), "author", "actor")))
                    }
                }
                if (ranked.isNotEmpty()) add(HotBoard(boardName, ranked))
            }
        }
    }

    fun parseTerms(raw: String, preferred: String? = null): List<String> {
        val root = parseRoot(raw)
        val containers = containers(root)
        val result = mutableListOf<String>()

        fun add(value: String) {
            val term = value.trim()
            if (term.isNotEmpty() && term.length <= 256 && term.none { it == '\n' || it == '\r' } &&
                result.none { it.equals(term, ignoreCase = true) }) {
                result += term
            }
        }

        fun addRows(rows: JSONArray, topicMode: Boolean = false) {
            for (i in 0 until rows.length()) {
                when (val item = rows.opt(i)) {
                    is String -> add(item)
                    is JSONObject -> {
                        val term = if (topicMode) {
                            firstText(item, "query", "keyword", "text", "title", "name", "word")
                        } else {
                            firstText(item, "text", "title", "name", "word", "keyword", "query", "series_title", "search_word")
                        }
                        add(term)
                    }
                }
                if (result.size >= 48) return
            }
        }

        val orderedKeys = (listOfNotNull(preferred) + termKeys).distinct()
        for (container in containers) {
            for (key in orderedKeys) {
                container.optJSONArray(key)?.let { addRows(it) }
                if (result.size >= 48) break
            }
            val boards = container.optJSONArray("boards")
                ?: container.optJSONArray("hot_search_boards")
                ?: container.optJSONArray("board_list")
            if (boards != null) {
                for (index in 0 until boards.length()) {
                    val board = boards.optJSONObject(index) ?: continue
                    board.optJSONArray("items")?.let { addRows(it) }
                    board.optJSONArray("topics")?.let { addRows(it, topicMode = true) }
                    board.optJSONArray("video_topic")?.let { addRows(it, topicMode = true) }
                    if (result.size >= 48) break
                }
            }
            if (result.size >= 48) break
        }
        return result.take(30)
    }

    private fun parseRoot(raw: String): JSONObject {
        val value = raw.trim()
        if (value.isEmpty()) throw IllegalStateException("Search API returned an empty response")
        return try {
            if (value.startsWith("[")) JSONObject().put("items", JSONArray(value)) else JSONObject(value)
        } catch (_: Exception) {
            throw IllegalStateException("Search API returned invalid JSON")
        }
    }

    private fun containers(root: JSONObject): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        fun add(value: JSONObject?) {
            if (value != null && result.none { it === value }) result += value
        }
        val data = root.optJSONObject("data")
        add(data?.optJSONObject("data"))
        add(data?.optJSONObject("result"))
        add(data)
        add(root.optJSONObject("result")?.optJSONObject("data"))
        add(root.optJSONObject("result"))
        add(root.optJSONObject("payload"))
        add(root)
        var index = 0
        val nestedKeys = listOf(
            "data", "result", "payload", "search_result", "searchResult", "hot_search", "hotSearch",
            "page", "search", "catalog", "tab_data", "tabData", "book_data", "bookData",
            "cell_data", "cellData", "search_response", "searchResponse", "result_data", "resultData"
        )
        while (index < result.size && index < 32) {
            val container = result[index++]
            nestedKeys.forEach { key -> add(container.optJSONObject(key)) }
        }
        return result
    }

    private fun throwIfFailure(containers: List<JSONObject>) {
        for (container in containers) {
            if ((container.has("success") && !container.optBoolean("success", true)) ||
                (container.has("ok") && !container.optBoolean("ok", true))) {
                val error = container.optJSONObject("error")
                val code = error?.let { firstText(it, "code", "kind", "type") }.orEmpty()
                val message = error?.let { firstText(it, "message", "detail", "reason") }.orEmpty()
                    .ifBlank { firstText(container, "message", "error_code", "code") }
                throw IllegalStateException("Core search failed" + if (message.isBlank() && code.isBlank()) "" else ": " + listOf(code, message).filter { it.isNotBlank() }.joinToString(":").take(120))
            }
        }
    }

    private fun firstText(rows: List<JSONObject>, vararg keys: String): String {
        for (row in rows) for (key in keys) {
            val value = row.opt(key)
            if (value is String && value.isNotBlank()) return value.trim()
            if (value is Number) return value.toString()
        }
        return ""
    }

    private fun firstText(row: JSONObject, vararg keys: String): String = firstText(listOf(row), *keys)

    private fun firstInt(rows: List<JSONObject>, vararg keys: String): Int {
        for (row in rows) {
            val value = firstInt(row, *keys)
            if (value > 0) return value
        }
        return 0
    }

    private fun firstInt(row: JSONObject, vararg keys: String): Int {
        for (key in keys) {
            val value = row.opt(key)
            if (value is Number) return value.toInt().coerceAtLeast(0)
            if (value is String) value.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        }
        return 0
    }

    private fun firstBoolean(rows: List<JSONObject>, vararg keys: String): Boolean? {
        for (row in rows) for (key in keys) {
            if (row.has(key) && !row.isNull(key)) return row.optBoolean(key, false)
        }
        return null
    }
}

/** Calls Rust catalog/search/feed services; no parallel Go implementation is embedded. */
class CoreCatalogRepository(
    private val core: BeixiaoguoClient,
    private val library: LocalLibraryStore,
    private val diagnosticSink: (String) -> Unit = {}
) {
    private fun diagnostic(message: String) {
        runCatching { diagnosticSink(message) }
    }
    private fun diagnosticError(stage: String, error: Throwable) {
        diagnostic(stage + "; exception=" + error.javaClass.name + "; message=" + error.message +
            "\n" + android.util.Log.getStackTraceString(error))
    }
    suspend fun diagnosticActivateDevice(): String {
        val started = android.os.SystemClock.elapsedRealtime()
        synchronized(readinessLock) {
            // Force the real Core operation rather than reporting the repository's cached ready bit.
            core.ensureActiveDevice()
            deviceReady.set(true)
        }
        val elapsed = (android.os.SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
        diagnostic("SELF_CHECK_CORE_DEVICE_READY elapsedMs=" + elapsed)
        return "Rust Core 匿名设备激活实测通过；elapsedMs=" + elapsed
    }
    private fun diagnosticCoverStats(kind: String, cards: List<WorkCard>) {
        val empty = cards.count { it.coverUrl.isBlank() }
        val http = cards.count { it.coverUrl.startsWith("http://", ignoreCase = true) }
        val https = cards.count { it.coverUrl.startsWith("https://", ignoreCase = true) }
        val heic = cards.count {
            val path = it.coverUrl.substringBefore('?').lowercase(Locale.ROOT)
            path.endsWith(".heic") || path.endsWith(".heif")
        }
        val sample = cards.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
        val scheme = sample.substringBefore("://", missingDelimiterValue = if (sample.isBlank()) "empty" else "other")
        val host = runCatching { java.net.URL(sample).host }.getOrDefault("")
        val ext = sample.substringBefore('?').substringAfterLast('.', "").take(8)
        diagnostic("CATALOG_COVER_STATS kind=" + kind + "; items=" + cards.size +
            "; emptyCovers=" + empty + "; httpCovers=" + http + "; httpsCovers=" + https +
            "; heicCovers=" + heic + "; sampleScheme=" + scheme +
            "; sampleHost=" + host + "; sampleExt=" + ext)
    }
    private val deviceReady = AtomicBoolean(false)
    private val readinessLock = Any()
    private val followUpScanMutex = Mutex()
    private val detailLoadCoordinator = DetailLoadCoordinator<WorkDetail>()
    private val shortRankCursors = ConcurrentHashMap<String, String>()
    private val searchStrategies = ConcurrentHashMap<String, String>()

    suspend fun discover(channel: String = "推荐"): List<WorkCard> = discoverPage(channel, "").items

    suspend fun discoverPage(channel: String = "推荐", cursor: String = ""): CatalogPage = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        diagnostic("CATALOG_DISCOVER_START channel=" + channel + "; cursorLength=" + cursor.length)
        try {
        ensureReady()
        val raw = core.discoverCatalog(channel, cursor)
        diagnostic("CATALOG_DISCOVER_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
        val root = safeObject(raw)
        throwIfExplicitCoreFailure(root, "catalog.discover")
        val outerData = root.optJSONObject("data")
        val data = outerData?.optJSONObject("data") ?: outerData ?: root
        val rows = listOfNotNull(data, outerData, root)
        val next = firstText(rows, "cursor", "next_cursor", "nextCursor", "next")
        val hasMore = data.optBoolean(
            "has_more",
            data.optBoolean("hasMore", firstBoolean(rows.drop(1), "has_more", next.isNotBlank()))
        )
        CatalogPage(
            items = applyFeedPolicy(parseCards(raw)),
            cursor = next,
            hasMore = hasMore && next.isNotBlank() && next != cursor
        ).also { result ->
            diagnosticCoverStats("discover", result.items)
            diagnostic("CATALOG_DISCOVER_DONE elapsedMs=" +
                (android.os.SystemClock.elapsedRealtime() - started) +
                "; items=" + result.items.size + "; hasMore=" + result.hasMore +
                "; nextCursorLength=" + result.cursor.length)
        }
        } catch (error: Throwable) {
            diagnosticError("CATALOG_DISCOVER_FAILED", error)
            throw error
        }
    }

    suspend fun search(query: String): List<WorkCard> = searchPage(query, "", 30).items

    suspend fun searchPage(query: String, cursor: String = "", pageSize: Int = 30): CatalogPage =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext CatalogPage(emptyList(), "", false)
            require(q.length <= 256) { "Search text is too long" }
            require(pageSize in 1..50) { "Search page size must be between 1 and 50" }
            require(cursor.length <= 1024) { "Search cursor is too long" }
            val started = android.os.SystemClock.elapsedRealtime()
            val queryKey = q.lowercase(Locale.ROOT)
            try {
                ensureReady()
                library.recordSearch(q)
                diagnostic("CATALOG_SEARCH_START queryChars=" + q.length +
                    "; cursorLength=" + cursor.length + "; pageSize=" + pageSize)
                var lastStrategyError: Throwable? = null
                fun callStrategy(strategy: String, term: String = q, requestCursor: String = cursor): CatalogPage? = runCatching {
                    val raw = when (strategy) {
                        // Matches Rust CatalogSearchOptions' serde-renamed field names.
                        "options" -> core.searchCatalogWithOptions(
                            JSONObject().put("Query", term).put("Cursor", requestCursor)
                                .put("PageSize", pageSize).toString()
                        )
                        else -> core.searchCatalog(term, requestCursor, pageSize)
                    }
                    diagnostic("CATALOG_SEARCH_RAW strategy=$strategy; " + DiagnosticPayloadSummary.summarizeJson(raw))
                    CatalogSearchPayloadParser.parsePage(raw)
                }.onFailure {
                    if (it is CancellationException) throw it
                    lastStrategyError = it
                    diagnosticError("CATALOG_SEARCH_STRATEGY_FAILED strategy=$strategy", it)
                }.getOrNull()

                // Keep cursor pagination on the strategy that created the cursor. Do not discard
                // Core-returned related results with an Android-side exact title filter.
                val orderedStrategies = if (cursor.isNotBlank()) listOf(searchStrategies[queryKey] ?: "options")
                    else listOf("options", "unfiltered")
                var bestStrategy = ""
                var bestPage: CatalogPage? = null
                for (strategy in orderedStrategies) {
                    val candidate = callStrategy(strategy) ?: continue
                    diagnostic("CATALOG_SEARCH_CANDIDATE strategy=$strategy; rawItems=${candidate.items.size}")
                    bestStrategy = strategy
                    bestPage = candidate
                    if (candidate.items.isNotEmpty() || cursor.isNotBlank()) break
                }
                // Short prefixes can have rich autocomplete suggestions but no direct catalog hits.
                // Expand only an empty first page; pagination remains pinned to its original query.
                if (bestPage != null && bestStrategy != "suggestion-expansion" &&
                    CatalogSearchExpansion.shouldExpand(q, cursor, bestPage.items)) {
                    val terms = CatalogSearchExpansion.matchingTerms(
                        q, runCatching { suggestions(q) }.getOrDefault(emptyList())
                    )
                    diagnostic("CATALOG_SEARCH_EXPANSION queryChars=" + q.length + "; terms=" + terms.size)
                    val expandedResults = LinkedHashMap<String, WorkCard>()
                    for (expandedTerm in terms) {
                        currentCoroutineContext().ensureActive()
                        val optionPage = callStrategy("options", expandedTerm, "")
                        val candidate = if (optionPage?.items?.isNotEmpty() == true) optionPage
                            else callStrategy("unfiltered", expandedTerm, "")
                        candidate?.items.orEmpty()
                            .filter { CatalogSearchRelevance.isRelevant(it, q) }
                            .forEach { expandedResults.putIfAbsent(it.hardKey, it) }
                        if (expandedResults.size >= 60) break
                    }
                    if (expandedResults.isNotEmpty()) {
                        bestStrategy = "suggestion-expansion"
                        bestPage = CatalogPage(items = expandedResults.values.toList().take(60), cursor = "", hasMore = false)
                    }
                }
                if (bestPage == null) {
                    val primaryError = lastStrategyError
                    val isVideoDetailProtocolError = cursor.isBlank() &&
                        primaryError?.toString()?.contains("catalog.search.video_detail: protocol", ignoreCase = true) == true
                    if (isVideoDetailProtocolError) {
                        // A single non-short-drama card can poison the Rust page. Try only
                        // two exact autocomplete terms as a bounded UI-side recovery, without
                        // changing Rust protocol semantics or retrying the same broken query.
                        val rescueTerms = runCatching { suggestions(q) }.getOrDefault(emptyList())
                            .map { it.trim() }
                            .filter { it.isNotBlank() && !it.equals(q, ignoreCase = true) }
                            .distinctBy { it.lowercase(Locale.ROOT) }
                            .take(2)
                        diagnostic("CATALOG_SEARCH_PROTOCOL_SUGGESTION_FALLBACK queryChars=" + q.length +
                            "; terms=" + rescueTerms.size +
                            "; errorClass=" + (primaryError?.javaClass?.simpleName ?: "unknown") +
                            "; responseSummary=see preceding HTTP_RESPONSE summary")
                        for (term in rescueTerms) {
                            currentCoroutineContext().ensureActive()
                            val optionsPage = callStrategy("options", term, "")
                            val candidate = if (optionsPage?.items?.isNotEmpty() == true) optionsPage
                                else callStrategy("unfiltered", term, "")
                            if (candidate?.items?.isNotEmpty() == true) {
                                bestPage = candidate.copy(cursor = "", hasMore = false)
                                bestStrategy = "suggestion-expansion"
                                diagnostic("CATALOG_SEARCH_PROTOCOL_FALLBACK_DONE queryChars=" + q.length +
                                    "; termChars=" + term.length + "; items=" + candidate.items.size)
                                break
                            }
                        }
                    }
                    if (bestPage == null) {
                        diagnostic("CATALOG_SEARCH_NO_RESULTS queryChars=" + q.length +
                            "; tried=" + orderedStrategies.joinToString(","))
                        primaryError?.let { throw it }
                        return@withContext CatalogPage(emptyList(), "", false)
                    }
                }
                if (cursor.isBlank() && bestStrategy != "suggestion-expansion") searchStrategies[queryKey] = bestStrategy
                val ordered = bestPage.copy(items = CatalogSearchRelevance.orderSeasons(bestPage.items))
                diagnosticCoverStats("search", ordered.items)
                diagnostic("CATALOG_SEARCH_DONE elapsedMs=" +
                    (android.os.SystemClock.elapsedRealtime() - started) +
                    "; strategy=" + bestStrategy + "; items=${ordered.items.size}" +
                    "; hasMore=" + ordered.hasMore + "; nextCursorLength=" + ordered.cursor.length)
                ordered
            } catch (error: Throwable) {
                diagnosticError("CATALOG_SEARCH_FAILED queryChars=" + q.length +
                    "; cursorLength=" + cursor.length, error)
                throw error
            }
        }

    /** Fill absent poster metadata without replacing the identity or search relevance of a result. */
    suspend fun hydrateMissingCovers(cards: List<WorkCard>, maxCount: Int = 16): Map<String, WorkCard> =
        withContext(Dispatchers.IO) {
            val missing = cards.filter { it.coverUrl.isBlank() }.take(maxCount.coerceIn(1, 30))
            if (missing.isEmpty()) return@withContext emptyMap()
            val updated = LinkedHashMap<String, WorkCard>()
            for (card in missing) {
                val hydrated = runCatching { detail(card).card }.getOrNull() ?: continue
                if (hydrated.coverUrl.isNotBlank() || hydrated.episodeCount > card.episodeCount) {
                    updated[card.hardKey] = card.copy(
                        coverUrl = hydrated.coverUrl.ifBlank { card.coverUrl },
                        episodeCount = maxOf(card.episodeCount, hydrated.episodeCount),
                        description = card.description.ifBlank { hydrated.description },
                    )
                }
            }
            updated
        }

    suspend fun detail(card: WorkCard): WorkDetail = detail(card.id, card)

    suspend fun detail(workId: String, fallback: WorkCard? = null): WorkDetail = withContext(Dispatchers.IO) {
        detailLoadCoordinator.load(
            key = workId,
            cacheable = { it.episodes.isNotEmpty() }
        ) {
            val started = android.os.SystemClock.elapsedRealtime()
            diagnostic("CATALOG_DETAIL_START workId=" + workId)
            try {
                ensureReady()
                val raw = core.getSeriesDetail(workId)
                diagnostic("CATALOG_DETAIL_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
                parseDetail(raw, fallback).also { detail ->
                    diagnostic("CATALOG_DETAIL_DONE elapsedMs=" +
                        (android.os.SystemClock.elapsedRealtime() - started) +
                        "; episodeCount=" + detail.episodes.size + "; title=" + detail.card.title)
                }
            } catch (error: Throwable) {
                diagnosticError("CATALOG_DETAIL_FAILED workId=" + workId, error)
                throw error
            }
        }
    }

    /** Parses the FFI's top-level JSON array of Rust CatalogAlbumSeason rows. */
    suspend fun seriesSeasons(card: WorkCard): List<WorkCard> = withContext(Dispatchers.IO) {
        if (card.id.isBlank()) return@withContext emptyList()
        try {
            ensureReady()
            val raw = core.seriesSeasons(card.id)
            diagnostic("CATALOG_SERIES_SEASONS_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
            val trimmed = raw.trim()
            val rows = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("data") ?: root.optJSONArray("seasons")
                        ?: root.optJSONObject("data")?.optJSONArray("seasons") ?: JSONArray()
                }
                else -> JSONArray()
            }
            CatalogSeasonOrder.order(buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val seasonId = listOf("series_id", "seriesId", "id")
                        .mapNotNull { row.optNonNullString(it).takeIf(String::isNotBlank) }
                        .firstOrNull() ?: continue
                    val seasonIndex = row.optInt("index", row.optInt("season_index", 0))
                    val title = listOf("title", "series_title", "name")
                        .mapNotNull { row.optNonNullString(it).takeIf(String::isNotBlank) }
                        .firstOrNull() ?: if (seasonIndex > 0) "第${seasonIndex}季" else "剧集"
                    add(WorkCard(
                        id = seasonId,
                        title = title,
                        coverUrl = listOf("cover_url", "coverUrl", "cover")
                            .mapNotNull { row.optNonNullString(it).takeIf(String::isNotBlank) }.firstOrNull().orEmpty(),
                        episodeCount = row.optInt("episode_count", row.optInt("episodeCount", row.optInt("episode_cnt", 0))).coerceAtLeast(0),
                        sourceId = card.sourceId,
                        rawJson = row.toString(),
                    ))
                }
            }).also { diagnostic("CATALOG_SERIES_SEASONS_DONE count=" + it.size) }
        } catch (error: Throwable) {
            diagnosticError("CATALOG_SERIES_SEASONS_FAILED", error)
            emptyList()
        }
    }

    suspend fun suggestions(prefix: String): List<String> = withContext(Dispatchers.IO) {
        if (prefix.isBlank()) return@withContext library.searchHistory().take(12)
        val q = prefix.trim().take(128)
        val local = library.searchHistory().filter { it.contains(q, true) }
        var remote = emptyList<String>()
        try {
            ensureReady()
            val raw = core.searchSuggestions(q)
            remote = parseStrings(raw)
            diagnostic("CATALOG_SUGGESTIONS_DONE prefixChars=" + q.length +
                "; remote=" + remote.size + "; " + DiagnosticPayloadSummary.summarizeJson(raw))
        } catch (error: Throwable) {
            diagnosticError("CATALOG_SUGGESTIONS_FAILED prefixChars=" + q.length, error)
        }

        val merged = try {
            ensureReady()
            val request = JSONObject().put("primary", JSONArray(remote.map { JSONObject().put("text", it) }))
                .put("secondary", JSONArray(local.map { JSONObject().put("text", it) })).put("limit", 12)
            val raw = core.mergeSearchSuggestions(request.toString())
            val parsed = parseStrings(raw, "suggestions")
            diagnostic("CATALOG_SUGGESTIONS_MERGED count=" + parsed.size)
            parsed.ifEmpty { remote + local }
        } catch (error: Throwable) {
            diagnosticError("CATALOG_SUGGESTIONS_MERGE_FAILED prefixChars=" + q.length, error)
            remote + local
        }
        merged.distinctBy { it.trim().lowercase(Locale.ROOT) }.take(12)
    }

    suspend fun hotSearch(): List<String> = withContext(Dispatchers.IO) {
        try {
            ensureReady()
            val raw = core.hotSearch()
            val terms = CatalogSearchPayloadParser.parseTerms(raw)
            diagnostic("CATALOG_HOT_SEARCH_DONE terms=" + terms.size +
                "; " + DiagnosticPayloadSummary.summarizeJson(raw))
            terms
        } catch (error: Throwable) {
            diagnosticError("CATALOG_HOT_SEARCH_FAILED", error)
            emptyList()
        }
    }

    suspend fun hotSearchBoards(): List<HotBoard> = withContext(Dispatchers.IO) {
        ensureReady()
        val raw = core.hotSearch()
        diagnostic("CATALOG_HOT_SEARCH_BOARDS_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
        CatalogSearchPayloadParser.parseHotBoards(raw).also { boards ->
            diagnostic("CATALOG_HOT_SEARCH_BOARDS_DONE boards=" + boards.size + "; items=" + boards.sumOf { it.items.size })
        }
    }

    suspend fun rankContentTabs(): List<RankContentTab> = withContext(Dispatchers.IO) {
        ensureReady()
        shortRankCursors.clear()
        val raw = core.shortRank("all", "", "")
        diagnostic("CATALOG_RANK_CONTENT_TABS_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
        CatalogSearchPayloadParser.parseRankContentTabs(raw).also { tabs ->
            diagnostic("CATALOG_RANK_CONTENT_TABS_DONE tabs=" + tabs.size + "; boards=" + tabs.sumOf { it.boards.size })
        }
    }

    suspend fun newReleases(): List<WorkCard> = newReleasePage().items.filter { it.online }.map { it.card }

    suspend fun newReleasePage(date: String = "", cursor: String = ""): ReleasePage = withContext(Dispatchers.IO) {
        ensureReady()
        val root = safeObject(core.newReleases(date, cursor))
        val data = root.optJSONObject("data") ?: root
        val array = data.optJSONArray("items") ?: JSONArray()
        val entries = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = firstText(listOf(item), "series_id", "id", "seriesId", "book_id")
            val title = firstText(listOf(item), "title", "series_title", "name")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val categories = item.optJSONArray("categories")?.let { values ->
                (0 until values.length()).mapNotNull { values.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty()
            val card = WorkCard(
                id = id,
                title = title,
                description = firstText(listOf(item), "description", "intro", "synopsis"),
                coverUrl = firstText(listOf(item), "cover_url", "cover", "image_url"),
                episodeCount = firstInt(listOf(item), "episode_count", "episode_cnt"),
                sourceId = "beixiaoguo-core",
                rawJson = item.toString()
            )
            ReleaseEntry(
                card = card,
                online = item.optBoolean("online", true),
                publishAt = firstText(listOf(item), "publish_at", "publish_time"),
                heat = firstText(listOf(item), "heat", "rank_score"),
                note = firstText(listOf(item), "note", "status_text"),
                categories = categories
            )
        }
        val datesArray = data.optJSONArray("dates") ?: JSONArray()
        val nextCursor = data.optNonNullString("cursor")
        val effectiveHasMore = data.optBoolean("has_more") && nextCursor.isNotBlank() && nextCursor != cursor
        diagnosticCoverStats("new_releases", entries.map { it.card })
        ReleasePage(
            date = data.optNonNullString("date"),
            dates = (0 until datesArray.length()).mapNotNull { datesArray.optString(it).takeIf(String::isNotBlank) },
            items = entries,
            hasMore = effectiveHasMore,
            cursor = if (effectiveHasMore) nextCursor else ""
        )
    }

    suspend fun rankGroups(): List<RankGroup> = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        diagnostic("CATALOG_RANK_GROUPS_START source=ShortRank")
        try {
            ensureReady()
            shortRankCursors.clear()
            val raw = core.shortRank("all", "", "")
            diagnostic("CATALOG_RANK_GROUPS_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
            val root = safeObject(raw)
            throwIfExplicitCoreFailure(root, "catalog.short_rank")
            val outerData = root.optJSONObject("data")
            val data = outerData?.optJSONObject("data") ?: outerData ?: root
            val contents = data.optJSONArray("contents") ?: JSONArray()
            val groups = buildList {
                for (index in 0 until contents.length()) {
                    val content = contents.optJSONObject(index) ?: continue
                    val contentId = firstText(listOf(content), "id", "selector_item_id")
                    val contentName = firstText(listOf(content), "name", "show_name", "title")
                    if (contentId.isBlank() || contentName.isBlank()) continue
                    val boards = content.optJSONArray("boards") ?: JSONArray()
                    if (boards.length() == 0) {
                        add(RankGroup(ShortRankGroupId.encode(contentId, ""), contentName))
                    } else {
                        for (boardIndex in 0 until boards.length()) {
                            val board = boards.optJSONObject(boardIndex) ?: continue
                            val boardId = firstText(listOf(board), "id", "selector_item_id")
                            val boardName = firstText(listOf(board), "name", "show_name", "title")
                            if (boardId.isBlank() || boardName.isBlank()) continue
                            add(
                                RankGroup(
                                    ShortRankGroupId.encode(contentId, boardId),
                                    contentName + " · " + boardName
                                )
                            )
                        }
                    }
                }
            }.ifEmpty {
                diagnostic("CATALOG_RANK_GROUPS_USING_SELECTOR_FALLBACK")
                RankGroupFallbackPolicy.fallbackGroups()
            }
            groups.forEach { group ->
                if (ShortRankGroupId.decode(group.id) == null) {
                    throw IllegalStateException("Core short-rank selector produced an invalid group id")
                }
            }
            diagnostic("CATALOG_RANK_GROUPS_DONE elapsedMs=" +
                (android.os.SystemClock.elapsedRealtime() - started) + "; count=" + groups.size +
                "; names=" + groups.joinToString("|") { it.name })
            groups
        } catch (error: Throwable) {
            diagnosticError("CATALOG_RANK_GROUPS_FAILED; elapsedMs=" +
                (android.os.SystemClock.elapsedRealtime() - started), error)
            throw error
        }
    }

    suspend fun rankRows(groupId: String, offset: Int = 0): RankPage = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        val requestedOffset = offset.coerceAtLeast(0)
        diagnostic("CATALOG_RANK_ROWS_START groupId=" + groupId + "; offset=" + requestedOffset)
        try {
            ensureReady()
            val selection = ShortRankGroupId.decode(groupId)
                ?: throw IllegalArgumentException("Invalid short-rank group selector")
            val cursor = if (requestedOffset == 0) "" else
                shortRankCursors["$groupId|$requestedOffset"].orEmpty()
            if (requestedOffset > 0 && cursor.isBlank()) {
                throw CoreException("invalid_cursor", "Short-rank continuation cursor is missing; reload the rank groups.")
            }
            val raw = core.shortRank(selection.content, selection.board, cursor)
            diagnostic("CATALOG_RANK_ROWS_RAW " + DiagnosticPayloadSummary.summarizeJson(raw))
            val root = safeObject(raw)
            throwIfExplicitCoreFailure(root, "catalog.short_rank")
            val outerData = root.optJSONObject("data")
            val data = outerData?.optJSONObject("data") ?: outerData ?: root
            val array = data.optJSONArray("items") ?: JSONArray()
            val items = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = firstText(listOf(item), "series_id", "id", "seriesId")
                val title = firstText(listOf(item), "title", "series_title", "name")
                if (id.isBlank() || title.isBlank()) return@mapNotNull null
                val card = WorkCard(
                    id = id,
                    title = title,
                    description = firstText(listOf(item), "description", "intro", "synopsis"),
                    coverUrl = firstText(listOf(item), "cover_url", "coverUrl", "cover"),
                    episodeCount = firstInt(listOf(item), "episode_count", "episodeCount", "episode_cnt"),
                    sourceId = "beixiaoguo-core",
                    rawJson = item.toString()
                )
                RankedWork(
                    card,
                    firstInt(listOf(item), "rank", "position").coerceAtLeast(index + 1),
                    firstText(listOf(item), "score", "rank_score", "heat"),
                    firstText(listOf(item), "author", "actor")
                )
            }
            val declaredHasMore = data.optBoolean("has_more")
            val nextCursor = firstText(listOf(data), "cursor")
            val effectiveHasMore = declaredHasMore && items.isNotEmpty() && nextCursor.isNotBlank()
            if (effectiveHasMore) {
                shortRankCursors["$groupId|${requestedOffset + items.size}"] = nextCursor
            }
            RankPage(items, effectiveHasMore, requestedOffset + items.size).also { page ->
                diagnosticCoverStats("rank", page.items.map { it.card })
                diagnostic("CATALOG_RANK_ROWS_DONE elapsedMs=" +
                    (android.os.SystemClock.elapsedRealtime() - started) + "; rows=" +
                    page.items.size + "; firstTitle=" + (page.items.firstOrNull()?.card?.title ?: "") +
                    "; hasMore=" + page.hasMore + "; nextOffset=" + page.nextOffset)
            }
        } catch (error: Throwable) {
            diagnosticError("CATALOG_RANK_ROWS_FAILED groupId=" + groupId +
                "; offset=" + requestedOffset + "; elapsedMs=" +
                (android.os.SystemClock.elapsedRealtime() - started), error)
            throw error
        }
    }

    /** Loads one bounded time-window of comments; Core binds continuation cursors to this work/episode. */
    suspend fun danmakuPage(card: WorkCard, episode: Episode, cursor: String = ""): DanmakuPage =
        withContext(Dispatchers.IO) {
            ensureReady()
            val raw = core.listDanmaku(card.id, episode.id, cursor, 0L, 200)
            val root = safeObject(raw)
            val array = root.optJSONArray("items") ?: root.optJSONObject("data")?.optJSONArray("items") ?: JSONArray()
            val items = (0 until array.length()).mapNotNull { index ->
                val value = array.optJSONObject(index) ?: return@mapNotNull null
                val text = value.optNonNullString("text")
                val offset = value.optLong("offset_ms", -1L)
                if (text.isBlank() || offset < 0L) return@mapNotNull null
                DanmakuComment(
                    id = value.optNonNullString("id").ifBlank { "$offset:$text" },
                    text = text.take(180),
                    offsetMs = offset,
                    likes = value.optLong("likes").coerceAtLeast(0L),
                    plusOnes = value.optLong("plus_ones").coerceAtLeast(0L)
                )
            }
            DanmakuPage(
                items = items,
                cursor = root.optNonNullString("cursor"),
                hasMore = root.optBoolean("has_more") && root.optNonNullString("cursor").isNotBlank(),
                startMs = root.optLong("start_ms").coerceAtLeast(0L),
                endMs = root.optLong("end_ms").coerceAtLeast(0L),
                total = root.optLong("total").coerceAtLeast(0L)
            )
        }

    /** Foreground-only, throttled scan. A new season or source is never inferred from title similarity. */
    suspend fun scanFollowUps(maxItems: Int = 12, nowMs: Long = System.currentTimeMillis()): List<FollowUpNotice> =
        followUpScanMutex.withLock {
            withContext(Dispatchers.IO) {
                if (!library.followUpScanDue(nowMs)) return@withContext emptyList()
                val notices = mutableListOf<FollowUpNotice>()
                var succeeded = true
                for (saved in library.followUps().take(maxItems.coerceIn(1, 20))) {
                    val latest = runCatching { detail(saved.id, saved) }.getOrNull()?.card
                    if (latest == null) {
                        succeeded = false
                        continue
                    }
                    if (saved.episodeCount > 0 && latest.episodeCount > saved.episodeCount) {
                        notices += FollowUpNotice(saved, saved.episodeCount, latest.episodeCount)
                    }
                    if (latest.episodeCount > 0) library.updateFollowUpSnapshot(latest)
                }
                library.markFollowUpScanComplete(nowMs, succeeded)
                notices
            }
        }

    /** Call after an explicit Core profile reset so the next catalog operation re-checks readiness. */
    fun invalidateDeviceReadiness() {
        synchronized(readinessLock) { deviceReady.set(false) }
    }

    private fun ensureReady() {
        if (deviceReady.get()) return
        synchronized(readinessLock) {
            if (deviceReady.get()) return
            core.ensureActiveDevice()
            deviceReady.set(true)
        }
    }

    private fun applyFeedPolicy(cards: List<WorkCard>): List<WorkCard> {
        if (cards.isEmpty()) return cards
        val seenIds = library.seenIds()
        val request = JSONObject()
            .put("items", JSONArray().apply { cards.forEach { put(runCatching { JSONObject(it.rawJson) }.getOrDefault(JSONObject().put("id", it.id).put("title", it.title))) } })
            .put("seen_ids", JSONArray(seenIds.toList())).put("limit", 40).put("max_seen_ids", 5000)
        val filtered = runCatching { parseCards(core.filterForYouFeed(request.toString())) }.getOrDefault(cards)
        // An optional seen-ID filter must never erase an otherwise valid recommendation page.
        val candidates = if (filtered.isEmpty() && cards.isNotEmpty()) cards else filtered
        val keys = HashSet<String>()
        return candidates.filter { card -> !library.isIgnored(card) }.filter { card ->
            val key = ContentIdentity.softDedupKey(card.title, card.episodeCount)
            key.isBlank() || keys.add(key)
        }
    }

    private fun parseDetail(raw: String, fallback: WorkCard?): WorkDetail {
        val root = safeObject(raw)
        throwIfExplicitCoreFailure(root, "catalog.detail")
        val outerData = root.optJSONObject("data")
        val data = outerData?.optJSONObject("data") ?: outerData ?: root
        val rows = listOfNotNull(data, data.optJSONObject("series"), data.optJSONObject("detail"),
            data.optJSONObject("work"), data.optJSONObject("catalog"), outerData, root)
        val title = firstText(rows, "title", "series_title", "name").ifBlank { fallback?.title ?: "未命名短剧" }
        val intro = firstText(rows, "description", "intro", "series_intro", "synopsis").ifBlank { fallback?.description.orEmpty() }
        val cover = firstText(rows, "cover_url", "cover", "cover_uri", "series_cover", "coverUrl", "image_url", "thumb", "thumb_url").ifBlank { fallback?.coverUrl.orEmpty() }
        val id = firstText(rows, "id", "series_id", "seriesId", "book_id", "bookId").ifBlank { fallback?.id.orEmpty() }
        val episodeArray = firstArray(rows, "episodes", "episode_list", "episodeList", "episode_items", "episodeItems",
            "video_list", "videoList", "video_items", "videoItems")
            ?: firstArray(rows, "items", "list") ?: root.optJSONArray("episodes") ?: JSONArray()
        val episodes = (0 until episodeArray.length()).mapNotNull { index ->
            val obj = episodeArray.optJSONObject(index) ?: return@mapNotNull null
            val episodeRows = listOfNotNull(obj, obj.optJSONObject("episode"), obj.optJSONObject("video"),
                obj.optJSONObject("video_detail"), obj.optJSONObject("videoDetail"))
            val episodeId = firstText(episodeRows, "id", "episode_id", "episodeId", "item_id", "itemId", "vid", "video_id", "videoId")
            if (episodeId.isBlank()) return@mapNotNull null
            val explicitNumber = firstInt(episodeRows, "number", "episode_number", "episodeNumber", "seq")
            val number = explicitNumber.takeIf { it > 0 } ?: index + 1
            val titleValue = firstText(episodeRows, "title", "name", "episode_title", "episodeTitle").ifBlank { "第" + number + "集" }
            val durationMs = firstInt(episodeRows, "duration_ms", "durationMs").toLong().takeIf { it > 0 }
                ?: firstInt(episodeRows, "duration_seconds", "durationSeconds").toLong().takeIf { it > 0 }?.times(1000L)
                ?: firstInt(episodeRows, "duration").toLong().coerceAtLeast(0L) * 1000L
            Episode(episodeId, titleValue, index, durationMs, obj.toString(),
                playable = obj.optBoolean("playable", true),
                playabilityKnown = obj.optBoolean("playability_known", obj.optBoolean("playabilityKnown", false)))
        }
        val reportedEpisodeCount = firstInt(rows, "episode_count", "episodeCount", "episode_cnt",
            "episodes_count", "total_episodes", "totalEpisodeCount")
        val episodeCount = EpisodeCountResolution.resolve(reportedEpisodeCount, episodes.size, fallback?.episodeCount ?: 0)
        val card = WorkCard(id, title, intro, cover, episodeCount, fallback?.sourceId ?: "beixiaoguo-core", data.toString())
        val summary = detailDiagnosticSummary(raw)
        return WorkDetail(card, episodes, intro, root.toString(), diagnosticSummary = summary)
    }
    private fun parseCards(raw: String, arrayKey: String = "items"): List<WorkCard> {
        val root = safeObject(raw)
        throwIfExplicitCoreFailure(root, "catalog.cards")
        val outerData = root.optJSONObject("data")
        val data = outerData?.optJSONObject("data") ?: outerData ?: root
        val rows = listOfNotNull(data, outerData, root.optJSONObject("result"), root.optJSONObject("payload"), root)
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: root.optJSONArray("data") ?: firstArray(rows, arrayKey, "items", "list", "series", "feed", "cards", "works", "results", "videos") ?: JSONArray()
        val result = ArrayList<WorkCard>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val itemRows = listOfNotNull(obj, obj.optJSONObject("series"), obj.optJSONObject("video_detail"),
                obj.optJSONObject("videoDetail"), obj.optJSONObject("detail"), obj.optJSONObject("work"))
            val id = firstText(itemRows, "id", "series_id", "seriesId", "book_id", "bookId", "short_id", "vid", "item_id", "itemId")
            val title = firstText(itemRows, "title", "series_title", "name", "seriesName", "book_name", "bookName", "video_title")
            if (id.isBlank() || title.isBlank()) continue
            result.add(WorkCard(
                id, title, firstText(itemRows, "description", "intro", "series_intro", "synopsis"),
                firstText(itemRows, "cover_url", "cover", "cover_uri", "series_cover", "coverUrl", "image_url", "thumb", "thumb_url"),
                firstInt(itemRows, "episode_count", "episodeCount", "episode_cnt", "episodes_count", "total_episodes"),
                "beixiaoguo-core", obj.toString()
            ))
        }
        return result
    }

    private fun throwIfExplicitCoreFailure(root: JSONObject, operation: String) {
        if ((root.has("success") && !root.optBoolean("success", true)) ||
            (root.has("ok") && !root.optBoolean("ok", true))) {
            val errorObject = root.optJSONObject("error")
            val code = errorObject?.let { firstText(listOf(it), "code", "kind", "type") }.orEmpty()
            val message = errorObject?.let { firstText(listOf(it), "message", "detail", "reason") }.orEmpty()
                .ifBlank { firstText(listOf(root), "error", "error_code", "code", "message") }
            val summary = listOf(code, message).filter { it.isNotBlank() }.joinToString(":").take(120)
            throw IllegalStateException(operation + " failed" + if (summary.isBlank()) "" else ": " + summary)
        }
    }

    private fun firstBoolean(rows: List<JSONObject>, key: String, fallback: Boolean): Boolean {
        for (row in rows) if (row.has(key)) return row.optBoolean(key, fallback)
        return fallback
    }
    private fun parseStrings(raw: String, preferred: String? = null): List<String> =
        CatalogSearchPayloadParser.parseTerms(raw, preferred)

    private fun safeObject(raw: String) = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    private fun firstText(rows: List<JSONObject>, vararg keys: String): String {
        for (row in rows) for (key in keys) {
            val value = row.opt(key)
            if (value is String && value.isNotBlank()) return value
            if (value is Number) return value.toString()
        }
        return ""
    }
    private fun firstInt(rows: List<JSONObject>, vararg keys: String): Int {
        for (row in rows) for (key in keys) {
            val value = row.opt(key)
            if (value is Number) return value.toInt().coerceAtLeast(0)
            if (value is String) value.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        }
        return 0
    }
    private fun firstArray(rows: List<JSONObject>, vararg keys: String): JSONArray? {
        for (row in rows) for (key in keys) row.optJSONArray(key)?.let { return it }
        return null
    }
}



/** Fallback expansion used only when a short direct search returns no cards. */
internal object CatalogSearchExpansion {
    fun shouldExpand(query: String, cursor: String, items: List<WorkCard>): Boolean =
        query.isNotBlank() && cursor.isBlank() && items.isEmpty() &&
            query.codePointCount(0, query.length) in 1..3

    fun matchingTerms(query: String, suggestions: List<String>): List<String> {
        val needle = query.trim()
        if (needle.isBlank()) return emptyList()
        return suggestions.asSequence()
            .map { it.trim() }
            .filter { it.length > needle.length && it.contains(needle, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(4)
            .toList()
    }
}

/** Orders season rows when the provider exposes an ordinal; otherwise preserves server order. */
internal object CatalogSeasonOrder {
    private val marker = Regex("第\\s*([0-9一二两三四五六七八九十百零〇]+)\\s*[季部]")

    fun order(cards: List<WorkCard>): List<WorkCard> {
        if (cards.size <= 1) return cards
        val numbers = cards.map { card ->
            marker.findAll(card.title).lastOrNull()?.groupValues?.getOrNull(1)?.let(::parseNumber)
        }.toMutableList()
        val missing = numbers.indices.filter { numbers[it] == null }
        val known = numbers.filterNotNull()
        if (missing.size == 1 && 1 !in known && known.any { it > 1 }) numbers[missing.single()] = 1
        val numbered = numbers.filterNotNull()
        if (numbered.size == cards.size && numbered.distinct().size == cards.size && numbered.all { it > 0 }) {
            return cards.indices.sortedBy { numbers[it] }.map { cards[it] }
        }
        return cards
    }

    private fun parseNumber(raw: String): Int {
        raw.toIntOrNull()?.let { return it }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
            '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0
        var current = 0
        for (ch in raw) {
            when (ch) {
                '十' -> { total += maxOf(current, 1) * 10; current = 0 }
                '百' -> { total += maxOf(current, 1) * 100; current = 0 }
                else -> current = digits[ch] ?: 0
            }
        }
        return total + current
    }
}

internal object CatalogSearchRelevance {
    private val numerals = "[0-9一二两三四五六七八九十百零〇]+"
    private val seasonSuffixPattern = Regex("^(.*?)第($numerals)季$")

    fun isRelevant(card: WorkCard, rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return false
        val tokens = q.split(Regex("\\s+")).filter { it.length >= 2 }.ifEmpty { listOf(q) }
        val title = card.title.lowercase(Locale.ROOT)
        val description = card.description.lowercase(Locale.ROOT)
        return title.contains(q) || description.contains(q) ||
            tokens.any { title.contains(it) || description.contains(it) }
    }

    fun filterRelevant(cards: List<WorkCard>, rawQuery: String): List<WorkCard> =
        cards.filter { isRelevant(it, rawQuery) }

    fun matchCount(cards: List<WorkCard>, rawQuery: String): Int =
        filterRelevant(cards, rawQuery).size

    fun orderSeasons(cards: List<WorkCard>): List<WorkCard> {
        if (cards.size <= 1) return cards
        val first = HashMap<String, Int>()
        data class SortKey(val group: Int, val season: Int, val originalIndex: Int)
        val keys = cards.mapIndexed { index, card ->
            val match = seasonSuffixPattern.findAll(card.title).lastOrNull()?.groupValues
                ?: return@mapIndexed SortKey(index, 0, index)
            val group = first.getOrPut(match[1]) { index }
            SortKey(group, parseChineseNumber(match[2]), index)
        }
        return keys.sortedWith(compareBy({ it.group }, { it.season }, { it.originalIndex }))
            .map { cards[it.originalIndex] }
    }

    private fun parseChineseNumber(raw: String): Int {
        raw.toIntOrNull()?.let { return it }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
            '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0
        var current = 0
        for (ch in raw) {
            when (ch) {
                '十' -> { total += maxOf(current, 1) * 10; current = 0 }
                '百' -> { total += maxOf(current, 1) * 100; current = 0 }
                else -> current = digits[ch] ?: 0
            }
        }
        return total + current
    }
}
