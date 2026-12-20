package com.beixiaoguo.mobile

import android.content.Context
import android.content.SharedPreferences
import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

internal const val HOME_COLD_START_HINT = "HOME_COLD_START_HINT"

internal data class HomeColdStartSnapshot(
    val cards: List<WorkCard>,
    val details: Map<String, WorkDetail>,
)

internal data class HomeColdStartStarter(val variantTitle: String, val file: File)

internal object HomeFeedSnapshotPolicy {
    fun prioritize(
        cards: List<WorkCard>,
        currentIndex: Int,
        unviewedKeys: Set<String>,
        maxCount: Int = 24,
    ): List<WorkCard> {
        val unique = cards.distinctBy { it.hardKey }
        val limit = maxCount.coerceIn(0, 24)
        if (unique.isEmpty() || limit == 0) return emptyList()
        val current = unique.getOrNull(currentIndex.coerceIn(0, unique.lastIndex))
        val after = unique.drop((currentIndex + 1).coerceAtMost(unique.size))
        val nextUnviewed = after.filter { it.hardKey in unviewedKeys }.take(2)
        val excluded = (listOfNotNull(current) + nextUnviewed).mapTo(HashSet()) { it.hardKey }
        val fallback = (after + unique.take(currentIndex.coerceAtLeast(0)).asReversed())
            .filterNot { it.hardKey in excluded }
        return (listOfNotNull(current) + nextUnviewed + fallback)
            .distinctBy { it.hardKey }
            .take(limit)
    }
}

/**
 * Home-feed snapshots are staged in process memory. SharedPreferences and cold-start starter
 * files are updated only by persistIfDirty() from ON_STOP (or an explicit clear action).
 */
internal class HomeColdStartCache(context: Context) {
    private data class StarterCandidate(
        val workId: String,
        val episodeId: String,
        val episodeIndex: Int,
    )

    private data class Staged(
        val cardsJson: String,
        val hintsJson: String,
        val mode: String,
        val starterLimitMiB: Int,
        val starterCandidates: List<StarterCandidate>,
    )

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val starterDirectory = File(appContext.filesDir, "home-cold-start-starters")
    private val staged = LinkedHashMap<String, Staged>()
    private var dirty = false

    @Synchronized
    fun restoreSnapshot(channel: String, mode: String): HomeColdStartSnapshot {
        if (mode == "off") return HomeColdStartSnapshot(emptyList(), emptyMap())
        val cards = parseCards(prefs.getString(cardsKey(channel), "[]").orEmpty()).take(24)
        if (cards.isEmpty()) return HomeColdStartSnapshot(emptyList(), emptyMap())
        val hints = runCatching { JSONObject(prefs.getString(hintsKey(channel), "{}").orEmpty()) }
            .getOrDefault(JSONObject())
        val details = LinkedHashMap<String, WorkDetail>()
        cards.take(3).forEach { card ->
            val rows = hints.optJSONArray(card.hardKey) ?: return@forEach
            val episodes = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("episodeId").takeIf { it.isNotBlank() } ?: continue
                    add(
                        Episode(
                            id = id,
                            title = row.optString("episodeTitle").ifBlank { "第${index + 1}集" }.take(160),
                            index = row.optInt("episodeIndex", index).coerceAtLeast(0),
                            durationMs = row.optLong("durationMs").coerceAtLeast(0L),
                            rawJson = "{}",
                            playable = true,
                            playabilityKnown = false,
                        )
                    )
                }
            }
            if (episodes.isNotEmpty()) {
                details[card.hardKey] = WorkDetail(
                    card = card,
                    episodes = episodes,
                    synopsis = card.description,
                    diagnosticSummary = HOME_COLD_START_HINT,
                )
            }
        }
        return HomeColdStartSnapshot(cards, details)
    }

    @Synchronized
    fun stageSnapshot(
        channel: String,
        cards: List<WorkCard>,
        currentIndex: Int,
        unviewedKeys: Set<String>,
        details: Map<String, WorkDetail>,
        mode: String,
        starterLimitMiB: Int,
        resumeEpisodeIndices: Map<String, Int> = emptyMap(),
    ) {
        val selected = if (mode == "off") emptyList() else
            HomeFeedSnapshotPolicy.prioritize(cards, currentIndex, unviewedKeys, 24)
        val encodedCards = JSONArray().apply {
            selected.forEach { put(JSONObject(it.storedJson())) }
        }.toString()
        val hintDetails = LinkedHashMap<String, WorkDetail>()
        selected.take(3).forEach { card ->
            details[card.hardKey]?.takeIf { it.episodes.isNotEmpty() }?.let { hintDetails[card.hardKey] = it }
        }
        val encodedHints = encodeEpisodeHints(hintDetails, resumeEpisodeIndices)
        val starterCandidates = if (mode == "metadata_and_clear_starter") {
            selected.take(3).mapNotNull { card ->
                val detail = hintDetails[card.hardKey] ?: return@mapNotNull null
                val savedIndex = resumeEpisodeIndices[card.hardKey]
                val episode = detail.episodes.firstOrNull { it.index == savedIndex } ?: detail.episodes.firstOrNull()
                episode?.takeIf { it.id.isNotBlank() }?.let {
                    StarterCandidate(card.id, it.id, it.index.coerceAtLeast(0))
                }
            }
        } else emptyList()
        val next = Staged(
            cardsJson = encodedCards,
            hintsJson = encodedHints,
            mode = mode,
            starterLimitMiB = starterLimitMiB.coerceIn(8, 256),
            starterCandidates = starterCandidates,
        )
        if (staged[channel] != next) dirty = true
        staged[channel] = next
        while (staged.size > 2) staged.remove(staged.keys.first())
    }

    /**
     * The exporter is intentionally only given IDs and a byte budget. It must copy data already
     * present in off-heap RAM; it must not open a network connection.
     */
    @Synchronized
    fun persistIfDirty(
        exportAlreadyCachedHttpsPrefix: ((String, String, Int, Long, File) -> String?)? = null,
    ): Boolean {
        if (!dirty || staged.isEmpty()) return false
        val newFiles = LinkedHashSet<String>()
        val nextIndex = JSONArray()
        val totalLimit = staged.values.last().starterLimitMiB.toLong() * MIB
        var usedBytes = 0L

        if (exportAlreadyCachedHttpsPrefix != null &&
            staged.values.any { it.mode == "metadata_and_clear_starter" }) {
            starterDirectory.mkdirs()
            for (entry in staged.values) {
                if (entry.mode != "metadata_and_clear_starter") continue
                for (candidate in entry.starterCandidates) {
                    val remaining = (totalLimit - usedBytes).coerceAtLeast(0L)
                    if (remaining <= 0L) break
                    val identity = starterIdentity(candidate.workId, candidate.episodeId, candidate.episodeIndex)
                    val temp = File(starterDirectory, ".tmp-${sha256(identity).take(20)}-${System.nanoTime()}.part")
                    val variantTitle = runCatching {
                        exportAlreadyCachedHttpsPrefix(
                            candidate.workId, candidate.episodeId, candidate.episodeIndex, remaining, temp
                        )
                    }.getOrNull()
                    val count = temp.length()
                    if (variantTitle.isNullOrBlank() || !temp.isFile || count <= 0L || count > remaining) {
                        temp.delete()
                        continue
                    }
                    val sha = sha256File(temp)
                    if (sha == null) {
                        temp.delete()
                        continue
                    }
                    val fileKey = sha256(identity + "|" + variantTitle + "|" + sha)
                    val target = File(starterDirectory, "$fileKey.bin")
                    if (target.exists()) {
                        temp.delete()
                    } else if (!temp.renameTo(target)) {
                        runCatching { temp.copyTo(target, overwrite = true) }.onFailure {
                            temp.delete()
                            target.delete()
                        }
                        temp.delete()
                    }
                    if (!target.isFile || target.length() != count) {
                        target.delete()
                        continue
                    }
                    newFiles += fileKey
                    usedBytes += count
                    nextIndex.put(
                        JSONObject()
                            .put("workId", candidate.workId)
                            .put("episodeId", candidate.episodeId)
                            .put("episodeIndex", candidate.episodeIndex)
                            .put("variantTitle", variantTitle.take(80))
                            .put("fileKey", fileKey)
                            .put("sha256", sha)
                            .put("bytes", count)
                    )
                }
            }
        }

        val editor = prefs.edit()
        staged.forEach { (channel, snapshot) ->
            if (prefs.getString(cardsKey(channel), null) != snapshot.cardsJson) {
                editor.putString(cardsKey(channel), snapshot.cardsJson)
            }
            if (prefs.getString(hintsKey(channel), null) != snapshot.hintsJson) {
                editor.putString(hintsKey(channel), snapshot.hintsJson)
            }
        }
        editor.putString(STARTER_INDEX_KEY, nextIndex.toString())
        val committed = runCatching { editor.commit() }.getOrDefault(false)
        if (!committed) {
            newFiles.forEach { File(starterDirectory, "$it.bin").delete() }
            return false
        }

        starterDirectory.listFiles()?.forEach { file ->
            val key = file.name.removeSuffix(".bin")
            if (file.name.endsWith(".bin") && key !in newFiles) file.delete()
            if (file.name.endsWith(".part")) file.delete()
        }
        dirty = false
        staged.clear()
        return true
    }

    @Synchronized
    fun findStarter(workId: String, episodeId: String, episodeIndex: Int): HomeColdStartStarter? {
        val row = readStarterIndex().firstOrNull {
            it.optString("workId") == workId &&
                it.optString("episodeId") == episodeId &&
                it.optInt("episodeIndex", -1) == episodeIndex
        } ?: return null
        val key = row.optString("fileKey")
        if (!SAFE_FILE_KEY.matches(key)) return null
        val file = File(starterDirectory, "$key.bin")
        if (!file.isFile || file.length() <= 0L || row.optLong("bytes") != file.length()) return null
        val expected = row.optString("sha256")
        if (!SAFE_SHA.matches(expected) || sha256File(file) != expected) {
            file.delete()
            return null
        }
        return HomeColdStartStarter(row.optString("variantTitle").take(80), file)
    }

    @Synchronized
    fun clear() {
        staged.clear()
        dirty = false
        val editor = prefs.edit()
        prefs.all.keys.filter {
            it.startsWith("cards:") || it.startsWith("episodes:") || it == STARTER_INDEX_KEY
        }.forEach(editor::remove)
        runCatching { editor.commit() }
        starterDirectory.deleteRecursively()
    }

    private fun parseCards(raw: String): List<WorkCard> = runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val value = array.optJSONObject(index) ?: continue
                WorkCard.fromStoredJson(value).takeIf { it.id.isNotBlank() }?.let(::add)
            }
        }
    }.getOrDefault(emptyList())

    private fun readStarterIndex(): List<JSONObject> = runCatching {
        val array = JSONArray(prefs.getString(STARTER_INDEX_KEY, "[]").orEmpty())
        buildList { for (index in 0 until array.length()) array.optJSONObject(index)?.let(::add) }
    }.getOrDefault(emptyList())

    private fun cardsKey(channel: String) = "cards:$channel"
    private fun hintsKey(channel: String) = "episodes:$channel"

    companion object {
        private const val PREFS_NAME = "beixiaoguo-home-feed-v1"
        private const val STARTER_INDEX_KEY = "home_cold_start_starter_index"
        private const val MIB = 1024L * 1024L
        private val SAFE_FILE_KEY = Regex("^[0-9a-f]{64}$")
        private val SAFE_SHA = Regex("^[0-9a-f]{64}$")

        internal fun encodeEpisodeHints(
            details: Map<String, WorkDetail>,
            resumeEpisodeIndices: Map<String, Int> = emptyMap(),
        ): String = JSONObject().apply {
            details.forEach { (workKey, detail) ->
                val preferredIndex = resumeEpisodeIndices[workKey]
                val episode = detail.episodes.firstOrNull { it.index == preferredIndex } ?: detail.episodes.firstOrNull()
                put(workKey, JSONArray().apply {
                    if (episode != null && episode.id.isNotBlank()) {
                        put(
                            JSONObject()
                                .put("episodeId", episode.id)
                                .put("episodeIndex", episode.index.coerceAtLeast(0))
                                .put("episodeTitle", episode.title.take(160))
                                .put("durationMs", episode.durationMs.coerceAtLeast(0L))
                        )
                    }
                })
            }
        }.toString()

        private fun starterIdentity(workId: String, episodeId: String, episodeIndex: Int) =
            "$workId#$episodeId#$episodeIndex"

        private fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        private fun sha256File(file: File): String? = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }.getOrNull()
    }
}
