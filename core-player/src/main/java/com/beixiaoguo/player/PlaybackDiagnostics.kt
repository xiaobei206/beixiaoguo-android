package com.beixiaoguo.player

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import com.beixiaoguo.coreadapter.DiagnosticPayloadSummary

/**
 * Verbose local-only diagnostic journal.
 *
 * Each event is sanitized and bounded before persistence. Export streams segment
 * files directly to avoid building a potentially very large String in memory.
 */
enum class DiagnosticExportMode(val id: String, val label: String, val maxBytes: Int) {
    COMPACT("compact", "精简", 48 * 1024),
    DETAILED("detailed", "详尽", 512 * 1024),
}

object PlaybackDiagnostics {
    private const val SEGMENT_LIMIT_BYTES = 512L * 1024L
    private const val MAX_SEGMENTS = 4
    private const val MAX_EVENT_CHARS = 8 * 1024
    private const val MEMORY_ROWS = 200
    private const val MEMORY_ROW_MAX_CHARS = 2_048
    private const val MEMORY_TOTAL_MAX_CHARS = 262_144
    private val lock = Any()
    private val sequence = AtomicLong(0L)
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "bxg-diagnostics-writer").apply { isDaemon = true }
    }
    data class HealthOverview(
        val imageStarted: Int,
        val imageSucceeded: Int,
        val imageFailed: Int,
        val imageCancelled: Int,
        val imageMemoryHits: Int,
        val imageDiskHits: Int,
        val imageNetworkHits: Int,
        val imageCleartextFailed: Int,
        val imageHttp403Failed: Int,
        val imageDecodeFailed: Int,
        val catalogEmptyCovers: Int,
        val catalogHttpCovers: Int,
        val catalogHttpsCovers: Int,
        val catalogHeicCovers: Int,
        val playbackAttempts: Int,
        val playbackFirstFrames: Int,
        val feedPlayAttempts: Int,
        val feedFirstFrames: Int,
        val playbackErrors: Int,
        val errorEvents: Int,
        val catalogErrors: Int,
        val httpErrors: Int,
        val mediaRangeSuccesses: Int,
        val errorCount: Int,
        val milestoneCount: Int,
        val selfCheckSummary: String,
        val findings: List<String>,
    )

    private data class ImageFailureBucket(
        val host: String,
        val scheme: String,
        val ext: String,
        val errorClass: String,
        var count: Int,
        val sampleMessage: String,
    )

    private data class MediaRangeBucket(
        val host: String,
        val pathSha: String,
        var okCount: Int = 0,
        var totalBytes: Long = 0L,
        var totalElapsedMs: Long = 0L,
        var maxElapsedMs: Long = 0L,
        var lastStatus: Int = 0,
        var lastRange: String = "",
        var lastCache: String = "",
    )

    private val recentRows = ArrayDeque<String>()
    private val errorRows = ArrayDeque<String>()
    private val milestoneRows = ArrayDeque<String>()
    private val imageFailures = LinkedHashMap<String, ImageFailureBucket>()
    private val mediaRanges = LinkedHashMap<String, MediaRangeBucket>()
    private var recentRowsCharCount = 0
    private var imageStarted = 0
    private var imageSucceeded = 0
    private var imageCancelled = 0
    private var imageMemoryHits = 0
    private var imageDiskHits = 0
    private var imageNetworkHits = 0
    private var imageFailed = 0
    private var imageCleartextFailed = 0
    private var imageHttp403Failed = 0
    private var imageDecodeFailed = 0
    private var catalogEmptyCovers = 0
    private var catalogHttpCovers = 0
    private var catalogHttpsCovers = 0
    private var catalogHeicCovers = 0
    private var catalogLastSample = ""
    private var playbackAttempts = 0
    private var playbackFirstFrames = 0
    private var feedPlayAttempts = 0
    private var feedFirstFrames = 0
    private var playbackErrors = 0
    private var errorEvents = 0
    private var catalogErrors = 0
    private var httpErrors = 0
    private var mediaRangeSuccesses = 0
    private var selfCheckReportText = ""
    private var selfCheckSummaryText = ""
    @Volatile private var appContext: Context? = null
    @Volatile private var sessionPrefix = "session-uninitialized"
    @Volatile private var activeSegment = 0
    @Volatile private var activeFile: File? = null
    @Volatile private var directory: File? = null

    data class ExportResult(
        val displayLocation: String,
        val uri: String?,
        val publicDownloads: Boolean,
        val bytesWritten: Long = 0L
    )

    fun initialize(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            if (appContext === app && activeFile?.exists() == true) return
            appContext = app
            val dir = File(app.filesDir, "diagnostics/sessions")
            if (!dir.exists() && !dir.mkdirs()) {
                Log.e("BeixiaoguoDiag", "Cannot create diagnostics directory: " + dir.absolutePath)
            }
            directory = dir
            sessionPrefix = "session-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) +
                "-pid" + Process.myPid()
            activeSegment = 0
            activeFile = segmentFile(0)
            pruneSegments(dir)
        }
        record("=== SESSION_START === pid=" + Process.myPid() +
            "; app=" + app.packageName +
            "; session=" + sessionPrefix +
            "; wallTime=" + SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date()))
    }

    /** Kept for existing policy tests and TV diagnostics; persistent export remains the full source. */
    internal fun diagnosticText(message: String): String = message

    /** Size-bounded, actionable on-screen report used by both mobile and TV. */
    fun report(): String = buildReport(appContext, DiagnosticExportMode.COMPACT)

    fun record(message: String) {
        if (foldSuccessfulMediaRange(message)) return
        val safeMessage = DiagnosticPayloadSummary.boundText(
            DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(message)),
            MAX_EVENT_CHARS
        )
        val now = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
        val elapsedMs = runCatching { android.os.SystemClock.elapsedRealtime() }.getOrDefault(0L)
        val row = now +
            " | elapsedRealtimeMs=" + elapsedMs +
            " | seq=" + sequence.incrementAndGet() +
            " | thread=" + Thread.currentThread().name +
            " | " + safeMessage
        // The persistent journal receives the full record. The on-screen compatibility
        // buffer only keeps small previews so a very large JSON response cannot pin
        // hundreds of megabytes in the app heap.
        val preview = if (row.length > MEMORY_ROW_MAX_CHARS) {
            row.take(MEMORY_ROW_MAX_CHARS) + " … [preview only; complete record is in the TXT journal]"
        } else row
        synchronized(lock) {
            ingestStructuredCountersLocked(safeMessage, preview)
            recentRows.addLast(preview)
            recentRowsCharCount += preview.length
            while (recentRows.isNotEmpty() &&
                (recentRows.size > MEMORY_ROWS || recentRowsCharCount > MEMORY_TOTAL_MAX_CHARS)) {
                recentRowsCharCount -= recentRows.removeFirst().length
            }
            runCatching { writer.execute { appendRecord(row) } }
                .onFailure { Log.e("BeixiaoguoDiag", "Cannot queue diagnostic event", it) }
        }
    }

    fun onImageStart(rawUrl: String) {
        synchronized(lock) { imageStarted++ }
    }

    fun onImageSuccess(rawUrl: String, source: String) {
        synchronized(lock) {
            imageSucceeded++
            when (source) {
                "memory" -> imageMemoryHits++
                "disk" -> imageDiskHits++
                "network" -> imageNetworkHits++
            }
        }
    }

    fun onImageCancel() {
        synchronized(lock) { imageCancelled++ }
    }

    fun onImageError(rawUrl: String, error: Throwable) {
        val scheme = rawUrl.substringBefore("://", if (rawUrl.isBlank()) "empty" else "other").lowercase(Locale.ROOT)
        val host = runCatching { java.net.URL(rawUrl).host.lowercase(Locale.ROOT) }.getOrDefault("")
        val path = rawUrl.substringBefore('?')
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT).take(8)
        val chain = generateSequence(error) { it.cause }.take(6).toList()
        val combined = chain.joinToString(" | ") { it.javaClass.simpleName + ": " + (it.message ?: "") }
        val lower = combined.lowercase(Locale.ROOT)
        val kind = when {
            lower.contains("cleartext") || scheme == "http" -> "cleartext_http_blocked"
            lower.contains("403") -> "http_403"
            lower.contains("404") -> "http_404"
            lower.contains("http 5") -> "http_5xx"
            lower.contains("ssl") || lower.contains("cert") || lower.contains("handshake") -> "tls_error"
            lower.contains("unknownhost") || lower.contains("gaierror") -> "dns_error"
            lower.contains("timeout") -> "timeout"
            lower.contains("decode") || lower.contains("imagedecoder") || lower.contains("bitmap") || ext == "heic" || ext == "heif" -> "decode_or_heic"
            else -> error.javaClass.simpleName.take(80)
        }
        val safeMessage = DiagnosticPayloadSummary.boundText(
            DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(combined)), 220
        )
        var emit = false
        synchronized(lock) {
            imageFailed++
            if (kind == "cleartext_http_blocked") imageCleartextFailed++
            if (kind == "http_403") imageHttp403Failed++
            if (kind == "decode_or_heic") imageDecodeFailed++
            val key = scheme + "|" + host + "|" + ext + "|" + kind
            val existing = imageFailures[key]
            if (existing != null) {
                existing.count++
                emit = existing.count == 5 || existing.count == 20 || existing.count == 50
            } else {
                while (imageFailures.size >= 20) imageFailures.remove(imageFailures.keys.first())
                imageFailures[key] = ImageFailureBucket(host, scheme, ext, kind, 1, safeMessage)
                emit = true
            }
        }
        if (emit) record("IMAGE_LOAD_ERROR class=" + kind + "; scheme=" + scheme + "; host=" + host + "; ext=" + ext + "; msg=" + safeMessage)
    }

    fun setSelfCheckReport(report: String, summary: String) {
        val safe = DiagnosticPayloadSummary.boundText(
            DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(report)), 12 * 1024
        )
        synchronized(lock) {
            selfCheckReportText = safe
            selfCheckSummaryText = summary.take(240)
        }
        record("SELF_CHECK_COMPLETED summary=" + summary.take(240))
    }

    fun clear() {
        synchronized(lock) {
            recentRows.clear()
            errorRows.clear()
            milestoneRows.clear()
            imageFailures.clear()
            mediaRanges.clear()
            recentRowsCharCount = 0
            imageStarted = 0
            imageSucceeded = 0
            imageCancelled = 0
            imageMemoryHits = 0
            imageDiskHits = 0
            imageNetworkHits = 0
            imageFailed = 0
            imageCleartextFailed = 0
            imageHttp403Failed = 0
            imageDecodeFailed = 0
            catalogEmptyCovers = 0
            catalogHttpCovers = 0
            catalogHttpsCovers = 0
            catalogHeicCovers = 0
            catalogLastSample = ""
            playbackAttempts = 0
            playbackFirstFrames = 0
            feedPlayAttempts = 0
            feedFirstFrames = 0
            playbackErrors = 0
            errorEvents = 0
            catalogErrors = 0
            httpErrors = 0
            mediaRangeSuccesses = 0
            selfCheckReportText = ""
            selfCheckSummaryText = ""
            activeSegment = 0
            activeFile = directory?.let { segmentFile(0) }
            // Queue disk deletion before the clear marker and before any later records.
            runCatching {
                writer.execute {
                    synchronized(lock) {
                        directory?.listFiles()
                            ?.filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".log") }
                            ?.forEach { runCatching { it.delete() } }
                        activeSegment = 0
                        activeFile = directory?.let { segmentFile(0) }
                    }
                }
            }.onFailure { Log.e("BeixiaoguoDiag", "Cannot queue diagnostic clear", it) }
        }
        record("DIAGNOSTICS_CLEARED")
    }

    fun healthOverview(): HealthOverview = synchronized(lock) {
        HealthOverview(
            imageStarted, imageSucceeded, imageFailed, imageCancelled,
            imageMemoryHits, imageDiskHits, imageNetworkHits, imageCleartextFailed,
            imageHttp403Failed, imageDecodeFailed, catalogEmptyCovers, catalogHttpCovers,
            catalogHttpsCovers, catalogHeicCovers, playbackAttempts, playbackFirstFrames,
            feedPlayAttempts, feedFirstFrames, playbackErrors, errorEvents, catalogErrors,
            httpErrors, mediaRangeSuccesses, errorRows.size, milestoneRows.size,
            selfCheckSummaryText, computeAutoFindingsLocked()
        )
    }

    private fun computeAutoFindingsLocked(): List<String> = buildList {
        if (imageCleartextFailed > 0 || catalogHttpCovers > 0) {
            add("P0 IMAGE_CLEARTEXT_HTTP: http:// 封面=" + catalogHttpCovers + "，明文加载失败=" + imageCleartextFailed)
        }
        if (catalogEmptyCovers > 0 && catalogHttpsCovers == 0 && catalogHttpCovers == 0) {
            add("P0 CATALOG_EMPTY_COVERS: 目录封面 URL 为空=" + catalogEmptyCovers + "；检查 Core JSON 字段映射")
        }
        if (imageHttp403Failed > 0) add("P0 IMAGE_HTTP_403: 封面 CDN 403 次数=" + imageHttp403Failed)
        if (imageDecodeFailed > 0) add("P0 IMAGE_DECODE_OR_HEIC: 封面解码失败=" + imageDecodeFailed + "；检查 HEIC 支持与真实响应体")
        if (imageFailed > 0 && imageSucceeded == 0 && imageStarted > 0) {
            val top = imageFailures.values.maxByOrNull { it.count }
            add("P0 IMAGE_ALL_FAILED: 图片成功=0，失败=" + imageFailed + "；主要类别=" + (top?.errorClass ?: "unknown"))
        }
        if (feedPlayAttempts > feedFirstFrames) {
            add("P0 FEED_NO_FIRST_FRAME: 首页派发=" + feedPlayAttempts + "，首页首帧=" + feedFirstFrames + "，播放错误=" + playbackErrors)
        }
        if (playbackAttempts > playbackFirstFrames) {
            add("P0 PLAYBACK_NO_FIRST_FRAME: 播放起播=" + playbackAttempts +
                "，播放器首帧=" + playbackFirstFrames + "，播放错误=" + playbackErrors)
        }
        if (errorRows.any { it.contains("CENC fail-closed", ignoreCase = true) }) {
            add("P0 CENC_PROXY_UNARMED: 检测到 CENC fail-closed；检查代理密钥与 AAR provenance")
        }
        if (httpErrors > 0) add("P1 HTTP_ERRORS: 当前会话网络/HTTP 错误=" + httpErrors)
        if (isEmpty()) add("OK: 暂未由自动规则发现 P0；建议运行一键全面体检")
    }

    private fun extractField(line: String, name: String): String {
        // Match an actual semicolon-delimited field, not a substring inside another
        // value (e.g. the "bytes=" inside rangeRequest=bytes=0-65535).
        val pattern = Regex("(?:^|[;\\s])" + Regex.escape(name) + "=([^;\\r\\n]*)")
        return pattern.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /** Fold only quick, successful 206 responses. All failures, non-206 and slow responses remain raw. */
    private fun foldSuccessfulMediaRange(message: String): Boolean {
        // The response or exception preserves request metadata; the separate pre-request
        // event is redundant for high-volume byte-range playback.
        if (message.startsWith("MEDIA_HTTP_REQUEST ")) return true
        if (!message.startsWith("MEDIA_HTTP_RESPONSE ")) return false
        val status = extractField(message, "status").toIntOrNull() ?: 0
        val elapsed = extractField(message, "elapsedMs").toLongOrNull() ?: 0L
        if (status != 206 || elapsed >= 2_000L) return false
        val host = extractField(message, "host").ifBlank { "unknown" }.take(160)
        val pathSha = extractField(message, "pathSha256").ifBlank { "unknown" }.take(80)
        val bytes = extractField(message, "bytes").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        synchronized(lock) {
            val key = host + "|" + pathSha
            val bucket = mediaRanges[key] ?: run {
                while (mediaRanges.size >= 24) mediaRanges.remove(mediaRanges.keys.first())
                MediaRangeBucket(host, pathSha).also { mediaRanges[key] = it }
            }
            bucket.okCount++
            bucket.totalBytes += bytes
            bucket.totalElapsedMs += elapsed.coerceAtLeast(0L)
            bucket.maxElapsedMs = maxOf(bucket.maxElapsedMs, elapsed)
            bucket.lastStatus = status
            bucket.lastRange = extractField(message, "rangeRequest").take(160)
            bucket.lastCache = extractField(message, "cache").take(80)
            mediaRangeSuccesses++
        }
        return true
    }

    private fun ingestStructuredCountersLocked(message: String, row: String) {
        if (message.startsWith("Stage=play_start")) playbackAttempts++
        if (message.startsWith("First frame ms=")) playbackFirstFrames++
        if (message.startsWith("CATALOG_COVER_STATS ")) {
            catalogEmptyCovers += extractField(message, "emptyCovers").toIntOrNull() ?: 0
            catalogHttpCovers += extractField(message, "httpCovers").toIntOrNull() ?: 0
            catalogHttpsCovers += extractField(message, "httpsCovers").toIntOrNull() ?: 0
            catalogHeicCovers += extractField(message, "heicCovers").toIntOrNull() ?: 0
            catalogLastSample = message.take(240)
        }
        if (message.startsWith("FEED_PLAY_DISPATCH")) feedPlayAttempts++
        if (message.startsWith("FEED_FIRST_FRAME")) feedFirstFrames++
        if (message.startsWith("CATALOG_") && message.contains("FAILED", ignoreCase = true)) catalogErrors++
        val playbackError = message.startsWith("Terminal failure") ||
            message.startsWith("Playback error") || message.startsWith("Codec event error")
        if (playbackError) playbackErrors++
        val status = extractField(message, "status").toIntOrNull()
        val httpError = message.startsWith("HTTP_EXCEPTION") || message.startsWith("MEDIA_HTTP_EXCEPTION") ||
            (message.startsWith("HTTP_RESPONSE") && status != null && status >= 400) ||
            (message.startsWith("MEDIA_HTTP_RESPONSE") && status != null && status >= 400)
        if (httpError) httpErrors++
        val error = playbackError || httpError || message.startsWith("IMAGE_LOAD_ERROR") ||
            message.contains("FAILED", ignoreCase = true) || message.contains("fail-closed", ignoreCase = true) ||
            message.contains("exception=", ignoreCase = true)
        if (error) {
            errorEvents++
            errorRows.addLast(row.take(1_200))
            while (errorRows.size > 80) errorRows.removeFirst()
        }
        val milestone = error || message.startsWith("Stage=") || message.startsWith("First frame") ||
            message.startsWith("Player state=") || message.startsWith("Video size=") ||
            message.startsWith("Decoder initialized") || message.startsWith("CATALOG_") ||
            message.startsWith("FEED_") || message.startsWith("PREWARM_") ||
            message.startsWith("HOME_FEED_") || message.startsWith("HOME_COLD_START_") ||
            message.startsWith("ANONYMOUS_") || message.startsWith("SELF_CHECK_") ||
            message.startsWith("=== SESSION_START ===") || message.startsWith("CORE_BUILD_PROVENANCE")
        if (milestone) {
            milestoneRows.addLast(row.take(700))
            while (milestoneRows.size > 240) milestoneRows.removeFirst()
        }
    }

    fun buildReport(
        context: Context?,
        mode: DiagnosticExportMode = DiagnosticExportMode.COMPACT,
        playbackSnapshot: String = "",
        uiSnapshot: String = "",
        includeRecentEventStream: Boolean = true,
    ): String {
        val app = context?.applicationContext ?: appContext
        val coreSha = app?.let { coreSourceSha(it) } ?: "unknown"
        val packageName = runCatching { app?.packageName }.getOrNull().orEmpty().ifBlank { "unknown" }
        val hasPersistedLogData = mode == DiagnosticExportMode.DETAILED &&
            directory?.listFiles()?.any { it.isFile && it.name.startsWith("session-") &&
                it.name.endsWith(".log") && it.length() > 0L } == true
        val raw = synchronized(lock) {
            buildString {
                appendLine("=== BEIXIAOGUO DIAGNOSTIC REPORT v1 ===")
                appendLine("app=" + packageName + "; mode=" + mode.id + "; maxBytes=" + mode.maxBytes)
                appendLine("GeneratedAt=" + SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date()))
                if (app != null) {
                    appendLine("Package=" + app.packageName)
                    val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
                    if (info != null) appendLine("AppVersion=" + info.versionName + " (" +
                        (if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()) + ")")
                    val display = runCatching { app.resources.displayMetrics }.getOrNull()
                    if (display != null) appendLine("Display=" + display.widthPixels + "x" + display.heightPixels + "; dpi=" + display.densityDpi)
                    val manager = runCatching { app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager }.getOrNull()
                    if (manager != null) {
                        val memory = ActivityManager.MemoryInfo()
                        manager.getMemoryInfo(memory)
                        appendLine("SystemMemory availMB=" + memory.availMem / (1024 * 1024) + "; lowMemory=" + memory.lowMemory)
                    }
                }
                appendLine("Device=" + Build.MANUFACTURER + " " + Build.MODEL + "; Android=" + Build.VERSION.RELEASE + "; API=" + Build.VERSION.SDK_INT)
                appendLine("SupportedAbis=" + (Build.SUPPORTED_ABIS?.joinToString(",") ?: "unknown") + "; HeapMaxMB=" + Runtime.getRuntime().maxMemory() / (1024 * 1024))
                appendLine("CoreSourceSHA=" + coreSha + "; ABI=1; Session=" + sessionPrefix)
                appendLine("Decoders=" + runCatching { DecoderCapabilities.summary() }.getOrDefault("unavailable"))
                appendLine()
                appendLine("[AUTO_FINDINGS]")
                computeAutoFindingsLocked().forEach { appendLine("- " + it) }
                appendLine()
                appendLine("[HEALTH_COUNTERS]")
                appendLine("images started=" + imageStarted + " ok=" + imageSucceeded + " fail=" + imageFailed +
                    " cancel=" + imageCancelled + " memory=" + imageMemoryHits + " disk=" + imageDiskHits +
                    " network=" + imageNetworkHits + " cleartext=" + imageCleartextFailed +
                    " http403=" + imageHttp403Failed + " decode=" + imageDecodeFailed)
                appendLine("catalog covers empty=" + catalogEmptyCovers + " http=" + catalogHttpCovers +
                    " https=" + catalogHttpsCovers + " heic=" + catalogHeicCovers)
                if (catalogLastSample.isNotBlank()) appendLine("lastCoverSample=" + catalogLastSample)
                appendLine("playback attempts=" + playbackAttempts + " firstFrames=" + playbackFirstFrames +
                    " errors=" + errorEvents + " playbackErrors=" + playbackErrors +
                    " catalogErrors=" + catalogErrors + " httpErrors=" + httpErrors +
                    " folded206=" + mediaRangeSuccesses)
                appendLine("homeFeed dispatches=" + feedPlayAttempts + " firstFrames=" + feedFirstFrames)
                appendLine("ring sizes errors=" + errorRows.size + " milestones=" + milestoneRows.size)
                appendLine()
                appendLine("[IMAGE_FAILURE_BUCKETS]")
                if (imageFailures.isEmpty()) appendLine("(none)")
                imageFailures.values.sortedByDescending { it.count }.take(if (mode == DiagnosticExportMode.COMPACT) 8 else 20).forEach { b ->
                    appendLine("- count=" + b.count + " class=" + b.errorClass + " scheme=" + b.scheme +
                        " host=" + b.host + " ext=" + b.ext + " sample=" + b.sampleMessage)
                }
                appendLine()
                if (selfCheckReportText.isNotBlank()) {
                    appendLine("[ACTIVE_SELF_CHECK]")
                    appendLine(selfCheckReportText)
                    appendLine()
                }
                if (uiSnapshot.isNotBlank()) {
                    appendLine("[UI_AND_FEED_STATE]")
                    appendLine(DiagnosticPayloadSummary.boundText(DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(uiSnapshot)), 2_048))
                    appendLine()
                }
                if (playbackSnapshot.isNotBlank()) {
                    appendLine("[PLAYER_SNAPSHOT]")
                    appendLine(sanitizePlaybackSnapshot(playbackSnapshot))
                    appendLine()
                }
                appendLine("[MEDIA_RANGE_SUMMARY]")
                if (mediaRanges.isEmpty()) appendLine("(none)")
                mediaRanges.values.take(if (mode == DiagnosticExportMode.COMPACT) 8 else 24).forEach { b ->
                    appendLine("- host=" + b.host + " pathSha=" + b.pathSha + " ok=" + b.okCount +
                        " bytes=" + b.totalBytes + " avgMs=" + (if (b.okCount > 0) b.totalElapsedMs / b.okCount else 0) +
                        " maxMs=" + b.maxElapsedMs + " lastStatus=" + b.lastStatus +
                        " lastRange=" + b.lastRange + " cache=" + b.lastCache)
                }
                appendLine()
                appendLine("[RECENT_ERRORS]")
                val errors = errorRows.toList()
                (if (mode == DiagnosticExportMode.COMPACT) errors.takeLast(25) else errors).forEach { appendLine(it) }
                if (errors.isEmpty()) appendLine("(none)")
                appendLine()
                appendLine("[RECENT_MILESTONES]")
                val milestones = milestoneRows.toList()
                (if (mode == DiagnosticExportMode.COMPACT) milestones.takeLast(60) else milestones).forEach { appendLine(it) }
                if (milestones.isEmpty()) appendLine("(none)")
                // A persisted log tail is appended below. Don't print the in-memory
                // stream as well when it would duplicate that same session.
                if (mode == DiagnosticExportMode.DETAILED && includeRecentEventStream && !hasPersistedLogData) {
                    appendLine()
                    appendLine("[RECENT_EVENT_STREAM]")
                    recentRows.forEach { appendLine(it) }
                }
            }
        }
        var report = enforceUtf8ByteLimit(raw, mode.maxBytes)
        if (mode == DiagnosticExportMode.DETAILED) {
            val currentBytes = report.toByteArray(Charsets.UTF_8).size
            val tailBudget = (mode.maxBytes - currentBytes - 2_048).coerceAtLeast(0).coerceAtMost(256 * 1024)
            if (tailBudget > 4_096) {
                val files = directory?.listFiles()
                    ?.filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".log") }
                    ?.sortedBy { it.lastModified() }
                    .orEmpty()
                val tail = readTailBounded(files, tailBudget)
                if (tail.isNotBlank()) {
                    report = enforceUtf8ByteLimit(report + "\n[PERSISTED_LOG_TAIL]\n" + tail, mode.maxBytes)
                }
            }
        }
        return report
    }

    private fun readTailBounded(files: List<File>, maxBytes: Int): String {
        if (files.isEmpty() || maxBytes <= 0) return ""
        val chunks = ArrayList<String>()
        var remaining = maxBytes
        for (file in files.asReversed()) {
            if (remaining <= 0) break
            val fileLength = file.length().coerceAtLeast(0L)
            val requested = minOf(fileLength, remaining.toLong()).toInt()
            if (requested <= 0) continue
            runCatching {
                val bytes = ByteArray(requested)
                FileInputStream(file).use { input ->
                    var skipped = 0L
                    val targetSkip = fileLength - requested
                    while (skipped < targetSkip) {
                        val count = input.skip(targetSkip - skipped)
                        if (count <= 0L) break
                        skipped += count
                    }
                    var read = 0
                    while (read < requested) {
                        val count = input.read(bytes, read, requested - read)
                        if (count < 0) break
                        read += count
                    }
                    if (read > 0) {
                        var begin = 0
                        if (skipped > 0) {
                            var newline = -1
                            for (index in 0 until read) {
                                if (bytes[index] == '\n'.code.toByte()) {
                                    newline = index
                                    break
                                }
                            }
                            if (newline >= 0) begin = newline + 1
                        }
                        if (begin < read) {
                            chunks.add(0, String(bytes, begin, read - begin, Charsets.UTF_8))
                            remaining -= (read - begin)
                        }
                    }
                }
            }
        }
        return chunks.joinToString("\n")
    }

    internal fun enforceUtf8ByteLimit(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        val notice = "\n...[report capped at " + maxBytes + " UTF-8 bytes]...\n"
        val budget = (maxBytes - notice.toByteArray(Charsets.UTF_8).size).coerceAtLeast(0)
        val headBudget = budget * 2 / 3
        val tailBudget = budget - headBudget
        return utf8Prefix(text, headBudget) + notice + utf8Suffix(text, tailBudget)
    }

    private fun utf8Prefix(text: String, maxBytes: Int): String {
        val out = StringBuilder()
        var used = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val chars = Character.charCount(cp)
            val bytes = when { cp <= 0x7f -> 1; cp <= 0x7ff -> 2; cp <= 0xffff -> 3; else -> 4 }
            if (used + bytes > maxBytes) break
            out.appendCodePoint(cp)
            used += bytes
            i += chars
        }
        return out.toString()
    }

    private fun utf8Suffix(text: String, maxBytes: Int): String {
        val out = StringBuilder()
        var used = 0
        var i = text.length
        while (i > 0) {
            val cp = text.codePointBefore(i)
            val chars = Character.charCount(cp)
            val bytes = when { cp <= 0x7f -> 1; cp <= 0x7ff -> 2; cp <= 0xffff -> 3; else -> 4 }
            if (used + bytes > maxBytes) break
            out.insert(0, String(Character.toChars(cp)))
            used += bytes
            i -= chars
        }
        return out.toString()
    }

    fun recordThrowable(stage: String, error: Throwable) {
        record(stage + "; exception=" + error.javaClass.name +
            "; message=" + (error.message ?: "") +
            "\nSTACKTRACE_BEGIN\n" + Log.getStackTraceString(error) + "\nSTACKTRACE_END")
    }

    /**
     * Redacts credential-shaped fields and signed URL values while keeping useful
     * non-secret fields such as media quality and numeric expiry timestamps.
     */
    internal fun sanitizeDiagnosticMessage(message: String): String {
        val jsonSecret = Regex(
            """(?i)("(?:authorization|proxy-authorization|cookie|set-cookie|access_token|refresh_token|token|secret|password|api[_-]?key|aes[_-]?key|content[_-]?key|key_material|signature|x-signature|x-oss-signature|x-tos-signature|n80[_-]?tk|klink[_-]?egdi|gear[_-]?des[_-]?key|spade_a|kid|x-argus|x-ladon|x-gorgon|x-khronos|x-ss-stub|x-helios|x-medusa|device[_-]?id|install[_-]?id|device[_-]?id[_-]?str|install[_-]?id[_-]?str|session[_-]?id|request[_-]?ip|x-response-cinfo|passport)"\s*:\s*")((?:\\.|[^"\\])*)(")"""
        )
        val headerSecret = Regex(
            """(?im)(^|[;\n]\s*)(authorization|proxy-authorization|cookie|set-cookie|x-bxg-capability|x-argus|x-ladon|x-gorgon|x-khronos|x-ss-stub|x-helios|x-medusa|x-request-ip|x-response-cinfo)\s*:\s*([^\r\n;]+)"""
        )
        val querySecret = Regex(
            """(?i)([?&](?:access_token|refresh_token|token|password|passwd|secret|api[_-]?key|sign|sig|signature|x-signature|x-oss-signature|x-tos-signature|n80[_-]?tk|klink[_-]?egdi|x-argus|x-ladon|x-gorgon|x-khronos|x-ss-stub|x-bogus|gear[_-]?des[_-]?key|spade_a|kid|authorization|cookie|session[_-]?id|device[_-]?id|install[_-]?id|device[_-]?id[_-]?str|install[_-]?id[_-]?str|request[_-]?id|request[_-]?ip|passport|auth)=)(?!\[REDACTED\])[^&#\s,;\x22'<>}\]]+"""
        )
        return querySecret.replace(
            headerSecret.replace(
                jsonSecret.replace(message) { match ->
                    match.groupValues[1] + "[REDACTED]" + match.groupValues[3]
                }
            ) { match ->
                match.groupValues[1] + match.groupValues[2] + ": [REDACTED]"
            }
        ) { match ->
            match.groupValues[1] + "[REDACTED]"
        }
    }

    internal fun sanitizePlaybackSnapshot(snapshot: String): String =
        DiagnosticPayloadSummary.boundText(
            DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(snapshot)),
            8 * 1024
        )

    /** Emits bounded, redacted JSON summaries; never writes raw large payloads. */
    fun formatJsonForLog(raw: String): String = DiagnosticPayloadSummary.summarizeJson(raw)

    fun redactHeaderValue(name: String, value: String): String =
        if (DiagnosticPayloadSummary.isSensitiveKey(name)) "[REDACTED]"
        else DiagnosticPayloadSummary.sanitizeText(value)

    private fun redactValue(value: Any?, key: String): Any? {
        if (isSensitiveKey(key)) return "[REDACTED]"
        return when (value) {
            is JSONObject -> JSONObject().apply {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val child = keys.next()
                    put(child, redactValue(value.opt(child), child))
                }
            }
            is JSONArray -> JSONArray().apply {
                for (i in 0 until value.length()) put(redactValue(value.opt(i), key))
            }
            JSONObject.NULL -> JSONObject.NULL
            else -> value
        }
    }

    private fun isSensitiveKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).replace("-", "").replace("_", "")
        return normalized.contains("authorization") || normalized.contains("cookie") ||
            normalized.contains("token") || normalized.contains("secret") ||
            normalized.contains("signature") || normalized.contains("accesskey") ||
            normalized.contains("contentkey") || normalized.contains("aeskey") ||
            normalized.contains("keymaterial") || normalized == "key" ||
            normalized.contains("xssstub") || normalized.contains("xhelios") ||
            normalized.contains("xmedusa") || normalized.contains("klinkegdi") ||
            normalized.contains("n80tk") || normalized.endsWith("idstr") ||
            normalized.contains("requestip") || normalized.contains("responsecinfo") ||
            normalized.contains("passport")
    }

    private fun redactText(raw: String): String {
        val credential = Regex("(?i)(authorization|proxy-authorization|cookie|set-cookie|access_token|refresh_token|token|signature|x-ss-stub|api_key)=([^&\\\\s,;]+)")
        return credential.replace(raw) { match -> match.groupValues[1] + "=[REDACTED]" }
    }

    private fun segmentFile(index: Int): File {
        val dir = directory ?: File(appContext?.filesDir ?: File("."), "diagnostics/sessions")
        return File(dir, sessionPrefix + "-" + index.toString().padStart(3, '0') + ".log")
    }

    private fun appendRecord(row: String) {
        val dir = directory ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            var target = activeFile ?: segmentFile(activeSegment).also { activeFile = it }
            val bytes = (row + "\n").toByteArray(Charsets.UTF_8)
            var rotated = false
            if (target.exists() && target.length() > 0L &&
                target.length() + bytes.size.toLong() > SEGMENT_LIMIT_BYTES) {
                activeSegment += 1
                target = segmentFile(activeSegment)
                activeFile = target
                rotated = true
            }
            // One complete record is always written as one record, even if it is >8 MiB.
            FileOutputStream(target, true).use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            if (rotated) pruneSegments(dir)
        }.onFailure { Log.e("BeixiaoguoDiag", "Failed writing diagnostic record", it) }
    }

    private fun pruneSegments(dir: File) {
        val files = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".log") }
            ?.sortedBy { it.name }
            ?: return
        if (files.size > MAX_SEGMENTS) files.take(files.size - MAX_SEGMENTS).forEach { runCatching { it.delete() } }
    }

    suspend fun flush(timeoutMs: Long = 15_000L): Boolean = withContext(Dispatchers.IO) {
        val barrier = CountDownLatch(1)
        return@withContext try {
            writer.execute { barrier.countDown() }
            barrier.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun exportToDownloads(
        context: Context,
        playbackSnapshot: String = "",
        mode: DiagnosticExportMode = DiagnosticExportMode.COMPACT,
        uiSnapshot: String = "",
    ): ExportResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        flush()
        val report = buildReport(app, mode, playbackSnapshot, uiSnapshot, includeRecentEventStream = false)
        val payload = report.toByteArray(Charsets.UTF_8)
        val name = "Beixiaoguo-Debug-" + mode.id + "-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".txt"
        fun writeExport(output: OutputStream) { output.write(payload); output.flush() }

        var mediaUri: android.net.Uri? = null
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Beixiaoguo")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                mediaUri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore Downloads insert returned null")
                app.contentResolver.openOutputStream(mediaUri!!, "w")?.use { writeExport(it) }
                    ?: throw IllegalStateException("MediaStore Downloads output stream is null")
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                app.contentResolver.update(mediaUri!!, publish, null, null)
                return@withContext ExportResult("Downloads/Beixiaoguo/" + name, mediaUri.toString(), true, payload.size.toLong())
            } catch (error: Throwable) {
                mediaUri?.let { runCatching { app.contentResolver.delete(it, null, null) } }
                recordThrowable("diagnostic_export_public_downloads_failed", error)
            }
        }
        val external = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "Beixiaoguo") }
        val fallback = external?.takeIf { (it.exists() || it.mkdirs()) && it.isDirectory }
            ?: File(app.filesDir, "diagnostics/exports").apply { mkdirs() }
        val target = File(fallback, name)
        FileOutputStream(target).use { writeExport(it) }
        ExportResult(target.absolutePath, null, false, payload.size.toLong())
    }

    private fun coreSourceSha(context: Context): String = runCatching {
        context.assets.open("CORE_BUILD_PROVENANCE.txt").bufferedReader().useLines { lines ->
            lines.firstOrNull { it.startsWith("core_source_sha=") }?.substringAfter('=')
        }
    }.getOrNull().orEmpty().ifBlank { "unknown" }

    private fun buildHeader(context: Context, playbackSnapshot: String, files: List<File>): String =
        buildString {
            appendLine("=== BEIXIAOGUO DIAGNOSTIC REPORT v1 ===")
            appendLine("BEIXIAOGUO ANDROID — FULL DEBUG DIAGNOSTIC EXPORT")
            appendLine("GeneratedAt=" + SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date()))
            appendLine("Package=" + context.packageName)
            val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            if (packageInfo != null) {
                val versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
                appendLine("AppVersion=" + packageInfo.versionName + " (" + versionCode + ")")
            }
            appendLine("Device=" + Build.MANUFACTURER + " " + Build.MODEL)
            appendLine("AndroidRelease=" + Build.VERSION.RELEASE + "; API=" + Build.VERSION.SDK_INT)
            appendLine("SupportedAbis=" + Build.SUPPORTED_ABIS.joinToString(","))
            val metrics = context.resources.displayMetrics
            appendLine("Display=" + metrics.widthPixels + "x" + metrics.heightPixels +
                "; densityDpi=" + metrics.densityDpi)
            appendLine("RuntimeHeap maxBytes=" + Runtime.getRuntime().maxMemory())
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (activityManager != null) {
                val memory = ActivityManager.MemoryInfo()
                activityManager.getMemoryInfo(memory)
                appendLine("SystemMemory availableBytes=" + memory.availMem + "; lowMemory=" + memory.lowMemory)
            }
            appendLine("CoreSourceSHA=" + coreSourceSha(context) + "; ABI=1")
            appendLine("DecoderSummary=" + DecoderCapabilities.summary())
            appendLine("LoggerSession=" + sessionPrefix + "; ProcessId=" + Process.myPid())
            appendLine("RetainedSegments=" + files.size)
            files.forEach { appendLine("Segment=" + it.name + "; bytes=" + it.length()) }
            appendLine("PlaybackSnapshot_BEGIN")
            appendLine(sanitizePlaybackSnapshot(playbackSnapshot))
            appendLine("PlaybackSnapshot_END")
            appendLine()
            appendLine("PRIVACY / HANDLING")
            appendLine("This file records playback stages, state transitions, errors and bounded payload summaries.")
            appendLine("Large JSON is summarized by structure/counts, byte length and SHA-256. Media bytes are omitted. Signed query parameters and credential-shaped fields are redacted where recognized.")
            appendLine("Keep this file private. Do not post it publicly. Share only with the project maintainer for debugging.")
            appendLine()
            appendLine("===== PERSISTED EVENT LOGS =====")
        }

    fun currentDirectoryPath(): String = directory?.absolutePath.orEmpty()
}
