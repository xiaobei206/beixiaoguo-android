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

enum class PlaybackLabPreset(
    val id: String,
    val title: String,
    val summary: String,
    val delaySeconds: Int,
    val resourceDepth: Int,
    val ramLimitMiB: Int,
    val diskModeId: String,
    val diskLimitMiB: Int,
    val mediaPrefetchEnabled: Boolean,
    val prefetchLimitMiB: Int
) {
    DEFAULT(
        "default", "默认方案",
        "兼容优先。轻量预热，网络不稳定时优先保证播放成功。",
        9, 1, 128, DiskCacheMode.ON_DEMAND.id, 1024, false, 128
    ),
    OPTIMIZED(
        "optimized", "流畅优化",
        "提前解析后续两集资源；允许符合缓存安全条件的明文流使用磁盘缓存。",
        5, 2, 512, DiskCacheMode.ACTIVE.id, 2048, true, 128
    ),
    FLAGSHIP(
        "flagship", "旗舰性能",
        "更早准备后续两集资源；默认不主动写入视频闪存。",
        3, 2, 2048, DiskCacheMode.OFF.id, 0, true, 0
    ),
    CUSTOM(
        "custom", "自定义",
        "手动调整播放实验室参数。",
        9, 1, 128, DiskCacheMode.ON_DEMAND.id, 1024, false, 128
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
    val ramLimitMiB: Int = 128,
    val diskModeId: String = DiskCacheMode.ON_DEMAND.id,
    val diskLimitMiB: Int = 1024,
    val mediaPrefetchEnabled: Boolean = false,
    val prefetchLimitMiB: Int = 128,
    val mediaPrefetchDepth: Int = 0,
    val backCacheEpisodes: Int = 2
) {
    val profile: PlaybackLabPreset get() = PlaybackLabPreset.fromId(profileId)
    val diskMode: DiskCacheMode get() = DiskCacheMode.fromId(diskModeId)

    fun normalized(): PlaybackLabConfig = copy(
        profileId = if (PlaybackLabPreset.values().any { it.id == profileId }) profileId else PlaybackLabPreset.CUSTOM.id,
        delaySeconds = delaySeconds.coerceIn(0, 60),
        resourceDepth = resourceDepth.coerceIn(1, 5),
        ramLimitMiB = ramLimitMiB.coerceIn(16, 4096),
        diskModeId = DiskCacheMode.fromId(diskModeId).id,
        diskLimitMiB = diskLimitMiB.coerceIn(0, 16 * 1024),
        prefetchLimitMiB = prefetchLimitMiB.coerceIn(0, 1024),
        mediaPrefetchDepth = mediaPrefetchDepth.coerceIn(0, 50),
        backCacheEpisodes = backCacheEpisodes.coerceIn(0, 50)
    )

    fun toJson(): JSONObject = JSONObject()
        .put("schemaVersion", 5)
        .put("profileId", profileId)
        .put("prewarmEnabled", prewarmEnabled)
        .put("delaySeconds", delaySeconds)
        .put("resourceDepth", resourceDepth)
        .put("ramLimitMiB", ramLimitMiB)
        .put("diskModeId", diskModeId)
        .put("diskLimitMiB", diskLimitMiB)
        .put("mediaPrefetchEnabled", mediaPrefetchEnabled)
        .put("prefetchLimitMiB", prefetchLimitMiB)
        .put("mediaPrefetchDepth", mediaPrefetchDepth)
        .put("backCacheEpisodes", backCacheEpisodes)

    companion object {
        fun forPreset(preset: PlaybackLabPreset): PlaybackLabConfig {
            val selected = if (preset == PlaybackLabPreset.CUSTOM) PlaybackLabPreset.DEFAULT else preset
            return PlaybackLabConfig(
                profileId = selected.id,
                prewarmEnabled = true,
                delaySeconds = selected.delaySeconds,
                resourceDepth = selected.resourceDepth,
                ramLimitMiB = selected.ramLimitMiB,
                diskModeId = selected.diskModeId,
                diskLimitMiB = selected.diskLimitMiB,
                mediaPrefetchEnabled = selected.mediaPrefetchEnabled,
                prefetchLimitMiB = selected.prefetchLimitMiB,
                mediaPrefetchDepth = 0,
                backCacheEpisodes = 2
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
                ramLimitMiB = json.optInt("ramLimitMiB", base.ramLimitMiB),
                diskModeId = json.optString("diskModeId", base.diskModeId),
                diskLimitMiB = json.optInt("diskLimitMiB", base.diskLimitMiB),
                mediaPrefetchEnabled = json.optBoolean("mediaPrefetchEnabled", base.mediaPrefetchEnabled),
                prefetchLimitMiB = json.optInt("prefetchLimitMiB", base.prefetchLimitMiB),
                mediaPrefetchDepth = json.optInt("mediaPrefetchDepth", 0),
                backCacheEpisodes = json.optInt("backCacheEpisodes", base.backCacheEpisodes)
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
                .put("schemaVersion", 5)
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
