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
object PlaybackDiagnostics {
    private const val SEGMENT_LIMIT_BYTES = 2L * 1024L * 1024L
    private const val MAX_SEGMENTS = 12
    // Leave room for timestamp, sequence, thread and separator fields in each event record.
    private const val MAX_EVENT_CHARS = 15 * 1024
    private const val MEMORY_ROWS = 200
    private const val MEMORY_ROW_MAX_CHARS = 4_096
    private const val MEMORY_TOTAL_MAX_CHARS = 262_144
    private val lock = Any()
    private val sequence = AtomicLong(0L)
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "bxg-diagnostics-writer").apply { isDaemon = true }
    }
    private val recentRows = ArrayDeque<String>()
    private var recentRowsCharCount = 0
    @Volatile private var appContext: Context? = null
    @Volatile private var sessionPrefix = "session-uninitialized"
    @Volatile private var activeSegment = 0
    @Volatile private var activeFile: File? = null
    @Volatile private var directory: File? = null

    data class ExportResult(
        val displayLocation: String,
        val uri: String?,
        val publicDownloads: Boolean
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

    /** Compact on-screen diagnostics compatibility for the TV debug dialog. */
    fun report(): String = synchronized(lock) {
        buildString {
            appendLine("Beixiaoguo Android playback diagnostics")
            appendLine("Device: " + Build.MANUFACTURER + " " + Build.MODEL)
            appendLine("Android API: " + Build.VERSION.SDK_INT)
            appendLine("Core: beixiaoguo-core-rust SHA=" + (appContext?.let { coreSourceSha(it) } ?: "unknown") + " / ABI 1")
            appendLine("Decoders: " + DecoderCapabilities.summary())
            appendLine("PersistentDirectory=" + currentDirectoryPath())
            appendLine("Recent in-memory events (latest " + MEMORY_ROWS + " max)")
            recentRows.forEach { appendLine(it) }
        }
    }

    fun record(message: String) {
        val safeMessage = DiagnosticPayloadSummary.boundText(
            DiagnosticPayloadSummary.sanitizeText(sanitizeDiagnosticMessage(message)),
            MAX_EVENT_CHARS
        )
        val now = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date())
        val row = now +
            " | elapsedRealtimeMs=" + android.os.SystemClock.elapsedRealtime() +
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

    suspend fun exportToDownloads(context: Context, playbackSnapshot: String = ""): ExportResult =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            flush()
            val files = directory?.listFiles()
                ?.filter { it.isFile && it.name.startsWith("session-") && it.name.endsWith(".log") }
                ?.sortedBy { it.name }
                ?: emptyList()
            val name = "Beixiaoguo-Debug-" +
                SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".txt"
            fun writeExport(output: OutputStream) {
                output.write(buildHeader(app, playbackSnapshot, files).toByteArray(Charsets.UTF_8))
                files.forEach { file ->
                    output.write(("\n===== LOG_SEGMENT_BEGIN " + file.name +
                        " bytes=" + file.length() + " =====\n").toByteArray(Charsets.UTF_8))
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                    output.write(("\n===== LOG_SEGMENT_END " + file.name + " =====\n").toByteArray(Charsets.UTF_8))
                }
                if (files.isEmpty()) {
                    output.write("No persistent session log files were found.\n".toByteArray(Charsets.UTF_8))
                }
                output.flush()
            }

            var mediaUri: android.net.Uri? = null
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(MediaStore.MediaColumns.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS + "/Beixiaoguo")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    mediaUri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore Downloads insert returned null")
                    app.contentResolver.openOutputStream(mediaUri!!, "w")?.use { writeExport(it) }
                        ?: throw IllegalStateException("MediaStore Downloads output stream is null")
                    val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    app.contentResolver.update(mediaUri!!, publish, null, null)
                    return@withContext ExportResult(
                        "Downloads/Beixiaoguo/" + name,
                        mediaUri.toString(),
                        true
                    )
                } catch (error: Throwable) {
                    mediaUri?.let { runCatching { app.contentResolver.delete(it, null, null) } }
                    recordThrowable("diagnostic_export_public_downloads_failed", error)
                }
            }

            val external = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?.let { File(it, "Beixiaoguo") }
            val fallback = external?.takeIf { (it.exists() || it.mkdirs()) && it.isDirectory }
                ?: File(app.filesDir, "diagnostics/exports").apply { mkdirs() }
            val target = File(fallback, name)
            FileOutputStream(target).use { writeExport(it) }
            ExportResult(target.absolutePath, null, false)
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
