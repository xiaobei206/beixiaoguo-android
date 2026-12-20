package com.beixiaoguo.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

enum class DiskCacheMode(val id: String, val title: String, val summary: String) {
    OFF("off", "关闭", "不使用视频闪存缓存。"),
    ON_DEMAND("on_demand", "按需介入", "网络读取反复失败时才临时启用闪存缓存。"),
    ACTIVE("active", "主动缓存", "允许符合条件的非受保护 HTTPS 视频使用磁盘缓存。");

    companion object {
        fun fromId(id: String): DiskCacheMode = values().firstOrNull { it.id == id } ?: ON_DEMAND
    }
}

enum class EpisodeTransitionMode(val id: String, val title: String, val summary: String) {
    CLASSIC("classic", "经典切集", "按原有播放结束事件切换下一集。"),
    QUEUE("queue", "队列预排 · 方案 A", "对非受保护 HTTPS 直连流使用单播放器队列；CENC 走单代理安全回退。"),
    DUAL_RELAY("dual_relay", "双核接力 · 方案 B", "当前候选先采用安全预热回退，不宣称已启用第二播放器双核渲染。");

    companion object {
        fun fromId(id: String): EpisodeTransitionMode =
            entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

enum class PlaybackLabPreset(
    val id: String,
    val title: String,
    val summary: String,
    val delaySeconds: Int,
    val resourceDepth: Int,
    val homeFeedBufferCount: Int,
    val ramLimitMiB: Int,
    val ramCacheEnabled: Boolean,
    val diskModeId: String,
    val diskLimitMiB: Int,
    val mediaPrefetchEnabled: Boolean,
    val prefetchLimitMiB: Int
) {
    DEFAULT(
        "default", "默认方案",
        "兼容优先。开启轻量受控 RAM 字节缓存与资源预热，支持首页刷剧秒滑。",
        9, 1, 3, 256, true, DiskCacheMode.ON_DEMAND.id, 1024, false, 128
    ),
    OPTIMIZED(
        "optimized", "流畅优化",
        "提前准备更多资源和正文片段；启用受预算约束的 RAM 字节缓存与安全 HTTPS 闪存缓存。",
        5, 3, 6, 1024, true, DiskCacheMode.ACTIVE.id, 2048, true, 128
    ),
    FLAGSHIP(
        "flagship", "旗舰性能",
        "更早准备更多后续集；启用 4 GiB 目标 RAM 预算并关闭视频闪存缓存。",
        2, 8, 8, 4096, true, DiskCacheMode.OFF.id, 0, true, 0
    ),
    CUSTOM(
        "custom", "自定义",
        "手动调整 RAM、资源预热与闪存缓存参数。",
        9, 1, 3, 256, true, DiskCacheMode.ON_DEMAND.id, 1024, false, 128
    );

    companion object {
        fun fromId(id: String): PlaybackLabPreset = values().firstOrNull { it.id == id } ?: DEFAULT
        val oneTap: List<PlaybackLabPreset> get() = listOf(DEFAULT, OPTIMIZED, FLAGSHIP)
    }
}

data class PlaybackLabConfig(
    val profileId: String = PlaybackLabPreset.DEFAULT.id,
    val prewarmEnabled: Boolean = true,
    val delaySeconds: Int = 9,
    val resourceDepth: Int = 1,
    val homeFeedBufferCount: Int = 3,
    val ramLimitMiB: Int = 256,
    val ramCacheEnabled: Boolean = true,
    val diskModeId: String = DiskCacheMode.ON_DEMAND.id,
    val diskLimitMiB: Int = 1024,
    val mediaPrefetchEnabled: Boolean = false,
    val prefetchLimitMiB: Int = 128,
    val mediaPrefetchDepth: Int = 0,
    val backCacheEpisodes: Int = 2,
    val transitionModeId: String = EpisodeTransitionMode.CLASSIC.id,
    val queueLeadSeconds: Int = 15,
    val queueCrossSeason: Boolean = false,
    val relayLeadSeconds: Int = 10,
    val relayPrerenderFirstFrame: Boolean = true,
    val relayHandoffLeadMs: Int = 120,
    val suppressControlsOnAutoNext: Boolean = true,
    val homeFeedPrewarmEnabled: Boolean = true,
    val homeFeedTransitionModeId: String = "instant_ram",
    val homeFeedMetaDepth: Int = 3,
    val homeFeedBodyDepth: Int = 2,
    val homeFeedBodyCapMiB: Int = 4,
    val homeFeedBackCacheWorks: Int = 1,
    val homeColdStartCacheModeId: String = "metadata_only",
    val homeColdStartStarterLimitMiB: Int = 64
) {
    val profile: PlaybackLabPreset get() = PlaybackLabPreset.fromId(profileId)
    val diskMode: DiskCacheMode get() = DiskCacheMode.fromId(diskModeId)

    fun normalized(): PlaybackLabConfig = copy(
        profileId = if (PlaybackLabPreset.values().any { it.id == profileId }) profileId else PlaybackLabPreset.CUSTOM.id,
        delaySeconds = delaySeconds.coerceIn(0, 60),
        resourceDepth = resourceDepth.coerceIn(1, 20),
        homeFeedBufferCount = homeFeedBufferCount.coerceIn(0, 8),
        ramLimitMiB = ramLimitMiB.coerceIn(64, 8192),
        homeFeedPrewarmEnabled = homeFeedPrewarmEnabled,
        homeFeedTransitionModeId = if (homeFeedTransitionModeId in setOf("classic", "instant_ram")) homeFeedTransitionModeId else "instant_ram",
        homeFeedMetaDepth = homeFeedMetaDepth.coerceIn(0, 30),
        homeFeedBodyDepth = homeFeedBodyDepth.coerceIn(0, 20),
        homeFeedBodyCapMiB = if (homeFeedBodyCapMiB in setOf(0, 4, 8, 16, 32, 64, 128)) homeFeedBodyCapMiB else 4,
        homeFeedBackCacheWorks = homeFeedBackCacheWorks.coerceIn(0, 20),
        homeColdStartCacheModeId = if (homeColdStartCacheModeId in setOf("off", "metadata_only", "metadata_and_clear_starter")) homeColdStartCacheModeId else "metadata_only",
        homeColdStartStarterLimitMiB = homeColdStartStarterLimitMiB.coerceIn(8, 256),
        diskModeId = DiskCacheMode.fromId(diskModeId).id,
        diskLimitMiB = diskLimitMiB.coerceIn(0, 16 * 1024),
        prefetchLimitMiB = prefetchLimitMiB.coerceIn(0, 1024),
        mediaPrefetchDepth = mediaPrefetchDepth.coerceIn(0, 50),
        backCacheEpisodes = backCacheEpisodes.coerceIn(0, 50),
        transitionModeId = EpisodeTransitionMode.fromId(transitionModeId).id,
        queueLeadSeconds = queueLeadSeconds.coerceIn(0, 120),
        relayLeadSeconds = relayLeadSeconds.coerceIn(3, 60),
        relayHandoffLeadMs = (((relayHandoffLeadMs.coerceIn(0, 300) + 5) / 10) * 10).coerceIn(0, 300)
    )

    fun toJson(): JSONObject = JSONObject()
        .put("schemaVersion", 9)
        .put("profileId", profileId)
        .put("prewarmEnabled", prewarmEnabled)
        .put("delaySeconds", delaySeconds)
        .put("resourceDepth", resourceDepth)
        .put("homeFeedBufferCount", homeFeedBufferCount)
        .put("ramLimitMiB", ramLimitMiB)
        .put("ramCacheEnabled", ramCacheEnabled)
        .put("diskModeId", diskModeId)
        .put("diskLimitMiB", diskLimitMiB)
        .put("mediaPrefetchEnabled", mediaPrefetchEnabled)
        .put("prefetchLimitMiB", prefetchLimitMiB)
        .put("mediaPrefetchDepth", mediaPrefetchDepth)
        .put("backCacheEpisodes", backCacheEpisodes)
        .put("transitionModeId", transitionModeId)
        .put("queueLeadSeconds", queueLeadSeconds)
        .put("queueCrossSeason", queueCrossSeason)
        .put("relayLeadSeconds", relayLeadSeconds)
        .put("relayPrerenderFirstFrame", relayPrerenderFirstFrame)
        .put("relayHandoffLeadMs", relayHandoffLeadMs)
        .put("suppressControlsOnAutoNext", suppressControlsOnAutoNext)
        .put("homeFeedPrewarmEnabled", homeFeedPrewarmEnabled)
        .put("homeFeedTransitionModeId", homeFeedTransitionModeId)
        .put("homeFeedMetaDepth", homeFeedMetaDepth)
        .put("homeFeedBodyDepth", homeFeedBodyDepth)
        .put("homeFeedBodyCapMiB", homeFeedBodyCapMiB)
        .put("homeFeedBackCacheWorks", homeFeedBackCacheWorks)
        .put("homeColdStartCacheModeId", homeColdStartCacheModeId)
        .put("homeColdStartStarterLimitMiB", homeColdStartStarterLimitMiB)

    companion object {
        fun forPreset(preset: PlaybackLabPreset): PlaybackLabConfig {
            val selected = if (preset == PlaybackLabPreset.CUSTOM) PlaybackLabPreset.DEFAULT else preset
            return PlaybackLabConfig(
                profileId = selected.id,
                prewarmEnabled = true,
                delaySeconds = selected.delaySeconds,
                resourceDepth = selected.resourceDepth,
                homeFeedBufferCount = selected.homeFeedBufferCount,
                ramLimitMiB = selected.ramLimitMiB,
                ramCacheEnabled = selected.ramCacheEnabled,
                diskModeId = selected.diskModeId,
                diskLimitMiB = selected.diskLimitMiB,
                mediaPrefetchEnabled = selected.mediaPrefetchEnabled,
                prefetchLimitMiB = selected.prefetchLimitMiB,
                mediaPrefetchDepth = when (selected) {
                    PlaybackLabPreset.OPTIMIZED -> 2
                    PlaybackLabPreset.FLAGSHIP -> 8
                    else -> 0
                },
                backCacheEpisodes = when (selected) {
                    PlaybackLabPreset.DEFAULT -> 1
                    PlaybackLabPreset.OPTIMIZED -> 3
                    PlaybackLabPreset.FLAGSHIP -> 10
                    else -> 1
                },
                homeFeedPrewarmEnabled = true,
                homeFeedTransitionModeId = "instant_ram",
                homeFeedMetaDepth = when (selected) {
                    PlaybackLabPreset.DEFAULT -> 3
                    PlaybackLabPreset.OPTIMIZED -> 6
                    PlaybackLabPreset.FLAGSHIP -> 15
                    else -> 3
                },
                homeFeedBodyDepth = when (selected) {
                    PlaybackLabPreset.DEFAULT -> 2
                    PlaybackLabPreset.OPTIMIZED -> 3
                    PlaybackLabPreset.FLAGSHIP -> 8
                    else -> 2
                },
                homeFeedBodyCapMiB = when (selected) {
                    PlaybackLabPreset.DEFAULT -> 4
                    PlaybackLabPreset.OPTIMIZED -> 8
                    PlaybackLabPreset.FLAGSHIP -> 0
                    else -> 4
                },
                homeFeedBackCacheWorks = when (selected) {
                    PlaybackLabPreset.DEFAULT -> 1
                    PlaybackLabPreset.OPTIMIZED -> 3
                    PlaybackLabPreset.FLAGSHIP -> 10
                    else -> 1
                },
                homeColdStartCacheModeId = "metadata_only",
                homeColdStartStarterLimitMiB = 64
            )
        }

        fun fromJson(json: JSONObject): PlaybackLabConfig {
            val id = json.optString("profileId", PlaybackLabPreset.DEFAULT.id)
            val base = forPreset(PlaybackLabPreset.fromId(id))
            return base.copy(
                profileId = id,
                prewarmEnabled = json.optBoolean("prewarmEnabled", base.prewarmEnabled),
                delaySeconds = json.optInt("delaySeconds", base.delaySeconds),
                resourceDepth = json.optInt("resourceDepth", base.resourceDepth),
                homeFeedBufferCount = json.optInt("homeFeedBufferCount", base.homeFeedBufferCount),
                ramLimitMiB = json.optInt("ramLimitMiB", base.ramLimitMiB),
                ramCacheEnabled = json.optBoolean("ramCacheEnabled", base.ramCacheEnabled),
                diskModeId = json.optString("diskModeId", base.diskModeId),
                diskLimitMiB = json.optInt("diskLimitMiB", base.diskLimitMiB),
                mediaPrefetchEnabled = json.optBoolean("mediaPrefetchEnabled", base.mediaPrefetchEnabled),
                prefetchLimitMiB = json.optInt("prefetchLimitMiB", base.prefetchLimitMiB),
                mediaPrefetchDepth = json.optInt("mediaPrefetchDepth", base.mediaPrefetchDepth),
                backCacheEpisodes = json.optInt("backCacheEpisodes", base.backCacheEpisodes),
                homeFeedPrewarmEnabled = json.optBoolean("homeFeedPrewarmEnabled", base.homeFeedPrewarmEnabled),
                homeFeedTransitionModeId = json.optString("homeFeedTransitionModeId", base.homeFeedTransitionModeId),
                homeFeedMetaDepth = json.optInt("homeFeedMetaDepth", json.optInt("homeFeedBufferCount", base.homeFeedMetaDepth)),
                homeFeedBodyDepth = json.optInt("homeFeedBodyDepth", base.homeFeedBodyDepth),
                homeFeedBodyCapMiB = json.optInt("homeFeedBodyCapMiB", base.homeFeedBodyCapMiB),
                homeFeedBackCacheWorks = json.optInt("homeFeedBackCacheWorks", base.homeFeedBackCacheWorks),
                homeColdStartCacheModeId = json.optString("homeColdStartCacheModeId", base.homeColdStartCacheModeId),
                homeColdStartStarterLimitMiB = json.optInt("homeColdStartStarterLimitMiB", base.homeColdStartStarterLimitMiB),
                transitionModeId = json.optString("transitionModeId", EpisodeTransitionMode.CLASSIC.id),
                queueLeadSeconds = json.optInt("queueLeadSeconds", 15),
                queueCrossSeason = json.optBoolean("queueCrossSeason", false),
                relayLeadSeconds = json.optInt("relayLeadSeconds", 10),
                relayPrerenderFirstFrame = json.optBoolean("relayPrerenderFirstFrame", true),
                relayHandoffLeadMs = json.optInt("relayHandoffLeadMs", 120),
                suppressControlsOnAutoNext = json.optBoolean("suppressControlsOnAutoNext", true)
            ).normalized()
        }
    }
}

data class PlaybackLabStats(
    val resourceCacheEntries: Int = 0,
    val resourceCacheBytesEstimate: Long = 0L,
    val memoryTargetBytes: Long = 0L,
    val memoryEffectiveBudgetBytes: Long = 0L,
    val memoryAllocatedBytes: Long = 0L,
    val memoryCachedBytes: Long = 0L,
    val memoryCachedEpisodes: Int = 0,
    val memoryHitBytes: Long = 0L,
    val homeFeedWarmedWorks: Int = 0,
    val deviceTotalMemoryBytes: Long = 0L,
    val deviceAvailableMemoryBytes: Long = 0L,
    val diskCacheInitialized: Boolean = false,
    val diskUsedBytes: Long = 0L,
    val diskLimitBytes: Long = 0L,
    val diskHitBytes: Long = 0L,
    val networkBytes: Long = 0L,
    val prefetchedBytes: Long = 0L,
    val diskStatus: String = "尚未启用",
    val diskError: String = ""
)

data class PlaybackLabState(
    val mobileConfig: PlaybackLabConfig = PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT),
    val wifiConfig: PlaybackLabConfig = PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT),
    val isWifi: Boolean = false
) {
    val activeConfig: PlaybackLabConfig get() = if (isWifi) wifiConfig else mobileConfig
    fun configFor(wifi: Boolean): PlaybackLabConfig = if (wifi) wifiConfig else mobileConfig
}

class PlaybackLabStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "beixiaoguo-playback-lab.json")
    private val mutableState = MutableStateFlow(load())
    val state: StateFlow<PlaybackLabState> = mutableState.asStateFlow()
    val activeConfig: PlaybackLabConfig get() = mutableState.value.activeConfig
    val isWifi: Boolean get() = mutableState.value.isWifi

    fun setNetworkMode(wifi: Boolean): Boolean {
        if (mutableState.value.isWifi == wifi) return false
        mutableState.value = mutableState.value.copy(isWifi = wifi)
        return true
    }

    fun applyPreset(preset: PlaybackLabPreset, forWifi: Boolean = isWifi) {
        if (preset == PlaybackLabPreset.CUSTOM) return
        update(PlaybackLabConfig.forPreset(preset), forWifi)
    }

    fun update(next: PlaybackLabConfig, forWifi: Boolean = isWifi) {
        val safe = next.normalized()
        val updated = if (forWifi) mutableState.value.copy(wifiConfig = safe)
        else mutableState.value.copy(mobileConfig = safe)
        mutableState.value = updated
        save(updated)
    }

    private fun load(): PlaybackLabState = runCatching {
        if (!file.isFile) return@runCatching PlaybackLabState()
        val json = JSONObject(file.readText(Charsets.UTF_8))
        val mobile = json.optJSONObject("mobileConfig")?.let(PlaybackLabConfig::fromJson)
            ?: PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT)
        val wifi = json.optJSONObject("wifiConfig")?.let(PlaybackLabConfig::fromJson)
            ?: PlaybackLabConfig.forPreset(PlaybackLabPreset.DEFAULT)
        PlaybackLabState(mobileConfig = mobile, wifiConfig = wifi)
    }.getOrDefault(PlaybackLabState())

    private fun save(current: PlaybackLabState) {
        runCatching {
            file.parentFile?.mkdirs()
            val json = JSONObject()
                .put("schemaVersion", 9)
                .put("mobileConfig", current.mobileConfig.toJson())
                .put("wifiConfig", current.wifiConfig.toJson())
            val tmp = File(file.parentFile, file.name + ".tmp")
            val backup = File(file.parentFile, file.name + ".bak")
            tmp.writeText(json.toString(), Charsets.UTF_8)
            if (file.exists() && !file.renameTo(backup)) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            backup.delete()
        }
    }
}
