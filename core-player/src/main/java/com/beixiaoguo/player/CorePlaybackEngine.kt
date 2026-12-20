package com.beixiaoguo.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.TextureView
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.beixiaoguo.core.BeixiaoguoClient
import com.beixiaoguo.core.CoreException
import com.beixiaoguo.coreadapter.DiagnosticPayloadSummary
import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.WorkDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class PlaybackHostMode { HOME_FEED, FORMAL_PLAYER }

data class HomeFeedPrewarmTarget(val detail: WorkDetail, val episodeIndex: Int)

data class DecoderRecord(val name: String, val hardware: Boolean, val mimeTypes: List<String>, val details: List<String>)

object DecoderCapabilities {
    fun enumerate(): List<DecoderRecord> {
        val infos = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.getOrDefault(emptyArray())
        return infos.filterNot { it.isEncoder }.mapNotNull { codec ->
            val mimes = codec.supportedTypes.map { it.lowercase(Locale.ROOT) }.filter {
                it == MediaFormat.MIMETYPE_VIDEO_AVC || it == MediaFormat.MIMETYPE_VIDEO_HEVC ||
                    it == "video/av01" || it == "video/x-vnd.on2.vp9"
            }
            if (mimes.isEmpty()) return@mapNotNull null
            val details = mimes.mapNotNull { mime ->
                runCatching {
                    val caps = codec.getCapabilitiesForType(mime).videoCapabilities ?: return@runCatching null
                    val landscape1080 = runCatching { caps.isSizeSupported(1920, 1080) }.getOrDefault(false)
                    val portrait1080 = runCatching { caps.isSizeSupported(1080, 1920) }.getOrDefault(false)
                    mime + ":align=" + caps.widthAlignment + "x" + caps.heightAlignment +
                        ",max=" + caps.supportedWidths.upper + "x" + caps.supportedHeights.upper +
                        ",1920x1080=" + landscape1080 + ",1080x1920=" + portrait1080
                }.getOrNull()
            }
            DecoderRecord(codec.name, isHardware(codec), mimes, details)
        }.sortedWith(compareByDescending<DecoderRecord> { it.hardware }.thenBy { it.name })
    }

    fun supportedCoreCodecLabels(hardwareOnly: Boolean = false): List<String> {
        val mimes = enumerate().filter { !hardwareOnly || it.hardware }.flatMap { it.mimeTypes }.toSet()
        return buildList {
            if (MediaFormat.MIMETYPE_VIDEO_AVC in mimes) add("h264")
            if (MediaFormat.MIMETYPE_VIDEO_HEVC in mimes) add("hevc")
            if ("video/av01" in mimes) add("av1")
            if ("video/x-vnd.on2.vp9" in mimes) add("vp9")
        }
    }

    fun jsonCapabilities(): JSONObject {
        val supported = supportedCoreCodecLabels()
        val hardware = supportedCoreCodecLabels(hardwareOnly = true)
        return JSONObject()
            .put("supported_codecs", JSONArray(supported))
            .put("hardware_codecs", JSONArray(hardware))
            .put("preferred_codecs", JSONArray(listOf("h264", "hevc", "av1").filter { it in hardware }))
    }

    fun summary(): String {
        val rows = enumerate()
        val supported = rows.flatMap { it.mimeTypes }.distinct().sorted().joinToString(",").ifBlank { "none" }
        val hardware = rows.filter { it.hardware }
        val decoderNames = hardware.take(8).joinToString(",") { it.name + "[" + it.mimeTypes.joinToString("+") + "]" }
        return "supportedMimes=" + supported + "; hardwareVideoDecoders=" + hardware.size +
            "; hardwareSamples=" + decoderNames.ifBlank { "none" }
    }

    fun report(): String = buildString {
        appendLine("Beixiaoguo decoder capability snapshot")
        appendLine("Device: " + Build.MANUFACTURER + " " + Build.MODEL + " / Android API " + Build.VERSION.SDK_INT)
        appendLine("Capability enumeration is advisory; real playback on the target device is the acceptance test.")
        enumerate().forEach { row ->
            appendLine((if (row.hardware) "[HW] " else "[SW/unknown] ") + row.name)
            row.details.forEach { appendLine("  " + it) }
        }
    }

    private fun isHardware(codec: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            return runCatching { codec.isHardwareAccelerated && !codec.isSoftwareOnly }.getOrDefault(false)
        }
        val name = codec.name.lowercase(Locale.ROOT)
        return !(name.startsWith("omx.google.") || name.startsWith("c2.android.") ||
            name.startsWith("omx.ffmpeg.") || name.startsWith("c2.ffmpeg.") || name.contains(".sw"))
    }
}

internal fun formatCoreErrorParts(parts: List<String>): String =
    parts.filter { it.isNotBlank() }.distinct().joinToString("; ")
        .ifBlank { "unspecified_core_error" }

enum class PlaybackFailureLayer { RESOURCE, SECURITY_POLICY, CONTAINER_OR_DECRYPTION, DECODER, OUTPUT, UNKNOWN }

object PlaybackRecoveryPolicy {
    const val MAX_NETWORK_RETRIES = 1
    const val MAX_DECODER_FALLBACKS = 2

    fun networkRetryDelayMs(attempt: Int) = if (attempt <= 1) 750L else 1500L

    internal fun classifyErrorCode(errorCode: Int): PlaybackFailureLayer? = when (errorCode) {
        2007 -> PlaybackFailureLayer.SECURITY_POLICY // Media3: cleartext HTTP is not permitted.
        in 2000..2999 -> PlaybackFailureLayer.RESOURCE
        in 3000..3999 -> PlaybackFailureLayer.CONTAINER_OR_DECRYPTION
        in 4000..4999 -> PlaybackFailureLayer.DECODER
        in 5000..5999 -> PlaybackFailureLayer.OUTPUT
        in 6000..6999 -> PlaybackFailureLayer.CONTAINER_OR_DECRYPTION
        in 7000..7999 -> PlaybackFailureLayer.OUTPUT
        else -> null
    }

    fun classify(error: Throwable): PlaybackFailureLayer {
        if (error is PlaybackException) classifyErrorCode(error.errorCode)?.let { return it }
        val chain = generateSequence(error) { it.cause }.take(12).toList()
        val names = chain.joinToString(" ") { it.javaClass.name + " " + it.message.orEmpty() }.lowercase(Locale.ROOT)
        if (names.contains("cleartext") && names.contains("http")) return PlaybackFailureLayer.SECURITY_POLICY
        if (names.contains("nocompatiblestream") || names.contains("decoderinitializationexception") ||
            names.contains("mediacodec") || names.contains("decoder failed") ||
            names.contains("codec error")) return PlaybackFailureLayer.DECODER
        if (names.contains("parserexception") || names.contains("cenc") || names.contains("decrypt") ||
            names.contains("mp4") || names.contains("extractor") || names.contains("malformed container")) {
            return PlaybackFailureLayer.CONTAINER_OR_DECRYPTION
        }
        if (chain.any { it is IOException } || names.contains("http") || names.contains("timeout") ||
            names.contains("connection") || names.contains("signature")) return PlaybackFailureLayer.RESOURCE
        if (names.contains("surface") || names.contains("render") || names.contains("output")) return PlaybackFailureLayer.OUTPUT
        return PlaybackFailureLayer.UNKNOWN
    }

    fun nextDecoderFallback(currentIndex: Int, variantCount: Int, attempts: Int): Int? {
        if (attempts >= MAX_DECODER_FALLBACKS) return null
        return (currentIndex + 1).takeIf { it < variantCount }
    }

    internal fun isAllowedMediaUrl(raw: String): Boolean {
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT)?.trim('[', ']') ?: return false
        if (scheme == "https") return true
        if (scheme != "http") return false
        // Core's CENC proxy is loopback-only. External plaintext media remains blocked.
        return host == "127.0.0.1" || host == "localhost" || host == "::1"
    }

    fun userMessage(layer: PlaybackFailureLayer): String = when (layer) {
        PlaybackFailureLayer.RESOURCE -> "资源请求失败，请检查网络或重试"
        PlaybackFailureLayer.SECURITY_POLICY -> "外部 HTTP 明文媒体已被系统安全策略拦截，请选择 HTTPS 清晰度"
        PlaybackFailureLayer.CONTAINER_OR_DECRYPTION -> "媒体容器或解密处理失败"
        PlaybackFailureLayer.DECODER -> "当前设备无法解码此档位"
        PlaybackFailureLayer.OUTPUT -> "视频画面输出异常，请重试播放"
        PlaybackFailureLayer.UNKNOWN -> "播放失败，请查看诊断信息"
    }
}

data class PlaybackVariant(
    val url: String,
    val title: String,
    val width: Int,
    val height: Int,
    val protected: Boolean,
    val headers: Map<String, String>,
    val alternateUrls: List<String> = emptyList(),
    val codec: String = ""
) {
    val shortSide: Int get() = listOf(width, height).filter { it > 0 }.minOrNull()
        ?: resolutionRegex.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?: 0

    private companion object {
        val resolutionRegex = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
    }
}

internal object PlaybackVariantSelector {
    private fun policyPenalty(variant: PlaybackVariant): Int =
        if (variant.protected || PlaybackRecoveryPolicy.isAllowedMediaUrl(variant.url)) 0 else 1

    fun decoderFallbackIndex(currentIndex: Int, variants: List<PlaybackVariant>, attempts: Int): Int? {
        if (currentIndex !in variants.indices || attempts < 0) return null
        val current = variants[currentIndex]
        val currentResolution = current.shortSide
        fun avc(variant: PlaybackVariant): Boolean {
            val codec = (variant.codec + " " + variant.title).lowercase()
            return codec.contains("avc") || codec.contains("h264") || codec.contains("h.264") || codec.contains("avc1")
        }
        val candidates = variants.indices.filter { it != currentIndex }
        if (attempts >= candidates.size) return null
        return candidates.sortedWith(
            compareBy<Int> { index ->
                val candidate = variants[index]
                when {
                    currentResolution > 0 && candidate.shortSide == currentResolution && avc(candidate) -> 0
                    currentResolution > 0 && candidate.shortSide == currentResolution -> 1
                    avc(candidate) && (currentResolution <= 0 || candidate.shortSide in 1..currentResolution) -> 2
                    currentResolution > 0 && candidate.shortSide in 1..currentResolution -> 3
                    else -> 4
                }
            }.thenBy { index ->
                val value = variants[index].shortSide
                if (currentResolution > 0 && value > 0) kotlin.math.abs(value - currentResolution) else Int.MAX_VALUE
            }.thenBy { it }
        ).getOrNull(attempts)
    }

    fun orderVariants(parsed: List<PlaybackVariant>, selectedUrl: String): List<PlaybackVariant> {
        val deduplicated = parsed.distinctBy { it.url }
        return deduplicated.sortedWith(
            compareBy<PlaybackVariant> { policyPenalty(it) }
                .thenBy { if (selectedUrl.isNotBlank() && it.url == selectedUrl) 0 else 1 }
                .thenByDescending { it.shortSide }
                .thenBy { it.title }
        )
    }
}

sealed interface SleepTimer {
    data object Off : SleepTimer
    data object EndOfEpisode : SleepTimer
    data class Minutes(val minutes: Int) : SleepTimer
}

data class PlaybackSnapshot(
    val status: String = "idle",
    val message: String = "",
    val workId: String = "",
    val workTitle: String = "",
    val episodeId: String = "",
    val episodeTitle: String = "",
    val episodeIndex: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val sleepTimer: SleepTimer = SleepTimer.Off,
    val sleepAtEpochMs: Long = 0L,
    val prewarmStatus: String = "待命",
    val prewarmEpisodes: List<Int> = emptyList(),
    val speed: Float = 1.0f,
    val variantTitle: String = "",
    val decoderName: String = "",
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val firstFrameMs: Long = 0L,
    val availableVariants: List<String> = emptyList(),
    val autoPlayNext: Boolean = true,
    val failureLayer: PlaybackFailureLayer? = null,
    val transitionStatus: String = "经典切集",
    val lastSwitchLatencyMs: Long? = null,
    val lastTransitionWasAuto: Boolean = false
)

private class PlaybackStageException(val stageName: String, cause: Throwable) :
    IllegalStateException(cause.message ?: cause.javaClass.simpleName, cause)

@OptIn(UnstableApi::class)
class CorePlaybackEngine(
    context: Context,
    private val core: BeixiaoguoClient,
    private val resolveNextSeason: suspend (WorkDetail) -> WorkDetail? = { null },
) {
    private val appContext = context.applicationContext
    private val qualityPreferences = appContext.getSharedPreferences("beixiaoguo-playback-preferences", Context.MODE_PRIVATE)
    @Volatile private var preferredVariantTitle: String = qualityPreferences.getString("preferred_variant_title", "").orEmpty()
    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 250, 1_000)
                .build()
        )
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val coreControlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val proxyMutex = Mutex()
    // The native Core resolver is shared by playback and background prewarm jobs.
    // Serialize requests so feed lookahead cannot race an episode transition.
    private val resolvePlaybackMutex = Mutex()
    private val generation = AtomicLong(0L)
    private val foregroundResolveWaiters = AtomicInteger(0)
    private val resolvePlaybackInFlight = AtomicInteger(0)
    private var activeJob: Job? = null
    private var cancellationJob: Job? = null
    private var sleepJob: Job? = null
    private var prewarmJob: Job? = null
    private var homeFeedBodyPrewarmJob: Job? = null
    @Volatile private var homeFeedBodyPrewarmRetryRequested = false
    @Volatile private var homeFeedPrewarmTargets: List<HomeFeedPrewarmTarget> = emptyList()
    @Volatile private var labConfig = PlaybackLabConfig()
    @Volatile private var hostMode = PlaybackHostMode.HOME_FEED
    @Volatile private var activePlaybackProxy = false
    @Volatile private var activePlaybackProxyOwner: Any? = null
    @Volatile private var activeProtectedScopeKey: String? = null
    private var preparedTokenForFirstFrame = -1L
    @Volatile private var coldStartStarterLoader: ((String, String, Int) -> Pair<String, File>?)? = null
    private val mediaDiskCache = PlaybackMediaCache(appContext)
    private val prewarmedVariants = object : LinkedHashMap<String, Pair<Long, List<PlaybackVariant>>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<PlaybackVariant>>>?): Boolean =
            size > maxOf(32, labConfig.resourceDepth + labConfig.homeFeedMetaDepth + 12)
    }
    private val activeJobGeneration = AtomicLong(0L)
    private val mutableState = MutableStateFlow(PlaybackSnapshot())
    val state: StateFlow<PlaybackSnapshot> = mutableState.asStateFlow()
    private var activeDetail: WorkDetail? = null
    // Keep ExoPlayer's surface stable across Compose progress/state recompositions.
    private var attachedTextureView: TextureView? = null
    private var attachedSurfaceView: SurfaceView? = null
    @Volatile var onAutoSeasonChanged: ((WorkDetail) -> Unit)? = null
    private var activeEpisodeIndex = 0
    private var variants: List<PlaybackVariant> = emptyList()
    private var activeVariantsFromPrewarm = false
    private var prewarmResolveRetryUsed = false
    private var activeVariantIndex = 0
    private var decoderFallbackOriginIndex = 0
    private var transitionQueueJob: Job? = null
    private var queuedEpisodeIndex: Int? = null
    private var queuedVariants: List<PlaybackVariant> = emptyList()
    private var queuedVariantIndex = 0
    private var pendingSwitchStartedAtElapsedMs = 0L
    private var decoderFallbacks = 0
    private var networkRetries = 0
    private var requestStartedAt = 0L
    private var pendingStartPositionMs = 0L
    private var autoPlayNextEnabled = true
    private var endedHandledGeneration = -1L

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                update { it.copy(isPlaying = isPlaying, status = if (isPlaying) "playing" else if (it.status == "playing") "paused" else it.status) }
                if (isPlaying) schedulePrewarm() else pausePrewarm()
            }
            override fun onIsLoadingChanged(isLoading: Boolean) {
                if (!isLoading && hostMode == PlaybackHostMode.HOME_FEED &&
                    !activePlaybackProxy && mutableState.value.firstFrameMs > 0L
                ) {
                    maybeTriggerHomeFeedBodyPrewarm()
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val next = when (playbackState) {
                    Player.STATE_BUFFERING -> "buffering"
                    Player.STATE_READY -> if (player.isPlaying) "playing" else if (player.playWhenReady) "buffering" else "paused"
                    Player.STATE_ENDED -> "ended"
                    Player.STATE_IDLE -> if (mutableState.value.status == "loading") "loading" else "idle"
                    else -> mutableState.value.status
                }
                update { it.copy(status = next, positionMs = player.currentPosition.coerceAtLeast(0L), durationMs = player.duration.takeIf { d -> d > 0 } ?: it.durationMs) }
                PlaybackDiagnostics.record("Player state=" + next)
                if (playbackState == Player.STATE_ENDED) {
                    // If a clear-media queue item is present, ExoPlayer owns the next transition.
                    if (queuedEpisodeIndex != null && player.currentMediaItemIndex < player.mediaItemCount - 1) return
                    // Guard against duplicate ENDED callbacks cascading through episodes/seasons.
                    val token = generation.get()
                    if (endedHandledGeneration == token) return
                    endedHandledGeneration = token
                    if (mutableState.value.sleepTimer == SleepTimer.EndOfEpisode) {
                        setSleepTimer(SleepTimer.Off)
                        return
                    }
                    if (!autoPlayNextEnabled) return
                    val detail = activeDetail ?: return
                    val endedIndex = activeEpisodeIndex
                    val nextIndex = ((endedIndex + 1) until detail.episodes.size)
                        .firstOrNull { index -> detail.episodes[index].let { it.playable || !it.playabilityKnown } }
                    scope.launch {
                        delay(250)
                        if (token != generation.get() || activeEpisodeIndex != endedIndex ||
                            !autoPlayNextEnabled || player.playbackState != Player.STATE_ENDED) return@launch
                        if (nextIndex != null) {
                            play(detail, nextIndex, transitionWasAuto = true)
                            return@launch
                        }
                        val nextSeason = try {
                            resolveNextSeason(detail)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            PlaybackDiagnostics.recordThrowable("PLAYBACK_NEXT_SEASON_FAILED", error)
                            null
                        } ?: return@launch
                        if (token != generation.get() || activeEpisodeIndex != endedIndex ||
                            !autoPlayNextEnabled || player.playbackState != Player.STATE_ENDED ||
                            nextSeason.episodes.isEmpty()) return@launch
                        val firstPlayable = nextSeason.episodes.indexOfFirst { it.playable }
                        if (firstPlayable < 0) return@launch
                        onAutoSeasonChanged?.invoke(nextSeason)
                        PlaybackDiagnostics.record("PLAYBACK_AUTO_NEXT_SEASON workId=" + nextSeason.card.id +
                            "; episodeIndex=" + firstPlayable)
                        play(nextSeason, firstPlayable, transitionWasAuto = true)
                    }
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                transitionQueueJob = null
                val queuedIndex = mediaItem?.mediaId?.takeIf { it.startsWith("bxg-queued:") }
                    ?.substringAfter("bxg-queued:")?.toIntOrNull() ?: return
                if (queuedEpisodeIndex != queuedIndex) return
                val detail = activeDetail ?: return
                val episode = detail.episodes.getOrNull(queuedIndex) ?: return
                activeEpisodeIndex = queuedIndex
                variants = queuedVariants
                activeVariantIndex = queuedVariantIndex.coerceIn(0, (variants.size - 1).coerceAtLeast(0))
                queuedEpisodeIndex = null
                queuedVariants = emptyList()
                queuedVariantIndex = 0
                if (player.currentMediaItemIndex > 0) {
                    runCatching { player.removeMediaItems(0, player.currentMediaItemIndex) }
                }
                mediaDiskCache.setActiveEpisode(detail.card.id, queuedIndex, labConfig.backCacheEpisodes)
                val now = SystemClock.elapsedRealtime()
                requestStartedAt = now
                pendingSwitchStartedAtElapsedMs = now
                preparedTokenForFirstFrame = generation.get()
                LivePlaybackMetrics.beginEpisode(episode.id)
                update {
                    it.copy(
                        status = "buffering",
                        message = "队列预排接力中…",
                        workId = detail.card.id,
                        workTitle = detail.card.title,
                        episodeId = episode.id,
                        episodeTitle = episode.title,
                        episodeIndex = queuedIndex,
                        positionMs = 0L,
                        durationMs = episode.durationMs,
                        variantTitle = variants.getOrNull(activeVariantIndex)?.title.orEmpty(),
                        availableVariants = variants.map { variant -> variant.title },
                        transitionStatus = transitionStatus(labConfig, variants.getOrNull(activeVariantIndex)?.protected == true),
                        lastTransitionWasAuto = true,
                        failureLayer = null,
                    )
                }
                PlaybackDiagnostics.record("PLAYBACK_QUEUE_TRANSITION episodeIndex=" + queuedIndex + "; reason=" + reason)
                schedulePrewarm()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
                LivePlaybackMetrics.beginEpisode(mutableState.value.episodeId, videoSize.width, videoSize.height)
                PlaybackDiagnostics.record("Video size=" + videoSize.width + "x" + videoSize.height)
            }
            override fun onPlayerError(error: PlaybackException) { handlePlaybackError(error) }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                if (preparedTokenForFirstFrame != generation.get() || player.currentMediaItem == null) return
                val elapsed = (SystemClock.elapsedRealtime() - requestStartedAt).coerceAtLeast(0L)
                val switchLatency = pendingSwitchStartedAtElapsedMs.takeIf { it > 0L }
                    ?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
                if (switchLatency != null) pendingSwitchStartedAtElapsedMs = 0L
                pendingStartPositionMs = 0L
                update {
                    it.copy(
                        status = "playing",
                        firstFrameMs = elapsed,
                        message = "",
                        lastSwitchLatencyMs = switchLatency ?: it.lastSwitchLatencyMs,
                    )
                }
                PlaybackDiagnostics.record("First frame ms=" + elapsed + "; switchLatencyMs=" + (switchLatency?.toString() ?: "n/a"))
                if (hostMode == PlaybackHostMode.HOME_FEED) maybeTriggerHomeFeedBodyPrewarm()
            }
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                update { it.copy(decoderName = decoderName) }
                LivePlaybackMetrics.onDecoderInitialized(decoderName)
                PlaybackDiagnostics.record("Decoder initialized; durationMs=" + initializationDurationMs + "; name=" + decoderName)
            }
            override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                LivePlaybackMetrics.onBandwidthEstimate(bitrateEstimate)
            }
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                LivePlaybackMetrics.onVideoFormat(format)
            }
            override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                LivePlaybackMetrics.onAudioFormat(format)
            }
            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                LivePlaybackMetrics.onDroppedVideoFrames(droppedFrames)
            }
            override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
                PlaybackDiagnostics.recordThrowable("Codec event error=" + videoCodecError.javaClass.simpleName, videoCodecError)
            }
        })
        scope.launch {
            while (true) {
                delay(250)
                if (player.currentMediaItem != null) {
                    val liveDuration = player.duration.takeIf {
                        it > 0L && it != androidx.media3.common.C.TIME_UNSET
                    }
                    update {
                        it.copy(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            durationMs = liveDuration ?: it.durationMs,
                            isPlaying = player.isPlaying
                        )
                    }
                }
            }
        }
    }

    fun play(
        detail: WorkDetail,
        episodeIndex: Int = 0,
        startPositionMs: Long = 0L,
        transitionWasAuto: Boolean = false,
    ) {
        pausePrewarm(cancelQueue = true)
        cancelHomeFeedBodyPrewarm()
        val previousJob = activeJob
        val needsCoreCancellation = previousJob?.isActive == true && resolvePlaybackInFlight.get() > 0
        val token = generation.incrementAndGet()
        preparedTokenForFirstFrame = -1L
        activeJobGeneration.incrementAndGet()
        previousJob?.cancel()
        activeJob = null
        val cancellation = if (needsCoreCancellation) scheduleCoreCancellation(cancelCoreHttp = true) else cancellationJob

        val priorDetail = activeDetail
        val nextIndex = episodeIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
        val isEpisodeSwitch = priorDetail != null &&
            (priorDetail.card.id != detail.card.id || activeEpisodeIndex != nextIndex)
        pendingSwitchStartedAtElapsedMs = if (isEpisodeSwitch) SystemClock.elapsedRealtime() else 0L
        queuedEpisodeIndex = null
        queuedVariants = emptyList()
        queuedVariantIndex = 0
        activeDetail = detail
        activeEpisodeIndex = nextIndex
        mediaDiskCache.setActiveEpisode(detail.card.id, activeEpisodeIndex, labConfig.backCacheEpisodes)
        variants = emptyList()
        activeVariantsFromPrewarm = false
        prewarmResolveRetryUsed = false
        activeVariantIndex = 0
        decoderFallbacks = 0
        networkRetries = 0
        pendingStartPositionMs = startPositionMs.coerceAtLeast(0L)
        player.playWhenReady = false
        player.stop()
        // Clear the prior episode timeline so its end position cannot seek the next episode.
        player.clearMediaItems()
        requestStartedAt = SystemClock.elapsedRealtime()
        val episode = detail.episodes.getOrNull(activeEpisodeIndex)
        LivePlaybackMetrics.beginEpisode(episode?.id.orEmpty())
        PlaybackDiagnostics.record("Stage=play_start; workId=" + detail.card.id +
            "; title=" + detail.card.title.take(100) + "; episodeCount=" + detail.episodes.size +
            "; " + detail.diagnosticSummary)
        update { it.copy(status = "loading", message = "正在载入播放资源…",
            workId = detail.card.id, workTitle = detail.card.title,
            episodeId = episode?.id.orEmpty(), episodeTitle = episode?.title.orEmpty(),
            episodeIndex = activeEpisodeIndex, positionMs = 0L, durationMs = episode?.durationMs ?: 0L,
            isPlaying = false, variantTitle = "", decoderName = "", firstFrameMs = 0L,
            videoWidth = 0, videoHeight = 0, availableVariants = emptyList(), failureLayer = null,
            transitionStatus = transitionStatus(labConfig, false), lastTransitionWasAuto = transitionWasAuto) }
        if (episode == null) {
            fail("detail_empty_episodes", IllegalStateException("No episode in series detail"), PlaybackFailureLayer.UNKNOWN)
            return
        }
        if (episode.playabilityKnown && !episode.playable) {
            fail("episode_unplayable", IllegalStateException("Episode is currently unavailable"), PlaybackFailureLayer.RESOURCE)
            return
        }

        val taskEpoch = activeJobGeneration.incrementAndGet()
        activeJob = scope.launch {
            var stage = "wait_previous_cancellation"
            try {
                cancellation?.join()
                if (token != generation.get()) return@launch
                stage = "stop_previous_proxy"
                PlaybackDiagnostics.record("Stage=" + stage)
                stopProxySafely()
                if (token != generation.get()) return@launch
                val options = JSONObject().put("quality", "1080p")
                    .put("capabilities", DecoderCapabilities.jsonCapabilities())
                // Native ResolvePlayback may block; it is intentionally not protected by the proxy mutex.
                stage = "resolve_playback"
                PlaybackDiagnostics.record("Stage=resolve_playback_start")
                val prewarmKey = detail.card.id + "|" + episode.id
                val warmedVariants = synchronized(prewarmedVariants) {
                    prewarmedVariants[prewarmKey]
                        ?.takeIf { SystemClock.elapsedRealtime() - it.first in 0L..(4 * 60 * 1000L) }
                        ?.second
                }
                val parsed = if (!warmedVariants.isNullOrEmpty()) {
                    activeVariantsFromPrewarm = true
                    PlaybackDiagnostics.record("PREWARM_CACHE_HIT episodeIndex=" + activeEpisodeIndex + "; variants=" + warmedVariants.size)
                    warmedVariants
                } else {
                    activeVariantsFromPrewarm = false
                    val raw = resolvePlaybackJson(episode.id, options.toString(), foreground = true)
                    if (token != generation.get()) return@launch
                    PlaybackDiagnostics.record("Stage=resolve_playback_done; " + summarizeCoreJson(raw))
                    stage = "parse_variants"
                    parseVariants(raw)
                }
                PlaybackDiagnostics.record("Stage=parse_variants_done; count=" + parsed.size)
                if (parsed.isEmpty()) throw IllegalStateException("Core returned no playable variants")
                // parseVariants already preserves selected_stream priority. Never re-sort here.
                variants = parsed
                activeVariantIndex = preferredVariantIndex(parsed)
                decoderFallbackOriginIndex = activeVariantIndex
                update { it.copy(availableVariants = variants.map { item -> item.title }) }
                stage = "activate_variant"
                PlaybackDiagnostics.record("Stage=activate_variant_start; index=" + activeVariantIndex)
                activateVariantLocked(token, activeVariantIndex)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (token == generation.get()) {
                    if (activeVariantsFromPrewarm && !prewarmResolveRetryUsed) {
                        prewarmResolveRetryUsed = true
                        activeVariantsFromPrewarm = false
                        synchronized(prewarmedVariants) { prewarmedVariants.remove(detail.card.id + "|" + episode.id) }
                        PlaybackDiagnostics.recordThrowable("PREWARM_CACHE_START_FAILED; retrying fresh resolve", error)
                        try {
                            resolveAndActivateFresh(token, episode.id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (freshError: Throwable) {
                            if (token == generation.get()) {
                                val staged = freshError as? PlaybackStageException
                                val failure = staged?.cause ?: freshError
                                fail(staged?.stageName ?: "prewarm_refresh_resolve", failure, PlaybackRecoveryPolicy.classify(failure))
                            }
                        }
                    } else {
                        val staged = error as? PlaybackStageException
                        val failure = staged?.cause ?: error
                        fail(staged?.stageName ?: stage, failure, PlaybackRecoveryPolicy.classify(failure))
                    }
                }
            } finally {
                if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
            }
        }
    }

    fun nextEpisode() {
        val detail = activeDetail ?: return
        val next = ((activeEpisodeIndex + 1) until detail.episodes.size)
            .firstOrNull { index -> detail.episodes[index].let { it.playable || !it.playabilityKnown } }
        if (next != null) play(detail, next)
    }
    fun previousEpisode() {
        val detail = activeDetail ?: return
        val previous = (activeEpisodeIndex - 1 downTo 0)
            .firstOrNull { index -> detail.episodes[index].let { it.playable || !it.playabilityKnown } }
        if (previous != null) play(detail, previous)
    }
    fun chooseEpisode(index: Int) {
        val detail = activeDetail ?: return
        if (index in detail.episodes.indices) play(detail, index)
    }
    fun pauseOrResume() { if (player.isPlaying) player.pause() else player.play() }
    fun pause() { player.pause() }
    fun resume() { if (player.currentMediaItem != null) player.play() }

    /** Pause playback and invalidate a resolver job when leaving the feed. */
    fun pauseAndCancelLoading() {
        pausePrewarm(cancelQueue = true)
        cancelHomeFeedBodyPrewarm()
        player.pause()
        if (activeJob?.isActive == true) {
            generation.incrementAndGet()
            activeJobGeneration.incrementAndGet()
            activeJob?.cancel()
            activeJob = null
            update {
                if (it.status == "loading" || it.status == "buffering") it.copy(status = "idle", isPlaying = false) else it
            }
        }
    }

    /** Stop the current feed card without cancelling unrelated catalog HTTP requests. */
    fun stopForFeedSwitch() {
        pausePrewarm(cancelQueue = true)
        cancelHomeFeedBodyPrewarm()
        val shouldCancelCore = activeJob?.isActive == true && resolvePlaybackInFlight.get() > 0
        generation.incrementAndGet()
        preparedTokenForFirstFrame = -1L
        activeJobGeneration.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        player.playWhenReady = false
        runCatching { player.stop() }
        runCatching { player.clearVideoSurface() }
        attachedTextureView = null
        runCatching { player.clearMediaItems() }
        activeProtectedScopeKey = null
        variants = emptyList()
        pendingStartPositionMs = 0L
        activeDetail = null
        update {
            it.copy(status = "idle", message = "", workId = "", episodeId = "", isPlaying = false,
                positionMs = 0L, durationMs = 0L, firstFrameMs = 0L, availableVariants = emptyList(), failureLayer = null)
        }
        scheduleCoreCancellation(cancelCoreHttp = shouldCancelCore)
    }

    /** Cancel the active resolver, but only abort shared Core HTTP while resolvePlayback is in flight. */
    fun cancelCurrent() {
        pausePrewarm(cancelQueue = true)
        cancelHomeFeedBodyPrewarm()
        val shouldCancelCore = activeJob?.isActive == true && resolvePlaybackInFlight.get() > 0
        generation.incrementAndGet()
        preparedTokenForFirstFrame = -1L
        activeJobGeneration.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        player.playWhenReady = false
        runCatching { player.stop() }
        runCatching { player.clearVideoSurface() }
        attachedTextureView = null
        runCatching { player.clearMediaItems() }
        activeProtectedScopeKey = null
        variants = emptyList()
        pendingStartPositionMs = 0L
        activeDetail = null
        update {
            it.copy(status = "idle", message = "", workId = "", episodeId = "", isPlaying = false, positionMs = 0L,
                availableVariants = emptyList(), failureLayer = null)
        }
        scheduleCoreCancellation(cancelCoreHttp = shouldCancelCore)
    }

    suspend fun cancelCurrentAndAwait() {
        cancelCurrent()
        cancellationJob?.join()
    }

    private fun scheduleCoreCancellation(cancelCoreHttp: Boolean): Job {
        val previous = cancellationJob
        return coreControlScope.launch {
            if (previous?.isActive == true) runCatching { previous.join() }
            if (cancelCoreHttp) runCatching { core.cancel() }
            runCatching {
                proxyMutex.withLock {
                    runCatching { core.stopMediaProxy() }
                }
            }
        }.also { cancellationJob = it }
    }

    fun seekTo(positionMs: Long) {
        val snapshot = mutableState.value
        val duration = player.duration.takeIf {
            it > 0L && it != androidx.media3.common.C.TIME_UNSET
        } ?: snapshot.durationMs.takeIf { it > 0L }
        val requested = positionMs.coerceAtLeast(0L)
        val target = if (duration != null) requested.coerceAtMost(duration) else requested
        player.seekTo(target)
        update { it.copy(positionMs = target) }
    }

    fun setSleepTimer(timer: SleepTimer) {
        sleepJob?.cancel()
        sleepJob = null
        val safeTimer = when (timer) {
            is SleepTimer.Minutes -> SleepTimer.Minutes(timer.minutes.coerceIn(1, 24 * 60))
            else -> timer
        }
        val deadline = (safeTimer as? SleepTimer.Minutes)?.let {
            System.currentTimeMillis() + it.minutes * 60_000L
        } ?: 0L
        update { it.copy(sleepTimer = safeTimer, sleepAtEpochMs = deadline) }
        if (safeTimer is SleepTimer.Minutes) {
            sleepJob = scope.launch {
                delay((deadline - System.currentTimeMillis()).coerceAtLeast(0L))
                player.pause()
                setSleepTimer(SleepTimer.Off)
            }
        }
    }

    fun setSpeed(requested: Float) {
        val finite = requested.takeIf { it.isFinite() } ?: 1.0f
        val speed = (kotlin.math.round(finite.coerceIn(0.5f, 5.0f) * 100f) / 100f).coerceIn(0.5f, 5.0f)
        player.setPlaybackSpeed(speed)
        update { it.copy(speed = speed) }
    }

    fun setHostMode(mode: PlaybackHostMode) {
        hostMode = mode
        if (mode == PlaybackHostMode.FORMAL_PLAYER) {
            cancelHomeFeedBodyPrewarm()
            mediaDiskCache.clearFeedWindow()
        }
    }

    fun setFeedWindow(workIds: Set<String>, unlimitedBack: Boolean) {
        if (hostMode == PlaybackHostMode.HOME_FEED) mediaDiskCache.setFeedWindow(workIds, unlimitedBack)
    }

    fun setColdStartStarterLoader(loader: ((String, String, Int) -> Pair<String, File>?)?) {
        coldStartStarterLoader = loader
    }

    fun exportColdStartStarter(
        workId: String,
        episodeId: String,
        episodeIndex: Int,
        maxBytes: Long,
        destination: File,
    ): String? {
        if (labConfig.homeColdStartCacheModeId != "metadata_and_clear_starter" || maxBytes <= 0L) return null
        val candidates = if (activeDetail?.card?.id == workId &&
            activeDetail?.episodes?.getOrNull(activeEpisodeIndex)?.id == episodeId
        ) {
            variants
        } else {
            synchronized(prewarmedVariants) { prewarmedVariants[workId + "|" + episodeId]?.second.orEmpty() }
        }
        val candidate = candidates.firstOrNull { isSafeClearHttpsVariant(it) && it.headers.isEmpty() } ?: return null
        val scopeKey = "$workId#$episodeIndex|${candidate.title}"
        val written = mediaDiskCache.writeCachedPlainHttpsPrefix(candidate.url, scopeKey, maxBytes, destination)
        return candidate.title.takeIf { written > 0L }
    }

    fun hydrateActiveDetail(detail: WorkDetail) {
        if (activeDetail?.card?.hardKey != detail.card.hardKey) return
        val currentEpisodeId = mutableState.value.episodeId
        val hydratedIndex = detail.episodes.indexOfFirst { it.id == currentEpisodeId }
            .takeIf { it >= 0 } ?: activeEpisodeIndex
        activeDetail = detail
        activeEpisodeIndex = hydratedIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
        mediaDiskCache.setActiveEpisode(detail.card.id, activeEpisodeIndex, labConfig.backCacheEpisodes)
        val episode = detail.episodes.getOrNull(activeEpisodeIndex)
        update {
            it.copy(
                workTitle = detail.card.title,
                episodeIndex = activeEpisodeIndex,
                episodeTitle = episode?.title ?: it.episodeTitle,
                durationMs = episode?.durationMs?.takeIf { duration -> duration > 0L } ?: it.durationMs,
            )
        }
    }

    fun configurePlaybackLab(config: PlaybackLabConfig) {
        labConfig = config.normalized()
        mediaDiskCache.configure(labConfig)
        mediaDiskCache.setActiveEpisode(activeDetail?.card?.id.orEmpty(), activeEpisodeIndex, labConfig.backCacheEpisodes)
        update { it.copy(transitionStatus = transitionStatus(labConfig, variants.getOrNull(activeVariantIndex)?.protected == true)) }
        if (!labConfig.prewarmEnabled) {
            pausePrewarm()
            update { it.copy(prewarmStatus = "自动预热已关闭", prewarmEpisodes = emptyList()) }
        } else if (player.isPlaying) {
            schedulePrewarm()
        }
    }

    fun hasPrewarmedVariants(workId: String, episodeId: String): Boolean {
        if (workId.isBlank() || episodeId.isBlank()) return false
        val key = "$workId|$episodeId"
        return synchronized(prewarmedVariants) {
            prewarmedVariants[key]
                ?.takeIf { SystemClock.elapsedRealtime() - it.first in 0L..(4 * 60 * 1000L) }
                ?.second?.isNotEmpty() == true
        }
    }

    fun setHomeFeedPrewarmTargets(targets: List<HomeFeedPrewarmTarget>) {
        homeFeedPrewarmTargets = targets
        if (targets.isEmpty()) cancelHomeFeedBodyPrewarm()
        else maybeTriggerHomeFeedBodyPrewarm()
    }

    fun playbackLabStats(): PlaybackLabStats {
        val entries = synchronized(prewarmedVariants) { prewarmedVariants.size }
        val estimated = synchronized(prewarmedVariants) {
            prewarmedVariants.values.sumOf { entry ->
                entry.second.sumOf { variant -> variant.url.length.toLong() * 2L }
            }
        }
        return mediaDiskCache.snapshot(entries, estimated)
    }

    fun clearPrewarmCache() {
        pausePrewarm()
        synchronized(prewarmedVariants) { prewarmedVariants.clear() }
        update { it.copy(prewarmStatus = "已清除资源预热缓存", prewarmEpisodes = emptyList()) }
    }

    fun clearMediaDiskCache() {
        scope.launch(Dispatchers.IO) { mediaDiskCache.clear() }
    }

    fun clearMediaRamCache() {
        mediaDiskCache.clearRam()
    }

    fun setPreferredVariantTitle(title: String) {
        preferredVariantTitle = title.trim()
        qualityPreferences.edit().putString("preferred_variant_title", preferredVariantTitle).apply()
    }

    private fun preferredVariantIndex(items: List<PlaybackVariant>): Int {
        val preferred = preferredVariantTitle.trim()
        return if (preferred.isBlank()) 0 else items.indexOfFirst { it.title.equals(preferred, ignoreCase = true) }
            .takeIf { it >= 0 } ?: 0
    }

    private fun transitionStatus(config: PlaybackLabConfig, protected: Boolean): String =
        when (config.transitionModeId) {
            EpisodeTransitionMode.QUEUE.id -> if (protected) {
                "CENC 单代理安全回退：资源预热后经典切集"
            } else {
                "队列预排待就绪"
            }
            EpisodeTransitionMode.DUAL_RELAY.id -> if (protected) {
                "方案 B 双核未启用：CENC 单代理安全回退"
            } else {
                "方案 B 双核未启用：按单核队列预排回退"
            }
            else -> "经典切集"
        }

    private fun isSafeClearHttpsVariant(variant: PlaybackVariant): Boolean {
        if (variant.protected || !variant.url.startsWith("https://", ignoreCase = true)) return false
        val privateHeaders = setOf("authorization", "cookie", "proxy-authorization", "x-bxg-capability", "x-api-key")
        return variant.headers.keys.none { it.lowercase() in privateHeaders }
    }

    private fun createQueuedMediaSource(
        detail: WorkDetail,
        episodeIndex: Int,
        variant: PlaybackVariant,
    ): androidx.media3.exoplayer.source.MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setAllowCrossProtocolRedirects(false)
            .setDefaultRequestProperties(variant.headers)
            .setTransferListener(LivePlaybackMetrics)
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
        val scopeKey = "${detail.card.id}#${episodeIndex}|${variant.title}"
        val dataFactory = mediaDiskCache.wrap(upstreamFactory, variant.url, false, variant.headers, scopeKey)
        val item = MediaItem.Builder().setMediaId("bxg-queued:" + episodeIndex).setUri(variant.url).build()
        return DefaultMediaSourceFactory(dataFactory).createMediaSource(item)
    }

    private suspend fun prefetchClearMediaBody(
        variant: PlaybackVariant,
        detail: WorkDetail,
        episodeIndex: Int,
        config: PlaybackLabConfig,
    ): Long {
        if (!isSafeClearHttpsVariant(variant)) return 0L
        return withContext(Dispatchers.IO) {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(5_000)
                .setReadTimeoutMs(5_000)
                .setAllowCrossProtocolRedirects(false)
                .setDefaultRequestProperties(variant.headers)
            val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)
            val scopeKey = "${detail.card.id}#${episodeIndex}|${variant.title}"
            val factory = mediaDiskCache.wrap(upstreamFactory, variant.url, false, variant.headers, scopeKey)
            val source = factory.createDataSource()
            try {
                val length = source.open(DataSpec.Builder().setUri(Uri.parse(variant.url)).build())
                val maxBytes = if (config.prefetchLimitMiB > 0) {
                    config.prefetchLimitMiB.toLong() * 1024L * 1024L
                } else {
                    (length.takeIf { it > 0L } ?: (1024L * 1024L * 1024L))
                        .coerceAtMost(1024L * 1024L * 1024L)
                }
                var total = 0L
                val buffer = ByteArray(64 * 1024)
                while (total < maxBytes) {
                    currentCoroutineContext().ensureActive()
                    val count = source.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes - total).toInt())
                    if (count == androidx.media3.common.C.RESULT_END_OF_INPUT) break
                    if (count > 0) total += count.toLong()
                }
                total
            } finally {
                runCatching { source.close() }
            }
        }
    }

    private fun maybeQueuePreparedEpisode(
        detail: WorkDetail,
        episodeIndex: Int,
        parsed: List<PlaybackVariant>,
        token: Long,
        config: PlaybackLabConfig,
    ) {
        if (config.transitionModeId == EpisodeTransitionMode.CLASSIC.id) return
        if (episodeIndex != activeEpisodeIndex + 1 || queuedEpisodeIndex != null) return
        if (transitionQueueJob?.isActive == true) return
        val variant = parsed.firstOrNull { it.title.equals(preferredVariantTitle, ignoreCase = true) && isSafeClearHttpsVariant(it) }
            ?: parsed.firstOrNull(::isSafeClearHttpsVariant)
        if (variant == null) {
            if (parsed.any { it.protected }) {
                update { it.copy(transitionStatus = transitionStatus(config, true)) }
            } else {
                update { it.copy(transitionStatus = "没有安全的 HTTPS 直连档位，使用经典切集") }
            }
            return
        }

        transitionQueueJob = scope.launch {
            val leadMs = config.queueLeadSeconds.coerceIn(0, 120) * 1_000L
            if (leadMs > 0L) {
                while (true) {
                    if (token != generation.get() || !player.isPlaying || activeDetail?.card?.id != detail.card.id ||
                        activeEpisodeIndex + 1 != episodeIndex || foregroundResolveWaiters.get() > 0) return@launch
                    val duration = player.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET }
                    if (duration == null || duration - player.currentPosition <= leadMs) break
                    delay(250L)
                }
            }
            if (token != generation.get() || !player.isPlaying || activeDetail?.card?.id != detail.card.id ||
                activeEpisodeIndex + 1 != episodeIndex || foregroundResolveWaiters.get() > 0 ||
                player.mediaItemCount != 1 || queuedEpisodeIndex != null) return@launch

            val source = createQueuedMediaSource(detail, episodeIndex, variant)
            if (token != generation.get() || !player.isPlaying || activeEpisodeIndex + 1 != episodeIndex ||
                player.mediaItemCount != 1 || queuedEpisodeIndex != null) return@launch
            val selectedIndex = parsed.indexOf(variant).takeIf { it >= 0 } ?: 0
            queuedEpisodeIndex = episodeIndex
            queuedVariants = parsed
            queuedVariantIndex = selectedIndex
            player.addMediaSource(source)
            val modeText = if (config.transitionModeId == EpisodeTransitionMode.DUAL_RELAY.id) {
                "方案 B 双核未启用：已用单核队列预排第 ${episodeIndex + 1} 集"
            } else {
                "队列预排已就绪：第 ${episodeIndex + 1} 集"
            }
            update { it.copy(transitionStatus = modeText, prewarmStatus = modeText) }
            PlaybackDiagnostics.record("PLAYBACK_QUEUE_READY episodeIndex=" + episodeIndex + "; mode=" + config.transitionModeId)
        }
    }


    private fun cancelTransitionQueue() {
        transitionQueueJob?.cancel()
        transitionQueueJob = null
    }

    private fun pausePrewarm(cancelQueue: Boolean = false) {
        prewarmJob?.cancel()
        prewarmJob = null
        if (cancelQueue) cancelTransitionQueue()
    }

    private fun schedulePrewarm() {
        pausePrewarm()
        val config = labConfig.normalized()
        if (!config.prewarmEnabled || !player.isPlaying) return
        val detail = activeDetail ?: return
        val baseEpisodeIndex = activeEpisodeIndex
        val token = generation.get()
        prewarmJob = scope.launch {
            update { it.copy(prewarmStatus = "等待预热延时", prewarmEpisodes = emptyList()) }
            delay(config.delaySeconds.coerceIn(0, 60) * 1_000L)
            val totalDepth = config.resourceDepth.coerceIn(1, 20) + if (config.mediaPrefetchEnabled) config.mediaPrefetchDepth.coerceIn(0, 50) else 0
            val lastIndex = minOf(detail.episodes.lastIndex, baseEpisodeIndex + totalDepth)
            if (lastIndex <= baseEpisodeIndex) {
                val status = if (config.transitionModeId != EpisodeTransitionMode.CLASSIC.id && config.queueCrossSeason) {
                    "本季已到末集：跨季仍由现有逻辑接管"
                } else "后续没有可预热剧集"
                update { it.copy(prewarmStatus = status, prewarmEpisodes = emptyList(), transitionStatus = status) }
                return@launch
            }
            val prepared = mutableListOf<Int>()
            for (index in (baseEpisodeIndex + 1)..lastIndex) {
                if (token != generation.get() || !player.isPlaying || activeDetail?.card?.id != detail.card.id) break
                if (foregroundResolveWaiters.get() > 0) break
                val episode = detail.episodes.getOrNull(index) ?: continue
                val key = detail.card.id + "|" + episode.id
                val cached = synchronized(prewarmedVariants) {
                    prewarmedVariants[key]?.takeIf { SystemClock.elapsedRealtime() - it.first in 0L..(4 * 60 * 1000L) }
                }
                var available: List<PlaybackVariant>? = cached?.second?.takeIf { it.isNotEmpty() }
                if (available == null) {
                    update { it.copy(prewarmStatus = "正在准备第 " + (index + 1) + " 集的播放资源", prewarmEpisodes = prepared.toList()) }
                    try {
                        val options = JSONObject().put("quality", "1080p")
                            .put("capabilities", DecoderCapabilities.jsonCapabilities())
                        val raw = resolvePlaybackJson(episode.id, options.toString(), foreground = false)
                        if (token != generation.get()) break
                        val parsed = parseVariants(raw)
                        if (parsed.isEmpty()) {
                            PlaybackDiagnostics.record("PREWARM_EMPTY episodeIndex=" + index)
                            continue
                        }
                        synchronized(prewarmedVariants) {
                            prewarmedVariants[key] = SystemClock.elapsedRealtime() to parsed
                        }
                        available = parsed
                        PlaybackDiagnostics.record("PREWARM_DONE episodeIndex=" + index + "; variants=" + parsed.size)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        PlaybackDiagnostics.recordThrowable("PREWARM_FAILED episodeIndex=" + index, error)
                        update { it.copy(prewarmStatus = "资源预热失败：" + (error.message ?: error.javaClass.simpleName), prewarmEpisodes = prepared.toList()) }
                        continue
                    }
                }
                val resolvedVariants = available ?: continue
                if (index !in prepared) prepared += index
                update { it.copy(prewarmStatus = "已准备 " + prepared.size + " 集播放资源", prewarmEpisodes = prepared.toList()) }

                if (config.mediaPrefetchEnabled && config.mediaPrefetchDepth > 0 &&
                    index <= baseEpisodeIndex + config.mediaPrefetchDepth) {
                    val clearVariant = resolvedVariants.firstOrNull(::isSafeClearHttpsVariant)
                    if (clearVariant != null && token == generation.get()) {
                        update { it.copy(prewarmStatus = "正在预取第 " + (index + 1) + " 集媒体正文", prewarmEpisodes = prepared.toList()) }
                        runCatching { prefetchClearMediaBody(clearVariant, detail, index, config) }
                            .onSuccess { count ->
                                mediaDiskCache.notePrefetchedBytes(count)
                                update {
                                    it.copy(prewarmStatus = "正文预取完成：第 " + (index + 1) + " 集 · " + count + " B",
                                        prewarmEpisodes = prepared.toList())
                                }
                            }
                            .onFailure { error ->
                                if (error is CancellationException) throw error
                                PlaybackDiagnostics.recordThrowable("MEDIA_BODY_PREFETCH_FAILED episodeIndex=" + index, error)
                            }
                    }
                }
                if (token == generation.get()) {
                    maybeQueuePreparedEpisode(detail, index, resolvedVariants, token, config)
                }
            }
            if (token == generation.get()) {
                update { it.copy(prewarmStatus = if (prepared.isEmpty()) "预热结束：未取得可复用资源" else "预热完成：" + prepared.size + " 集", prewarmEpisodes = prepared.toList()) }
            }
        }
    }

    /**
     * Resolve one home-feed card's first episode before it becomes visible.
     * It populates the same short-lived cache consumed by play(), avoiding a
     * second Core resolver request when the user settles on that card.
     * Only stream metadata is prepared here; the video body is not downloaded.
     */
    suspend fun prewarmFeedEpisode(
        detail: WorkDetail,
        episodeIndex: Int,
        prewarmBody: Boolean = false,
    ): Boolean {
        val episode = detail.episodes.getOrNull(episodeIndex) ?: return false
        if (detail.card.id.isBlank() || episode.id.isBlank() || detail.episodes.isEmpty()) return false
        if (foregroundResolveWaiters.get() > 0) return false
        val key = detail.card.id + "|" + episode.id
        val cached = synchronized(prewarmedVariants) {
            prewarmedVariants[key]
                ?.takeIf { SystemClock.elapsedRealtime() - it.first in 0L..(4 * 60 * 1000L) }
                ?.second
        }
        if (!cached.isNullOrEmpty()) {
            if (prewarmBody || hostMode == PlaybackHostMode.HOME_FEED) maybeTriggerHomeFeedBodyPrewarm()
            return true
        }
        return try {
            val options = JSONObject().put("quality", "1080p")
                .put("capabilities", DecoderCapabilities.jsonCapabilities())
            val raw = resolvePlaybackJson(episode.id, options.toString(), foreground = false)
            val parsed = parseVariants(raw)
            if (parsed.isEmpty()) {
                PlaybackDiagnostics.record("FEED_PREWARM_EMPTY; workId=" + detail.card.id + "; episodeId=" + episode.id)
                false
            } else {
                synchronized(prewarmedVariants) {
                    prewarmedVariants[key] = SystemClock.elapsedRealtime() to parsed
                }
                PlaybackDiagnostics.record("FEED_PREWARM_DONE; workId=" + detail.card.id +
                    "; episodeId=" + episode.id + "; variants=" + parsed.size)
                if (prewarmBody || hostMode == PlaybackHostMode.HOME_FEED) maybeTriggerHomeFeedBodyPrewarm()
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PlaybackDiagnostics.recordThrowable("FEED_PREWARM_FAILED workId=" + detail.card.id, error)
            false
        }
    }

    private fun cancelHomeFeedBodyPrewarm() {
        homeFeedBodyPrewarmRetryRequested = false
        homeFeedBodyPrewarmJob?.cancel()
        homeFeedBodyPrewarmJob = null
    }

    private fun canBorrowProtectedProxyForHomeFeed(): Boolean {
        if (activePlaybackProxy || foregroundResolveWaiters.get() > 0) return false
        val currentScope = activeProtectedScopeKey ?: return true
        return mediaDiskCache.isProtectedResourceFullyCached(currentScope)
    }

    private fun maybeTriggerHomeFeedBodyPrewarm() {
        val config = labConfig.normalized()
        if (hostMode != PlaybackHostMode.HOME_FEED || !config.homeFeedPrewarmEnabled ||
            !config.ramCacheEnabled || config.homeFeedTransitionModeId != "instant_ram" ||
            config.homeFeedBodyDepth <= 0
        ) return
        if (activeJob?.isActive == true || foregroundResolveWaiters.get() > 0) return
        if (mutableState.value.firstFrameMs <= 0L && mutableState.value.status != "failed") return
        if (homeFeedBodyPrewarmJob?.isActive == true) {
            homeFeedBodyPrewarmRetryRequested = true
            return
        }
        val targets = homeFeedPrewarmTargets.take(config.homeFeedBodyDepth)
        if (targets.isEmpty()) return

        val startToken = generation.get()
        homeFeedBodyPrewarmJob = scope.launch {
            try {
                val maxBytes = config.homeFeedBodyCapMiB.toLong() * 1024L * 1024L
                for (target in targets) {
                    if (startToken != generation.get() || hostMode != PlaybackHostMode.HOME_FEED ||
                        activeJob?.isActive == true || foregroundResolveWaiters.get() > 0
                    ) break
                    val episode = target.detail.episodes.getOrNull(target.episodeIndex) ?: continue
                    val key = target.detail.card.id + "|" + episode.id
                    val choices = synchronized(prewarmedVariants) {
                        prewarmedVariants[key]
                            ?.takeIf { SystemClock.elapsedRealtime() - it.first in 0L..(4 * 60 * 1000L) }
                            ?.second
                    } ?: continue
                    val chosen = choices.getOrNull(preferredVariantIndex(choices)) ?: choices.firstOrNull() ?: continue
                    val scopeKey = "${target.detail.card.id}#${target.episodeIndex}|${chosen.title}"
                    if (!chosen.protected) {
                        if (!isSafeClearHttpsVariant(chosen)) continue
                        if (mediaDiskCache.hasClearStartBytes(chosen.url, scopeKey)) continue
                        val startedAt = SystemClock.elapsedRealtime()
                        val bytes = mediaDiskCache.prefetchRamPrefix(
                            chosen.url, scopeKey, maxBytes, protected = false, headers = chosen.headers,
                        )
                        if (bytes > 0L) {
                            PlaybackDiagnostics.record(
                                "HOME_FEED_BODY_WARM_CLEAR workId=" + target.detail.card.id +
                                    "; bytes=" + bytes +
                                    "; elapsedMs=" + (SystemClock.elapsedRealtime() - startedAt)
                            )
                        }
                    } else {
                        if (mediaDiskCache.hasProtectedStartBytes(scopeKey)) continue
                        if (!canBorrowProtectedProxyForHomeFeed() || !proxyMutex.tryLock()) continue
                        var proxyStartAttempted = false
                        try {
                            if (startToken != generation.get() || hostMode != PlaybackHostMode.HOME_FEED ||
                                activeJob?.isActive == true || foregroundResolveWaiters.get() > 0 ||
                                !canBorrowProtectedProxyForHomeFeed()
                            ) continue
                            val startedAt = SystemClock.elapsedRealtime()
                            // Mark before the blocking Core call: cancellation may discard its return value,
                            // but the finally block must still stop any proxy the native call started.
                            proxyStartAttempted = true
                            val raw = withContext(Dispatchers.IO) { core.startMediaProxy(chosen.url) }
                            val root = JSONObject(raw)
                            val payload = root.optJSONObject("data") ?: root
                            if ((root.has("success") && !root.optBoolean("success", true)) ||
                                (root.has("ok") && !root.optBoolean("ok", true))
                            ) continue
                            val proxyUrl = firstString(payload, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl")
                                .ifBlank { firstString(root, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl") }
                            val proxyHost = runCatching { Uri.parse(proxyUrl).host?.lowercase(Locale.ROOT) }.getOrNull()
                            if (!proxyUrl.startsWith("http://", ignoreCase = true) ||
                                proxyHost !in setOf("127.0.0.1", "localhost", "::1", "[::1]")
                            ) continue
                            val headerObject = payload.optJSONObject("headers") ?: root.optJSONObject("headers") ?: JSONObject()
                            val headers = LinkedHashMap<String, String>()
                            val names = headerObject.keys()
                            while (names.hasNext()) {
                                val name = names.next()
                                if (!headerObject.isNull(name)) {
                                    headerObject.optString(name).takeIf { it.isNotBlank() && it != "null" }?.let { headers[name] = it }
                                }
                            }
                            activePlaybackProxy = true
                            activePlaybackProxyOwner = Any()
                            val bytes = mediaDiskCache.prefetchRamPrefix(
                                proxyUrl, scopeKey, maxBytes, protected = true, headers = headers,
                            )
                            if (bytes > 0L) {
                                PlaybackDiagnostics.record(
                                    "HOME_FEED_BODY_WARM_CENC workId=" + target.detail.card.id +
                                        "; bytes=" + bytes +
                                        "; elapsedMs=" + (SystemClock.elapsedRealtime() - startedAt)
                                )
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            PlaybackDiagnostics.recordThrowable("HOME_FEED_BODY_WARM_CENC_FAILED workId=" + target.detail.card.id, error)
                        } finally {
                            try {
                                if (proxyStartAttempted) {
                                    withContext(NonCancellable + Dispatchers.IO) { runCatching { core.stopMediaProxy() } }
                                }
                            } finally {
                                activePlaybackProxy = false
                                activePlaybackProxyOwner = null
                                proxyMutex.unlock()
                            }
                        }
                    }
                }
            } finally {
                val thisJob = currentCoroutineContext()[Job]
                if (homeFeedBodyPrewarmJob === thisJob) {
                    homeFeedBodyPrewarmJob = null
                    val retry = homeFeedBodyPrewarmRetryRequested
                    homeFeedBodyPrewarmRetryRequested = false
                    if (retry) scope.launch { maybeTriggerHomeFeedBodyPrewarm() }
                }
            }
        }
    }

    fun setAutoPlayNext(enabled: Boolean) {
        autoPlayNextEnabled = enabled
        update { it.copy(autoPlayNext = enabled) }
    }

    fun selectVariant(index: Int) {
        if (index !in variants.indices) return
        setPreferredVariantTitle(variants[index].title)
        decoderFallbackOriginIndex = index
        transitionQueueJob?.cancel()
        transitionQueueJob = null
        queuedEpisodeIndex = null
        queuedVariants = emptyList()
        decoderFallbacks = 0
        networkRetries = 0
        val token = generation.incrementAndGet()
        val previous = activeJob
        val needsCoreCancellation = previous?.isActive == true && resolvePlaybackInFlight.get() > 0
        previous?.cancel()
        val cancellation = if (needsCoreCancellation) scheduleCoreCancellation(cancelCoreHttp = true) else cancellationJob
        val taskEpoch = activeJobGeneration.incrementAndGet()
        activeJob = scope.launch {
            try {
                cancellation?.join()
                if (token == generation.get()) activateVariantLocked(token, index)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (token == generation.get()) fail(error, PlaybackRecoveryPolicy.classify(error))
            } finally {
                if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
            }
        }
    }


    /**
     * Full current player/track state appended to the exported diagnostic bundle.
     * Media3 Player is application-main-thread confined; callers must capture this
     * snapshot on Dispatchers.Main before handing the resulting String to IO export.
     */
    fun diagnosticsSnapshot(): String = buildString {
        val current = mutableState.value
        appendLine("PlaybackSnapshot=" + current)
        appendLine("Player.playbackState=" + player.playbackState)
        appendLine("Player.playWhenReady=" + player.playWhenReady)
        appendLine("Player.isPlaying=" + player.isPlaying)
        appendLine("Player.currentPositionMs=" + player.currentPosition)
        appendLine("Player.bufferedPositionMs=" + player.bufferedPosition)
        appendLine("Player.durationMs=" + player.duration)
        appendLine("Player.currentMediaId=" + (player.currentMediaItem?.mediaId ?: ""))
        appendLine("Player.currentUri=" + (player.currentMediaItem?.localConfiguration?.uri?.toString() ?: ""))
        appendLine("Player.playbackParameters=" + player.playbackParameters)
        appendLine("Player.videoSize=" + current.videoWidth + "x" + current.videoHeight)
        appendLine("Player.decoder=" + current.decoderName + "; firstFrameMs=" + current.firstFrameMs)
        appendLine("Recovery.decoderFallbacks=" + decoderFallbacks + "; networkRetries=" + networkRetries)
        appendLine("ActiveEpisodeIndex=" + activeEpisodeIndex)
        appendLine("Variants_BEGIN")
        variants.forEachIndexed { index, variant ->
            appendLine("Variant[$index] title=" + variant.title + "; width=" + variant.width +
                "; height=" + variant.height + "; protected=" + variant.protected +
                "; url=" + variant.url + "; headerNames=" + variant.headers.keys.joinToString(",") +
                "; alternateUrlCount=" + variant.alternateUrls.size)
        }
        appendLine("Variants_END")
        appendLine("Tracks_BEGIN")
        player.currentTracks.groups.forEachIndexed { groupIndex, group ->
            appendLine("Group[$groupIndex] type=" + group.type + "; selected=" + group.isSelected +
                "; supported=" + group.isSupported + "; adaptive=" + group.isAdaptiveSupported +
                "; length=" + group.length)
            for (trackIndex in 0 until group.length) {
                val format = group.getTrackFormat(trackIndex)
                appendLine("Track[$groupIndex:$trackIndex] selected=" + group.isTrackSelected(trackIndex) +
                    "; supported=" + group.isTrackSupported(trackIndex) +
                    "; id=" + (format.id ?: "") + "; mime=" + (format.sampleMimeType ?: "") +
                    "; codecs=" + (format.codecs ?: "") + "; size=" + format.width + "x" + format.height +
                    "; frameRate=" + format.frameRate + "; bitrate=" + format.bitrate +
                    "; language=" + (format.language ?: ""))
            }
        }
        appendLine("Tracks_END")
    }

    /** Called when a PlayerView outside the feed takes over the same ExoPlayer. */
    fun onExternalSurfaceAttached() {
        attachedTextureView = null
        attachedSurfaceView = null
    }

    fun attach(view: TextureView) {
        if (attachedTextureView === view) return
        attachedSurfaceView = null
        player.setVideoTextureView(view)
        attachedTextureView = view
        PlaybackDiagnostics.record(
            "FEED_SURFACE_ATTACH kind=TextureView; available=" + view.isAvailable +
                "; size=" + view.width + "x" + view.height
        )
    }

    fun detach(view: TextureView) {
        if (attachedTextureView !== view) return
        attachedTextureView = null
        player.clearVideoTextureView(view)
        PlaybackDiagnostics.record("FEED_SURFACE_DETACH kind=TextureView")
    }

    fun attach(view: SurfaceView) {
        if (attachedSurfaceView === view) return
        attachedTextureView = null
        attachedSurfaceView = view
        player.setVideoSurfaceView(view)
    }

    fun detach(view: SurfaceView) {
        if (attachedSurfaceView !== view) return
        attachedSurfaceView = null
        player.clearVideoSurfaceView(view)
    }

    fun release() {
        generation.incrementAndGet()
        activeJobGeneration.incrementAndGet()
        activeJob?.cancel()
        sleepJob?.cancel()
        pausePrewarm(cancelQueue = true)
        cancelHomeFeedBodyPrewarm()
        runCatching { player.stop() }
        player.release()
        scope.cancel()
        coreControlScope.launch {
            runCatching { mediaDiskCache.release() }
            runCatching { core.cancel() }
            runCatching { proxyMutex.withLock { core.stopMediaProxy() } }
            coreControlScope.cancel()
        }
    }

    private suspend fun resolvePlaybackJson(
        episodeId: String,
        optionsJson: String,
        foreground: Boolean = true,
    ): String {
        if (foreground) foregroundResolveWaiters.incrementAndGet()
        try {
            if (!foreground && foregroundResolveWaiters.get() > 0) {
                throw CancellationException("background resolution yielded to foreground playback")
            }
            return resolvePlaybackMutex.withLock {
                if (!foreground && foregroundResolveWaiters.get() > 0) {
                    throw CancellationException("background resolution yielded to foreground playback")
                }
                resolvePlaybackInFlight.incrementAndGet()
                try {
                    withContext(Dispatchers.IO) { core.resolvePlayback(episodeId, optionsJson) }
                } finally {
                    resolvePlaybackInFlight.decrementAndGet()
                }
            }
        } finally {
            if (foreground) foregroundResolveWaiters.decrementAndGet()
        }
    }

    private suspend fun resolveAndActivateFresh(token: Long, episodeId: String) {
        if (token != generation.get()) return
        val options = JSONObject().put("quality", "1080p")
            .put("capabilities", DecoderCapabilities.jsonCapabilities())
        val raw = resolvePlaybackJson(episodeId, options.toString(), foreground = true)
        if (token != generation.get()) return
        val fresh = parseVariants(raw)
        if (fresh.isEmpty()) throw IllegalStateException("Core returned no playable variants after prewarm retry")
        variants = fresh
        activeVariantIndex = preferredVariantIndex(fresh)
        decoderFallbackOriginIndex = activeVariantIndex
        decoderFallbacks = 0
        networkRetries = 0
        activeVariantsFromPrewarm = false
        PlaybackDiagnostics.record("PREWARM_CACHE_FRESH_RESOLVE_OK; episodeId=" + episodeId + "; variants=" + fresh.size)
        activateVariantLocked(token, activeVariantIndex)
    }


    private fun lockProxyMutexBlocking() {
        var waitedMs = 0
        while (!proxyMutex.tryLock()) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Interrupted while waiting for the Core media proxy")
            }
            if (waitedMs >= 15_000) throw IOException("Timed out waiting for the Core media proxy")
            try {
                Thread.sleep(25L)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                val error = InterruptedIOException("Interrupted while waiting for the Core media proxy")
                error.initCause(interrupted)
                throw error
            }
            waitedMs += 25
        }
    }

    private fun startDeferredProtectedProxy(sourceUrl: String, expectedGeneration: Long): PreparedSource {
        if (expectedGeneration != generation.get()) {
            throw InterruptedIOException("Playback generation superseded before proxy start")
        }
        lockProxyMutexBlocking()
        try {
            if (expectedGeneration != generation.get()) {
                throw InterruptedIOException("Playback generation superseded before proxy start")
            }
            runCatching { core.stopMediaProxy() }
            activePlaybackProxy = false
            activePlaybackProxyOwner = null
            val raw = core.startMediaProxy(sourceUrl)
            val root = JSONObject(raw)
            val payload = root.optJSONObject("data") ?: root
            if ((root.has("success") && !root.optBoolean("success", true)) ||
                (root.has("ok") && !root.optBoolean("ok", true))
            ) {
                throw IOException("Core media proxy rejected the protected source")
            }
            val proxyUrl = firstString(payload, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl")
                .ifBlank { firstString(root, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl") }
            val proxyUri = Uri.parse(proxyUrl)
            val proxyHost = proxyUri.host?.lowercase(Locale.ROOT)
            if (proxyUri.scheme != "http" || proxyHost !in setOf("127.0.0.1", "localhost", "::1", "[::1]")) {
                throw IOException("Core protected proxy did not return a loopback HTTP URL")
            }
            val headerObject = payload.optJSONObject("headers") ?: root.optJSONObject("headers") ?: JSONObject()
            val headers = LinkedHashMap<String, String>()
            val keys = headerObject.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!headerObject.isNull(key)) {
                    headerObject.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { headers[key] = it }
                }
            }
            activePlaybackProxy = true
            val proxyOwner = Any()
            activePlaybackProxyOwner = proxyOwner
            PlaybackDiagnostics.record("CENC_PROXY_LAZY_STARTED; headerCount=" + headers.size)
            return PreparedSource(proxyUrl, headers, proxyOwnerToken = proxyOwner)
        } catch (error: Exception) {
            runCatching { core.stopMediaProxy() }
            activePlaybackProxy = false
            activePlaybackProxyOwner = null
            if (error is IOException) throw error
            throw IOException("Core protected proxy start failed", error)
        } finally {
            proxyMutex.unlock()
        }
    }

    private fun stopDeferredProtectedProxy(
        expectedOwner: Any,
        expectedGeneration: Long = -1L,
        notifyFeedPrewarm: Boolean = false,
        protectedScopeKey: String? = null,
    ) {
        var released = false
        try {
            lockProxyMutexBlocking()
            try {
                // A newer foreground/queued playback may have replaced this proxy while an
                // old Range DataSource was closing. Never let the stale owner stop the new one.
                if (activePlaybackProxyOwner === expectedOwner) {
                    runCatching { core.stopMediaProxy() }
                    activePlaybackProxy = false
                    activePlaybackProxyOwner = null
                    released = true
                }
            } finally {
                proxyMutex.unlock()
            }
        } catch (error: Exception) {
            PlaybackDiagnostics.recordThrowable("CENC_PROXY_LAZY_STOP_FAILED", error)
        }
        if (released && notifyFeedPrewarm && hostMode == PlaybackHostMode.HOME_FEED &&
            expectedGeneration == generation.get()
        ) {
            val ramFull = protectedScopeKey?.let { mediaDiskCache.isProtectedResourceFullyCached(it) } == true
            if (ramFull) {
                PlaybackDiagnostics.record("HOME_FEED_PROXY_RELEASED_RAM_FULL")
                scope.launch { maybeTriggerHomeFeedBodyPrewarm() }
            } else {
                PlaybackDiagnostics.record("HOME_FEED_PROXY_SESSION_RELEASED; ramFull=false")
            }
        }
    }

    /**
     * ExoPlayer may open several range DataSources for one item. Share one Core proxy session
     * across them and stop it only when the final range source closes.
     */
    private fun deferredProtectedProxyFactory(
        sourceUrl: String,
        expectedGeneration: Long,
        protectedScopeKey: String,
    ): DataSource.Factory {
        val sessionLock = Any()
        var resolvedProxy: PreparedSource? = null
        var openReferences = 0

        fun acquireSession(): PreparedSource = synchronized(sessionLock) {
            val existing = resolvedProxy
            if (existing != null) {
                openReferences++
                existing
            } else {
                val started = startDeferredProtectedProxy(sourceUrl, expectedGeneration)
                resolvedProxy = started
                openReferences = 1
                started
            }
        }

        fun releaseSession() {
            var ownerToStop: Any? = null
            synchronized(sessionLock) {
                if (openReferences > 0) openReferences--
                if (openReferences == 0 && resolvedProxy != null) {
                    ownerToStop = resolvedProxy?.proxyOwnerToken
                    resolvedProxy = null
                }
            }
            ownerToStop?.let {
                stopDeferredProtectedProxy(
                    it,
                    expectedGeneration,
                    notifyFeedPrewarm = true,
                    protectedScopeKey = protectedScopeKey,
                )
            }
        }

        return object : DataSource.Factory {
            override fun createDataSource(): DataSource = object : DataSource {
                private val listeners = CopyOnWriteArrayList<TransferListener>()
                private var delegate: DataSource? = null
                private var originalSpec: DataSpec? = null
                private var ownsSession = false

                override fun addTransferListener(listener: TransferListener) {
                    listeners.addIfAbsent(listener)
                    delegate?.addTransferListener(listener)
                }

                override fun open(dataSpec: DataSpec): Long {
                    close()
                    originalSpec = dataSpec
                    try {
                        val prepared = acquireSession()
                        ownsSession = true
                        val http = DefaultHttpDataSource.Factory()
                            .setConnectTimeoutMs(12_000)
                            .setReadTimeoutMs(20_000)
                            .setAllowCrossProtocolRedirects(false)
                            .setDefaultRequestProperties(prepared.headers)
                            .setTransferListener(LivePlaybackMetrics)
                        val source = DefaultDataSource.Factory(appContext, http).createDataSource()
                        listeners.forEach(source::addTransferListener)
                        delegate = source
                        return source.open(dataSpec.buildUpon().setUri(Uri.parse(prepared.url)).build())
                    } catch (error: Exception) {
                        runCatching { delegate?.close() }
                        delegate = null
                        originalSpec = null
                        if (ownsSession) {
                            ownsSession = false
                            releaseSession()
                        }
                        if (error is IOException) throw error
                        throw IOException("Deferred protected media open failed", error)
                    }
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    delegate?.read(buffer, offset, length) ?: throw IOException("Deferred protected source is not open")

                override fun getUri(): Uri? = delegate?.uri ?: originalSpec?.uri

                override fun getResponseHeaders(): Map<String, List<String>> =
                    delegate?.responseHeaders ?: emptyMap()

                override fun close() {
                    val current = delegate
                    delegate = null
                    runCatching { current?.close() }
                    originalSpec = null
                    if (ownsSession) {
                        ownsSession = false
                        releaseSession()
                    }
                }
            }
        }
    }

    private suspend fun stopProxySafely() {
        proxyMutex.withLock {
            withContext(Dispatchers.IO) { runCatching { core.stopMediaProxy() } }
            activePlaybackProxy = false
            activePlaybackProxyOwner = null
        }
    }

    private suspend fun activateVariantLocked(token: Long, index: Int) {
        var diagnosticStage = "activate_variant"
        try {
        if (token != generation.get()) return
        val variant = variants.getOrNull(index) ?: throw IllegalStateException("没有可尝试的播放档位")
        activeVariantIndex = index
        val resumePosition = player.currentPosition.takeIf { it > 0L }
            ?: mutableState.value.positionMs.takeIf { it > 0L }
            ?: pendingStartPositionMs
        if (resumePosition > 0L) pendingStartPositionMs = resumePosition

        update {
            it.copy(
                status = "loading",
                message = "尝试播放 " + variant.title,
                variantTitle = variant.title,
                transitionStatus = transitionStatus(labConfig, variant.protected),
                failureLayer = null,
            )
        }
        PlaybackDiagnostics.record("Stage=activate_variant; index=" + index + "; protected=" + variant.protected + "; url=" + variant.url)
        diagnosticStage = "stop_previous_proxy"
        val episodeScopeKey = "${activeDetail?.card?.id.orEmpty()}#$activeEpisodeIndex|${variant.title}"
        activeProtectedScopeKey = episodeScopeKey.takeIf { variant.protected && hostMode == PlaybackHostMode.HOME_FEED }
        val hasCachedStart = variant.protected && mediaDiskCache.hasProtectedStartBytes(episodeScopeKey)
        val deferProtectedProxy = shouldDeferProtectedProxy(
            hasCachedStartBytes = hasCachedStart,
            ramCacheEnabled = labConfig.ramCacheEnabled,
            transitionModeId = labConfig.homeFeedTransitionModeId,
        )
        val useManagedProtectedProxy = variant.protected &&
            (deferProtectedProxy || (hostMode == PlaybackHostMode.HOME_FEED && labConfig.ramCacheEnabled))
        val prepared = proxyMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching { core.stopMediaProxy() }
                activePlaybackProxy = false
                activePlaybackProxyOwner = null
                if (!variant.protected) {
                    PreparedSource(variant.url, variant.headers)
                } else if (useManagedProtectedProxy) {
                    PlaybackDiagnostics.record(
                        "Stage=proxy_deferred; cachedStartBytes=" + hasCachedStart + "; index=" + index
                    )
                    PreparedSource(
                        "http://127.0.0.1/beixiaoguo-deferred-cenc",
                        emptyMap(),
                        deferredProtectedProxy = true,
                    )
                } else {
                    PlaybackDiagnostics.record("Stage=proxy_start; index=" + index)
                    diagnosticStage = "proxy_start"
                    val rawProxy = core.startMediaProxy(variant.url)
                    activePlaybackProxy = true
                    val proxyOwner = Any()
                    activePlaybackProxyOwner = proxyOwner
                    PlaybackDiagnostics.record("Stage=proxy_response_raw; raw=" + PlaybackDiagnostics.formatJsonForLog(rawProxy))
                    diagnosticStage = "proxy_response_parse"
                    val proxy = JSONObject(rawProxy)
                    val proxyData = proxy.optJSONObject("data") ?: proxy
                    val proxyKeys = proxy.keys().asSequence().take(12).joinToString(",")
                    if ((proxy.has("success") && !proxy.optBoolean("success", true)) ||
                        (proxy.has("ok") && !proxy.optBoolean("ok", true))) {
                        throw IllegalStateException("Core media proxy rejected: " + extractCoreError(proxy))
                    }
                    val proxyUrl = firstString(proxyData, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl")
                        .ifBlank { firstString(proxy, "url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl") }
                    val headerObject = proxyData.optJSONObject("headers") ?: proxy.optJSONObject("headers") ?: JSONObject()
                    val headers = mutableMapOf<String, String>()
                    val names = headerObject.keys()
                    while (names.hasNext()) {
                        val name = names.next()
                        headerObject.optString(name).takeIf { it.isNotBlank() }?.let { headers[name] = it }
                    }
                    PlaybackDiagnostics.record("Stage=proxy_done; keys=[" + proxyKeys + "]; hasUrl=" + proxyUrl.isNotBlank() + "; headerCount=" + headers.size)
                    if (proxyUrl.isBlank()) throw IllegalStateException("Core media proxy returned blank url; keys=[" + proxyKeys + "]")
                    PreparedSource(proxyUrl, headers, proxyOwnerToken = proxyOwner)
                }
            }
        }
        if (token != generation.get()) {
            // Do not let a stale activation tear down a newer protected proxy.
            prepared.proxyOwnerToken?.let { stopDeferredProtectedProxy(it) }
            return
        }
        diagnosticStage = "media_url_policy"
        val mediaUrlAllowed = prepared.deferredProtectedProxy || PlaybackRecoveryPolicy.isAllowedMediaUrl(prepared.url)
        PlaybackDiagnostics.record("Stage=media_url_policy; allowed=" + mediaUrlAllowed)
        if (!mediaUrlAllowed) {
            throw IllegalArgumentException("External cleartext HTTP media is blocked by the Android security policy")
        }
        val httpFactory = DefaultHttpDataSource.Factory().setConnectTimeoutMs(12_000).setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(false).setDefaultRequestProperties(prepared.headers)
            .setTransferListener(LivePlaybackMetrics)
        val upstreamFactory: DataSource.Factory = if (prepared.deferredProtectedProxy) {
            deferredProtectedProxyFactory(variant.url, token, episodeScopeKey)
        } else {
            DefaultDataSource.Factory(appContext, httpFactory)
        }
        if (!variant.protected && isSafeClearHttpsVariant(variant) && prepared.headers.isEmpty() &&
            labConfig.homeColdStartCacheModeId == "metadata_and_clear_starter") {
            val episodeId = activeDetail?.episodes?.getOrNull(activeEpisodeIndex)?.id.orEmpty()
            val starter = coldStartStarterLoader?.invoke(activeDetail?.card?.id.orEmpty(), episodeId, activeEpisodeIndex)
            if (starter != null && starter.first == variant.title) {
                val seeded = mediaDiskCache.seedPlainHttpsPrefixFromFile(
                    prepared.url,
                    episodeScopeKey,
                    starter.second,
                    labConfig.homeColdStartStarterLimitMiB.toLong() * 1024L * 1024L,
                )
                if (seeded > 0L) PlaybackDiagnostics.record("HOME_COLD_START_STARTER_SEEDED bytes=" + seeded)
            }
        }
        val dataFactory = if (prepared.deferredProtectedProxy) {
            mediaDiskCache.wrapProtectedDeferred(upstreamFactory, episodeScopeKey)
        } else {
            mediaDiskCache.wrap(upstreamFactory, prepared.url, variant.protected, prepared.headers, episodeScopeKey)
        }
        diagnosticStage = "media_source_create"
        PlaybackDiagnostics.record("Stage=media_source_create")
        val mediaSource = DefaultMediaSourceFactory(dataFactory).createMediaSource(MediaItem.fromUri(prepared.url))
        if (resumePosition > 0L) pendingStartPositionMs = resumePosition
        diagnosticStage = "player_set_media_source"
        player.setMediaSource(mediaSource)
        if (pendingStartPositionMs > 0L) player.seekTo(pendingStartPositionMs)
        requestStartedAt = SystemClock.elapsedRealtime()
        diagnosticStage = "exo_prepare"
        PlaybackDiagnostics.record("Stage=exo_prepare_start; resumeMs=" + pendingStartPositionMs)
        preparedTokenForFirstFrame = token
        player.prepare()
        player.playWhenReady = true
        update { it.copy(status = "buffering", message = "正在等待首帧…", variantTitle = variant.title, failureLayer = null) }
        PlaybackDiagnostics.record("Stage=exo_prepare_done; protected=" + variant.protected + "; index=" + index)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            throw PlaybackStageException(diagnosticStage, error)
        }
    }

    private fun parseVariants(raw: String): List<PlaybackVariant> {
        val root = JSONObject(raw)
        if ((root.has("success") && !root.optBoolean("success", true)) ||
            (root.has("ok") && !root.optBoolean("ok", true))) {
            throw IllegalStateException("Core resolvePlayback rejected: " + extractCoreError(root))
        }
        val outerData = root.optJSONObject("data")
        val payload = outerData?.optJSONObject("data") ?: outerData ?: root
        // Core v1.0.0 returns { success, playback: { streams: [...] },
        // selected_stream: {...}, protection: {...}, diagnostics: {...} }.
        // Keep the Rust-selected variant first; only then try bounded compatible alternatives.
        val playback = payload.optJSONObject("playback") ?: root.optJSONObject("playback")
        val selected = payload.optJSONObject("selected_stream") ?: root.optJSONObject("selected_stream")
        val array = playback?.optJSONArray("streams")
            ?: payload.optJSONArray("streams")
            ?: root.optJSONArray("streams")
        val streamRows = if (array != null) (0 until array.length()).mapNotNull { array.optJSONObject(it) } else emptyList()
        val rows = buildList {
            if (selected != null) add(selected)
            addAll(streamRows)
            if (isEmpty() && playback == null && selected == null) add(payload)
        }
        val protection = payload.optJSONObject("protection") ?: root.optJSONObject("protection")
        val payloadProtected = protection?.optBoolean("selected_stream_protected", false) ?: false
        val cencArmed = protection?.optBoolean("cenc_proxy_decryption_armed", false) ?: false
        if (payloadProtected && !cencArmed) {
            val failures = protection?.optJSONArray("cenc_key_failures")
            val firstFailure = failures?.optJSONObject(0)
            val keyFailure = firstFailure?.optString("reason").orEmpty()
                .takeIf { it.isNotBlank() && it != "null" }
            val suffix = keyFailure?.let { "; keySetupError=" + it }.orEmpty()
            throw IllegalStateException(
                "CENC fail-closed: selected protected stream has no registered proxy key" + suffix
            )
        }
        val parsed = rows.mapNotNull { item ->
            val url = extractStreamUrl(item)
            if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) return@mapNotNull null
            val headers = mutableMapOf<String, String>()
            val headerObject = item.optJSONObject("headers")
            if (headerObject != null) {
                val keys = headerObject.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (!headerObject.isNull(key)) headerObject.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { headers[key] = it }
                }
            }
            // protection.selected_stream_protected only describes the selected stream.
            // Do not mark every alternate rendition encrypted merely because the selected
            // one uses the Core proxy.
            val playbackProtected = playback?.let { it.optBoolean("protected", it.optBoolean("is_protected", false)) } ?: false
            val rootProtected = payload.optBoolean("protected", payload.optBoolean("is_protected", playbackProtected))
            val protectedFallback = rootProtected || (item === selected && payloadProtected)
            val protected = item.optBoolean("protected", item.optBoolean("is_protected", protectedFallback))
            val width = item.optInt("width", item.optInt("video_width", 0))
            val height = item.optInt("height", item.optInt("video_height", 0))
            val title = firstString(item, "definition", "quality", "name", "gear")
                .ifBlank { if (height > 0) height.toString() + "p" else "默认档位" }
            val codec = firstString(item, "codec", "codecs", "video_codec", "videoCodec", "video_codec_name")
            val backup = firstString(item, "backup_url", "backupUrl", "backup_play_url")
                .takeIf { (protected && (it.startsWith("https://", true) || it.startsWith("http://", true))) || PlaybackRecoveryPolicy.isAllowedMediaUrl(it) }
                ?.takeIf { it != url }
                ?.let(::listOf)
                .orEmpty()
            PlaybackVariant(url, title, width, height, protected, headers, backup, codec)
        }.distinctBy { it.url }
        val selectedUrl = selected?.let(::extractStreamUrl).orEmpty()
        return PlaybackVariantSelector.orderVariants(parsed, selectedUrl)
    }

    private fun extractStreamUrl(item: JSONObject): String {
        val direct = firstString(item, "url", "main_url", "mainUrl", "play_url", "playUrl",
            "stream_url", "streamUrl", "media_url", "mediaUrl", "video_url", "videoUrl", "src")
        if (direct.isNotBlank()) return direct
        val list = item.optJSONArray("url_list") ?: item.optJSONArray("urls") ?: return ""
        for (index in 0 until list.length()) {
            when (val entry = list.opt(index)) {
                is String -> if (entry.isNotBlank()) return entry
                is JSONObject -> firstString(entry, "url", "main_url", "play_url", "stream_url", "src")
                    .takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return ""
    }

    private fun extractCoreError(root: JSONObject): String {
        val parts = mutableListOf<String>()
        root.optJSONObject("error")?.let { err ->
            val code = firstString(err, "code", "kind", "type")
            val message = firstString(err, "message", "detail", "reason")
            val summary = listOf(code, message).filter { it.isNotBlank() }.joinToString(":")
            if (summary.isNotBlank()) parts += "error=$summary"
        }
        root.optJSONObject("failure")?.let { failure ->
            val kind = firstString(failure, "kind", "code", "type")
            val route = firstString(failure, "route")
            val stage = firstString(failure, "stage")
            val status = failure.optInt("http_status", 0)
            val summary = buildString {
                if (kind.isNotBlank()) append(kind)
                if (route.isNotBlank() || stage.isNotBlank()) append("($route/$stage)")
                if (status > 0) append("[http=").append(status).append("]")
            }
            if (summary.isNotBlank()) parts += "failure=$summary"
        }
        root.optJSONObject("diagnostics")?.optJSONArray("attempts")?.let { attempts ->
            val failures = (0 until attempts.length()).mapNotNull { index ->
                val attempt = attempts.optJSONObject(index) ?: return@mapNotNull null
                val failure = firstString(attempt, "failure")
                if (failure.isBlank()) return@mapNotNull null
                firstString(attempt, "route") + ":" + firstString(attempt, "stage") + "=" + failure
            }
            if (failures.isNotEmpty()) parts += "attempts=[${failures.joinToString(",")}]"
        }
        if (parts.isEmpty()) {
            val fallback = firstString(root, "error", "error_code", "message", "code")
            if (fallback.isNotBlank()) parts += fallback
        }
        return formatCoreErrorParts(parts)
    }

    private fun summarizeCoreJson(raw: String): String = "rawCoreJson=" + PlaybackDiagnostics.formatJsonForLog(raw)
    private fun firstString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val value = obj.opt(key)
            if (value is String && value.isNotBlank()) return value
            if (value is Number) return value.toString()
        }
        return ""
    }

    private fun handlePlaybackError(error: PlaybackException) {
        val layer = PlaybackRecoveryPolicy.classify(error)
        PlaybackDiagnostics.recordThrowable("Playback error; stage=exo_player_error; layer=" + layer + "; type=" + error.javaClass.simpleName + "; code=" + error.errorCode + "; msg=" + (error.message ?: ""), error)
        runCatching { core.mediaProxyStatus() }.getOrNull()?.let { raw ->
            PlaybackDiagnostics.record("CORE_MEDIA_PROXY_STATUS " + DiagnosticPayloadSummary.summarizeJson(raw))
        }
        val token = generation.get()
        if (activeVariantsFromPrewarm && !prewarmResolveRetryUsed) {
            val detail = activeDetail
            val episode = detail?.episodes?.getOrNull(activeEpisodeIndex)
            if (episode != null) {
                prewarmResolveRetryUsed = true
                activeVariantsFromPrewarm = false
                synchronized(prewarmedVariants) { prewarmedVariants.remove(detail.card.id + "|" + episode.id) }
                PlaybackDiagnostics.record("PREWARM_CACHE_PLAYER_ERROR; retrying with fresh resolve; episodeIndex=" + activeEpisodeIndex)
                activeJob?.cancel()
                val taskEpoch = activeJobGeneration.incrementAndGet()
                activeJob = scope.launch {
                    try {
                        resolveAndActivateFresh(token, episode.id)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (freshError: Throwable) {
                        if (token == generation.get()) {
                            val staged = freshError as? PlaybackStageException
                            val failure = staged?.cause ?: freshError
                            fail(staged?.stageName ?: "prewarm_refresh_resolve", failure, PlaybackRecoveryPolicy.classify(failure))
                        }
                    } finally {
                        if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
                    }
                }
                return
            }
        }
        if (layer == PlaybackFailureLayer.DECODER) {
            queuedEpisodeIndex = null
            queuedVariants = emptyList()
            val next = PlaybackVariantSelector.decoderFallbackIndex(decoderFallbackOriginIndex, variants, decoderFallbacks)
            if (next != null) {
                decoderFallbacks++
                activeJob?.cancel()
                val taskEpoch = activeJobGeneration.incrementAndGet()
                activeJob = scope.launch {
                    try {
                        if (token == generation.get()) activateVariantLocked(token, next)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (fallbackError: Throwable) {
                        if (token == generation.get()) fail("recovery_fallback", fallbackError, PlaybackRecoveryPolicy.classify(fallbackError))
                    } finally {
                        if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
                    }
                }
                return
            }
        } else if (layer == PlaybackFailureLayer.RESOURCE) {
            val current = variants.getOrNull(activeVariantIndex)
            val backup = current?.alternateUrls?.firstOrNull()
            if (current != null && backup != null) {
                variants = variants.toMutableList().also { rows ->
                    rows[activeVariantIndex] = current.copy(url = backup, alternateUrls = current.alternateUrls.drop(1))
                }
                networkRetries = 0
                PlaybackDiagnostics.record("Resource failed; switching to a supplied backup URL for the same rendition")
                activeJob?.cancel()
                val taskEpoch = activeJobGeneration.incrementAndGet()
                activeJob = scope.launch {
                    try {
                        if (token == generation.get()) activateVariantLocked(token, activeVariantIndex)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (fallbackError: Throwable) {
                        if (token == generation.get()) fail("recovery_fallback", fallbackError, PlaybackRecoveryPolicy.classify(fallbackError))
                    } finally {
                        if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
                    }
                }
                return
            }
            if (networkRetries < PlaybackRecoveryPolicy.MAX_NETWORK_RETRIES) {
                networkRetries++
                activeJob?.cancel()
                val taskEpoch = activeJobGeneration.incrementAndGet()
                activeJob = scope.launch {
                    try {
                        delay(PlaybackRecoveryPolicy.networkRetryDelayMs(networkRetries))
                        if (token == generation.get()) activateVariantLocked(token, activeVariantIndex)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (retryError: Throwable) {
                        if (token == generation.get()) fail("network_retry", retryError, PlaybackRecoveryPolicy.classify(retryError))
                    } finally {
                        if (token == generation.get() && taskEpoch == activeJobGeneration.get()) activeJob = null
                    }
                }
                return
            }
        }
        fail("exo_player_error", error, layer)
    }

    private fun fail(error: Throwable, layer: PlaybackFailureLayer) = fail("unspecified", error, layer)

    private fun fail(stage: String, error: Throwable, layer: PlaybackFailureLayer) {
        if (layer == PlaybackFailureLayer.RESOURCE) mediaDiskCache.noteNetworkTrouble()
        val staged = error as? PlaybackStageException
        val effectiveStage = staged?.stageName ?: stage
        val effectiveError = staged?.cause ?: error
        update { it.copy(status = "failed", message = PlaybackRecoveryPolicy.userMessage(layer) + " [" + effectiveStage + "]", isPlaying = false, failureLayer = layer) }
        val cause = effectiveError.cause
        val causeText = if (cause == null) "" else ";cause=" + cause.javaClass.simpleName + ":" + diagnosticErrorText(cause)
        PlaybackDiagnostics.record("Terminal failure; stage=" + effectiveStage + "; layer=" + layer +
            "; errorType=" + effectiveError.javaClass.name + "; msg=" + diagnosticErrorText(effectiveError) + causeText +
            "\nSTACKTRACE_BEGIN\n" + Log.getStackTraceString(effectiveError) + "\nSTACKTRACE_END")
        // Terminal errors must not leave the local HTTP server issuing more CDN ranges.
        coreControlScope.launch { runCatching { stopProxySafely() } }
    }

    private fun diagnosticErrorText(error: Throwable): String = when (error) {
        is CoreException -> error.code + ":" + (error.message ?: "")
        else -> error.message ?: ""
    }

    private fun update(block: (PlaybackSnapshot) -> PlaybackSnapshot) { mutableState.value = block(mutableState.value) }
    private data class PreparedSource(
        val url: String,
        val headers: Map<String, String>,
        val deferredProtectedProxy: Boolean = false,
        val proxyOwnerToken: Any? = null,
    )
}
