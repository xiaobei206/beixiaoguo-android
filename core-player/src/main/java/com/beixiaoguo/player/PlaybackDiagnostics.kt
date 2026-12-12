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

/**
 * Verbose local-only diagnostic journal.
 *
 * Each event is appended and closed on a serial IO executor. Large events are never
 * substring-truncated: a record may occupy its own segment when it exceeds the
 * normal segment size. Export streams segment files directly to avoid building a
 * potentially very large String in memory.
 */
object PlaybackDiagnostics {
    private const val SEGMENT_LIMIT_BYTES = 8L * 1024L * 1024L
    private const val MAX_SEGMENTS = 24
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
            appendLine("Core: beixiaoguo-core-rust v1.0.0 / ABI 1")
            appendLine("PersistentDirectory=" + currentDirectoryPath())
            appendLine("Recent in-memory events (latest " + MEMORY_ROWS + " max)")
            recentRows.forEach { appendLine(it) }
        }
    }

    fun record(message: String) {
        val safeMessage = sanitizeDiagnosticMessage(message)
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
     * Redacts credential-shaped fields inside prefixed Core JSON/log records while
     * preserving signed media URL parameters such as x-signature and x-expires.
     */
    internal fun sanitizeDiagnosticMessage(message: String): String {
        val jsonSecret = Regex(
            """(?i)("(?:authorization|proxy-authorization|cookie|set-cookie|access_token|refresh_token|token|secret|password|api[_-]?key|aes[_-]?key|content[_-]?key|key_material|x-ss-stub|passport)"\\s*:\\s*")((?:\\\\.|[^"\\\\])*)(")"""
        )
        val headerSecret = Regex(
            """(?im)(^|[;\\n]\\s*)(authorization|proxy-authorization|cookie|set-cookie|x-bxg-capability)\\s*:\\s*([^\\r\\n;]+)"""
        )
        val querySecret = Regex(
            """(?i)([?&](?:access_token|refresh_token|token|password|secret|api_key)=)[^&#\\s,;]+"""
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

    /** Redacts credential-shaped JSON fields but intentionally keeps media URLs/query strings. */
    fun formatJsonForLog(raw: String): String {
        return runCatching {
            val trimmed = raw.trim()
            when {
                trimmed.startsWith("{") -> redactValue(JSONObject(trimmed), "").toString()
                trimmed.startsWith("[") -> redactValue(JSONArray(trimmed), "").toString()
                else -> redactText(raw)
            }
        }.getOrElse { redactText(raw) }
    }

    fun redactHeaderValue(name: String, value: String): String {
        val key = name.lowercase(Locale.ROOT).replace("-", "").replace("_", "")
        return if (key.contains("authorization") || key.contains("cookie") ||
            key.contains("token") || key.contains("secret") || key.contains("signature") ||
            key == "xssstub" || key.contains("apikey")) "[REDACTED]" else value
    }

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
            normalized.contains("xssstub") || normalized.contains("passport")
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

    private fun buildHeader(context: Context, playbackSnapshot: String, files: List<File>): String =
        buildString {
            appendLine("BEIXIAOGUO ANDROID — FULL DEBUG DIAGNOSTIC EXPORT")
            appendLine("GeneratedAt=" + SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date()))
            appendLine("Package=" + context.packageName)
            val packageInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            if (packageInfo != null) {
                val versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
                appendLine("AppVersion=" + packageInfo.versionName + " (" + versionCode + ")")
            }
            appendLine("Device=" + Build.MANUFACTURER + " " + Build.MODEL)
            appendLine("Brand=" + Build.BRAND + "; Product=" + Build.PRODUCT + "; DeviceName=" + Build.DEVICE)
            appendLine("BuildDisplay=" + Build.DISPLAY)
            appendLine("BuildFingerprint=" + Build.FINGERPRINT)
            appendLine("BuildId=" + Build.ID + "; Incremental=" + Build.VERSION.INCREMENTAL)
            appendLine("AndroidRelease=" + Build.VERSION.RELEASE + "; API=" + Build.VERSION.SDK_INT)
            appendLine("SupportedAbis=" + Build.SUPPORTED_ABIS.joinToString(","))
            val metrics = context.resources.displayMetrics
            appendLine("DisplayMetrics=" + metrics.widthPixels + "x" + metrics.heightPixels +
                "; density=" + metrics.density + "; densityDpi=" + metrics.densityDpi)
            appendLine("RuntimeMemory total=" + Runtime.getRuntime().totalMemory() +
                "; free=" + Runtime.getRuntime().freeMemory() +
                "; max=" + Runtime.getRuntime().maxMemory())
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (activityManager != null) {
                val memory = ActivityManager.MemoryInfo()
                activityManager.getMemoryInfo(memory)
                appendLine("SystemMemory total=" + memory.totalMem + "; available=" + memory.availMem +
                    "; threshold=" + memory.threshold + "; lowMemory=" + memory.lowMemory)
            }
            runCatching {
                val stats = StatFs(context.filesDir.absolutePath)
                appendLine("AppStorage totalBytes=" + stats.totalBytes + "; availableBytes=" + stats.availableBytes)
            }
            runCatching {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val info = ActivityManager.RunningAppProcessInfo()
                ActivityManager.getMyMemoryState(info)
                appendLine("Process importance=" + info.importance + "; reason=" + info.importanceReasonCode)
            }
            appendLine("Core=beixiaoguo-core-rust v1.0.0 / ABI 1")
            appendLine("DecoderCapabilities_BEGIN")
            appendLine(DecoderCapabilities.report())
            appendLine("DecoderCapabilities_END")
            appendLine("LoggerSession=" + sessionPrefix + "; ProcessId=" + Process.myPid())
            appendLine("RetainedSegments=" + files.size)
            files.forEach { appendLine("Segment=" + it.name + "; bytes=" + it.length()) }
            appendLine("PlaybackSnapshot_BEGIN")
            appendLine(playbackSnapshot)
            appendLine("PlaybackSnapshot_END")
            appendLine()
            appendLine("PRIVACY / HANDLING")
            appendLine("This file is intentionally verbose and may contain full media URLs and signed query values, work/episode IDs, titles, catalog JSON, Core responses and exception traces.")
            appendLine("Authorization, Cookie, Set-Cookie, token, secret and key-shaped JSON fields are redacted where recognized; signed URLs may still be sensitive and may expire or grant temporary access.")
            appendLine("Keep this file private. Do not post it publicly. Share only with the project maintainer for debugging.")
            appendLine()
            appendLine("===== PERSISTED EVENT LOGS =====")
        }

    fun currentDirectoryPath(): String = directory?.absolutePath.orEmpty()
}
