package com.beixiaoguo.coreadapter

import android.content.Context
import android.os.Build
import android.util.Base64
import com.beixiaoguo.core.BeixiaoguoClient
import com.beixiaoguo.core.BeixiaoguoHostCallbacks
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Locale

internal data class CompactMediaRequestLogInfo(
    val host: String,
    val pathSha256: String,
    val range: String?
)

/**
 * Bounded diagnostic formatting. Media bytes and large catalogs are summarized rather than
 * decoded or copied into the persistent TXT journal.
 */
object DiagnosticPayloadSummary {
    private const val MAX_JSON_CHARS = 12_000
    private val querySecrets = Regex(
        """(?i)([?&](?:access_token|refresh_token|token|sign|sig|signature|x-signature|x-oss-signature|x-tos-signature|n80[_-]?tk|klink[_-]?egdi|x-argus|x-ladon|x-gorgon|x-khronos|x-ss-stub|x-bogus|authorization|cookie|password|passwd|secret|api[_-]?key|gear[_-]?des[_-]?key|spade_a|kid|device[_-]?id|install[_-]?id|device[_-]?id[_-]?str|install[_-]?id[_-]?str|iid|session[_-]?id|request[_-]?id|request[_-]?ip|passport|auth)=)(?!\[REDACTED\])[^&#\s,;\x22'<>}\]]+"""
    )
    private val headerSecrets = Regex(
        """(?im)(^|[;\n]\s*)(authorization|proxy-authorization|cookie|set-cookie|x-bxg-capability|x-argus|x-ladon|x-gorgon|x-khronos|x-ss-stub|x-helios|x-medusa|x-request-ip|x-response-cinfo)\s*:\s*([^\r\n;]+)"""
    )
    private val urls = Regex("""https?://[^\s;"'<>]+""")
    private val sensitiveKeys = setOf(
        "authorization", "proxyauthorization", "cookie", "setcookie", "token", "accesstoken",
        "refreshtoken", "sign", "sig", "signature", "xsignature", "xosssignature", "xtossignature",
        "xargus", "xladon", "xgorgon", "xkhronos", "xssstub", "xbogus", "password", "passwd",
        "secret", "apikey", "geardeskey", "spadea", "kid", "key", "aeskey", "contentkey",
        "keymaterial", "passport", "auth", "deviceid", "installid", "iid", "sessionid",
        "requestid", "requestip", "capability", "n80tk", "klinkegdi",
        "deviceidstr", "installidstr", "xhelios", "xmedusa", "xrequestip", "xresponsecinfo"
    )

    fun isSensitiveKey(name: String): Boolean {
        val key = name.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return key in sensitiveKeys || key.endsWith("signature") || key.contains("token") ||
            key.contains("argus") || key.contains("ladon") || key.contains("gorgon") ||
            key.contains("khronos") || key.contains("cookie") || key.contains("password") ||
            key.contains("secret") || key.contains("keymaterial") || key.contains("contentkey") ||
            key.contains("aeskey") || key.contains("capability") || key.contains("passport")
    }

    fun safeUrl(raw: String): String {
        val bounded = raw.take(8_192).substringBefore('#')
        val question = bounded.indexOf('?')
        val base = if (question < 0) bounded else bounded.substring(0, question)
        if (question < 0) return base.take(1_024)
        val query = bounded.substring(question + 1).split('&').take(32).mapNotNull { part ->
            if (part.isBlank()) return@mapNotNull null
            val at = part.indexOf('=')
            val key = if (at < 0) part else part.substring(0, at)
            val value = if (at < 0) "" else part.substring(at + 1)
            if (at < 0) key.take(80) else key.take(80) + "=" +
                (if (isSensitiveKey(key)) "[REDACTED]" else value.take(128))
        }.joinToString("&")
        return (base.take(1_024) + "?" + query).take(2_048)
    }

    internal fun compactMediaRequestInfo(rawUrl: String, headers: JSONArray): CompactMediaRequestLogInfo? {
        val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return null
        var range: String? = null
        for (index in 0 until headers.length()) {
            val pair = headers.optJSONArray(index) ?: continue
            if (pair.length() < 2 || !pair.optString(0).equals("range", ignoreCase = true)) continue
            range = pair.optString(1).take(128).takeIf { it.isNotBlank() }
            break
        }
        val path = parsed.path.orEmpty()
        val queryMime = parsed.query.orEmpty().split('&').any { part ->
            part.substringBefore('=').equals("mime_type", ignoreCase = true) &&
                part.substringAfter('=', "").contains("video", ignoreCase = true)
        }
        val extension = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mediaPath = path.contains("/video/", ignoreCase = true) ||
            path.contains("/audio/", ignoreCase = true) ||
            extension in setOf("mp4", "m4v", "m4s", "m3u8", "mpd", "ts", "aac", "webm")
        if (range.isNullOrBlank() && !queryMime && !mediaPath) return null
        return CompactMediaRequestLogInfo(
            host = parsed.host.lowercase(Locale.ROOT).take(128),
            pathSha256 = sha256(path.toByteArray(Charsets.UTF_8)).take(16),
            range = range
        )
    }

    fun sanitizeText(raw: String): String {
        var out = querySecrets.replace(raw) { it.groupValues[1] + "[REDACTED]" }
        out = headerSecrets.replace(out) { it.groupValues[1] + it.groupValues[2] + ": [REDACTED]" }
        return urls.replace(out) { safeUrl(it.value) }
    }

    fun boundText(raw: String, maxChars: Int = 16 * 1024): String {
        if (maxChars <= 0) return ""
        if (raw.length <= maxChars) return raw
        val bytes = raw.toByteArray(Charsets.UTF_8)
        val marker = "\n...[truncated; chars=${raw.length}; bytes=${bytes.size}; sha256=${sha256(bytes)}]...\n"
        val room = (maxChars - marker.length).coerceAtLeast(0)
        if (room == 0) return marker.take(maxChars)
        val head = room * 3 / 4
        return raw.take(head) + marker + raw.takeLast(room - head)
    }

    fun summarizeHttpBody(body: ByteArray, contentType: String): String {
        val type = contentType.substringBefore(';').trim().lowercase(Locale.ROOT).ifBlank { "unknown" }
        val head = body.take(256).toByteArray().toString(Charsets.UTF_8).trimStart()
        val looksJson = head.startsWith("{") || head.startsWith("[")
        val binaryMime = type.startsWith("video/") || type.startsWith("audio/") ||
            type.startsWith("image/") || type in setOf("application/octet-stream", "application/mp4")
        if (binaryMime || body.any { it == 0.toByte() } ||
            (body.size > 4 * 1024 && !(looksJson || type.contains("json") || type.endsWith("+json")))) {
            val firstHex = body.take(24).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            return "<body omitted; contentType=$type; bytes=${body.size}; sha256=${sha256(body)}; firstBytesHex=$firstHex>"
        }
        val text = body.toString(Charsets.UTF_8)
        return if (looksJson || type.contains("json") || type.endsWith("+json")) summarizeJson(text)
        else "text bytes=${body.size}; sha256=${sha256(body)}; preview=" + boundText(sanitizeText(text), 2_000)
    }

    fun summarizeJson(raw: String): String {
        val bytes = raw.toByteArray(Charsets.UTF_8)
        if (bytes.size > 128 * 1024) {
            // Do not build a second multi-megabyte JSONObject just to log a response
            // that the catalog parser is about to parse itself.
            val sampledKeys = Regex("\"([A-Za-z_][A-Za-z0-9_]{0,48})\"\\s*:")
                .findAll(raw.take(12 * 1024))
                .map { it.groupValues[1] }
                .distinct()
                .take(24)
                .joinToString(",")
            val fieldCounts = listOf("video_list", "video_data", "cell_data", "episode_list", "streams", "items")
                .mapNotNull { key ->
                    val count = countArrayElements(raw, key)
                    if (count > 0) key + "=" + count else null
                }
                .joinToString(",")
            return boundText(
                "json bytes=${bytes.size}; sha256=${sha256(bytes)}; largePayload=true; " +
                    "sampledKeys=[$sampledKeys]; collectionFieldOccurrences=[$fieldCounts]; body=omitted",
                MAX_JSON_CHARS
            )
        }
        val summary = runCatching {
            val trimmed = raw.trim()
            when {
                trimmed.startsWith("{") -> summarizeValue(JSONObject(trimmed), "", 0).toString()
                trimmed.startsWith("[") -> summarizeValue(JSONArray(trimmed), "", 0).toString()
                else -> boundText(sanitizeText(raw), 1_024)
            }
        }.getOrElse { boundText(sanitizeText(raw), 1_024) }
        return boundText("json bytes=${bytes.size}; sha256=${sha256(bytes)}; summary=$summary", MAX_JSON_CHARS)
    }

    private fun countArrayElements(raw: String, key: String): Int {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\\[")
        var total = 0
        for (match in pattern.findAll(raw).take(24)) {
            var depth = 0
            var inString = false
            var escaped = false
            var hasValue = false
            var count = 0
            var index = match.range.last + 1
            while (index < raw.length && count < 100_000) {
                val ch = raw[index]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == '"' -> inString = false
                    }
                    index++
                    continue
                }
                when (ch) {
                    '"' -> {
                        inString = true
                        if (depth == 0) hasValue = true
                    }
                    '{', '[' -> {
                        if (depth == 0) hasValue = true
                        depth++
                    }
                    '}', ']' -> {
                        if (ch == ']' && depth == 0) {
                            if (hasValue) count++
                            break
                        }
                        if (depth > 0) depth--
                    }
                    ',' -> if (depth == 0) {
                        if (hasValue) count++
                        hasValue = false
                    }
                    else -> if (depth == 0 && !ch.isWhitespace()) hasValue = true
                }
                index++
            }
            total = (total + count).coerceAtMost(100_000)
        }
        return total
    }

    private fun summarizeValue(value: Any?, key: String, depth: Int): Any? {
        if (isSensitiveKey(key)) return "[REDACTED]"
        if (value == null || value === JSONObject.NULL || value is Boolean || value is Number) return value
        if (depth >= 5) return when (value) {
            is JSONObject -> JSONObject().put("_type", "object").put("keys", value.length())
            is JSONArray -> JSONObject().put("_type", "array").put("count", value.length())
            is String -> JSONObject().put("_type", "string").put("chars", value.length)
            else -> value.toString().take(80)
        }
        return when (value) {
            is JSONObject -> JSONObject().apply {
                val keys = value.keys()
                var count = 0
                while (keys.hasNext() && count < 28) {
                    val child = keys.next()
                    put(child, summarizeValue(value.opt(child), child, depth + 1))
                    count++
                }
                if (value.length() > count) put("_omittedKeys", value.length() - count)
            }
            is JSONArray -> {
                if (value.length() > 8) {
                    val sample = JSONArray()
                    val samples = if (key.lowercase(Locale.ROOT) in setOf("video_list", "video_data", "cell_data", "episodes")) 1 else 2
                    for (i in 0 until minOf(samples, value.length())) sample.put(summarizeValue(value.opt(i), key, depth + 1))
                    JSONObject().put("_type", "array").put("count", value.length()).put("sample", sample)
                } else JSONArray().apply {
                    for (i in 0 until value.length()) put(summarizeValue(value.opt(i), key, depth + 1))
                }
            }
            is String -> {
                if (value.startsWith("https://", true) || value.startsWith("http://", true)) safeUrl(value)
                else if (value.length > 256) JSONObject()
                    .put("_type", "string").put("chars", value.length)
                    .put("sha256", sha256(value.toByteArray(Charsets.UTF_8)))
                    .put("preview", sanitizeText(value.take(96)))
                else sanitizeText(value)
            }
            else -> sanitizeText(value.toString()).take(256)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/**
 * Decodes only request bodies that the HTTP method is allowed to send.
 * A missing/JSON-null body is not the string "null" and GET/HEAD never carry a body.
 */
internal fun decodeRequestBody(method: String, encodedBody: String?, bodyIsJsonNull: Boolean): ByteArray {
    if (method.equals("GET", true) || method.equals("HEAD", true) || bodyIsJsonNull) {
        return ByteArray(0)
    }
    val encoded = encodedBody?.takeIf { it.isNotBlank() && it != "null" } ?: return ByteArray(0)
    return Base64.decode(encoded, Base64.DEFAULT)
}

/** Core builds and validates service requests; this adapter only performs raw HTTP exchange. */
class AndroidHttpHostCallbacks(private val diagnosticSink: ((String) -> Unit)? = null) : BeixiaoguoHostCallbacks {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    private fun isDiagnosticNoiseResponseHeader(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower == "via" ||
            lower == "x-agw-info" ||
            lower == "s-trace-info" ||
            lower == "x-dsa-trace-id" ||
            lower == "x-tt-trace-host" ||
            lower.startsWith("x-tt-trace-") ||
            lower.startsWith("x-dsa-trace-") ||
            (lower.startsWith("x-android-") && lower.endsWith("-millis"))
    }
    private val closed = AtomicBoolean(false)

    override fun exchange(requestJSON: String): String {
        check(!closed.get()) { "HTTP adapter is closed" }
        val request = JSONObject(requestJSON)
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val rawUrl = request.getString("url")
        val url = URL(rawUrl)
        require(url.protocol.equals("https", true) || url.protocol.equals("http", true)) {
            "Only HTTP(S) requests are supported"
        }
        val maxResponse = request.optLong("max_response_body_bytes", 8L * 1024 * 1024)
            .coerceIn(1L, 12L * 1024 * 1024).toInt()
        val timeout = request.optLong("timeout_ms", 15_000L).coerceIn(250L, 60_000L).toInt()
        val connection = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = timeout
            readTimeout = timeout
            requestMethod = request.optString("method", "GET").uppercase()
            useCaches = false
        }
        active.add(connection)
        var mediaRequestInfo: CompactMediaRequestLogInfo? = null
        try {
            val requestHeadersForLog = request.optJSONArray("headers") ?: JSONArray()
            val mediaInfo = DiagnosticPayloadSummary.compactMediaRequestInfo(rawUrl, requestHeadersForLog)
            mediaRequestInfo = mediaInfo
            val safeHeaders = JSONArray()
            if (mediaInfo == null) {
                for (i in 0 until requestHeadersForLog.length()) {
                    val pair = requestHeadersForLog.optJSONArray(i) ?: continue
                    if (pair.length() < 2) continue
                    val headerName = pair.optString(0)
                    safeHeaders.put(JSONArray().put(headerName).put(redactHeaderValue(headerName, pair.optString(1))))
                }
            }
            val bodyValue = request.opt("body_base64")
            val requestBodyForLog = decodeRequestBody(
                method = connection.requestMethod,
                encodedBody = bodyValue as? String,
                bodyIsJsonNull = request.isNull("body_base64")
            )
            if (mediaInfo != null) {
                diagnosticSink?.invoke("MEDIA_HTTP_REQUEST method=" + connection.requestMethod +
                    "; host=" + mediaInfo.host + "; pathSha256=" + mediaInfo.pathSha256 +
                    "; rangeRequest=" + mediaInfo.range.orEmpty().ifBlank { "none" } +
                    "; timeoutMs=" + timeout + "; maxResponseBytes=" + maxResponse +
                    "; headerCount=" + requestHeadersForLog.length() + "; bodyBytes=" + requestBodyForLog.size)
            } else {
                diagnosticSink?.invoke("HTTP_REQUEST method=" + connection.requestMethod +
                    "; url=" + DiagnosticPayloadSummary.safeUrl(rawUrl) + "; timeoutMs=" + timeout + "; maxResponseBytes=" + maxResponse +
                    "; headers=" + safeHeaders + "; bodyBytes=" + requestBodyForLog.size +
                    "; bodySha256=" + sha256(requestBodyForLog) +
                    "; body=" + if (requestBodyForLog.isEmpty()) "<empty>" else
                        DiagnosticPayloadSummary.summarizeHttpBody(requestBodyForLog, "application/json"))
            }
            val requestHeaders = request.optJSONArray("headers") ?: JSONArray()
            for (i in 0 until requestHeaders.length()) {
                val pair = requestHeaders.optJSONArray(i) ?: continue
                if (pair.length() < 2) continue
                val name = pair.optString(0)
                val value = pair.optString(1)
                if (name.isBlank() || name.contains('\r') || name.contains('\n')) continue
                if (name.equals("host", true) || name.equals("content-length", true) ||
                    name.equals("connection", true)) continue
                connection.setRequestProperty(name, value)
            }
            if (requestBodyForLog.isNotEmpty()) {
                val maxRequest = request.optInt("max_request_body_bytes", 3 * 1024 * 1024)
                    .coerceIn(0, 3 * 1024 * 1024)
                if (requestBodyForLog.size > maxRequest) throw IOException("Request body exceeds Core limit")
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(requestBodyForLog.size)
                connection.outputStream.use { it.write(requestBodyForLog) }
            } else if (connection.requestMethod == "POST" || connection.requestMethod == "PUT") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(0)
                connection.outputStream.use { }
            }
            val status = connection.responseCode
            val input = if (status >= 400) connection.errorStream
                else runCatching { connection.inputStream }.getOrNull()
            val body = input?.use { readBounded(it, maxResponse) } ?: ByteArray(0)
            val responseHeaders = JSONArray()
            connection.headerFields.forEach { (name, values) ->
                if (name != null && values != null) values.filterNotNull().forEach { value ->
                    responseHeaders.put(JSONArray().put(name).put(value))
                }
            }
            val contentType = connection.contentType.orEmpty()
            val responseMediaInfo = mediaRequestInfo
            if (responseMediaInfo != null) {
                val cacheStatus = listOf("X-Bdcdn-Cache-Status", "X-Response-Cache", "X-Cache")
                    .mapNotNull { name -> connection.getHeaderField(name)?.takeIf { it.isNotBlank() } }
                    .firstOrNull().orEmpty()
                diagnosticSink?.invoke("MEDIA_HTTP_RESPONSE status=" + status +
                    "; elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - startedAt) +
                    "; host=" + responseMediaInfo.host + "; pathSha256=" + responseMediaInfo.pathSha256 +
                    "; rangeRequest=" + responseMediaInfo.range.orEmpty().ifBlank { "none" } +
                    "; contentType=" + contentType.take(100) +
                    "; contentLength=" + connection.getHeaderField("Content-Length").orEmpty().take(32) +
                    "; contentRange=" + connection.getHeaderField("Content-Range").orEmpty().take(128) +
                    "; acceptRanges=" + connection.getHeaderField("Accept-Ranges").orEmpty().take(32) +
                    "; cache=" + DiagnosticPayloadSummary.sanitizeText(cacheStatus).take(128) +
                    "; bytes=" + body.size)
            } else {
                val safeResponseHeaders = JSONArray()
                connection.headerFields.forEach { (name, values) ->
                    // Keep the response headers returned to Rust unchanged; omit only noisy
                    // vendor trace/transport headers from the diagnostic log payload.
                    if (name != null && values != null && !isDiagnosticNoiseResponseHeader(name)) values.filterNotNull().forEach { value ->
                        safeResponseHeaders.put(JSONArray().put(name).put(redactHeaderValue(name, value)))
                    }
                }
                val responseBodyLog = DiagnosticPayloadSummary.summarizeHttpBody(body, contentType)
                diagnosticSink?.invoke("HTTP_RESPONSE status=" + status +
                    "; elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - startedAt) +
                    "; url=" + DiagnosticPayloadSummary.safeUrl(rawUrl) + "; contentType=" + contentType +
                    "; bytes=" + body.size + "; bodySha256=" + sha256(body) +
                    "; headers=" + safeResponseHeaders + "; body=" + responseBodyLog)
            }
            return JSONObject()
                .put("status", status)
                // Redirects are disabled; Core independently rejects a changed final URL.
                .put("final_url", rawUrl)
                .put("headers", responseHeaders)
                .put("body_base64", Base64.encodeToString(body, Base64.NO_WRAP))
                .toString()
        } catch (error: Throwable) {
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedAt
            val mediaInfo = mediaRequestInfo
            if (mediaInfo != null) {
                diagnosticSink?.invoke("MEDIA_HTTP_EXCEPTION method=" + connection.requestMethod +
                    "; host=" + mediaInfo.host + "; pathSha256=" + mediaInfo.pathSha256 +
                    "; rangeRequest=" + mediaInfo.range.orEmpty().ifBlank { "none" } +
                    "; elapsedMs=" + elapsedMs + "; type=" + error.javaClass.name +
                    "; message=" + DiagnosticPayloadSummary.sanitizeText(error.message.orEmpty()).take(512) +
                    "\n" + DiagnosticPayloadSummary.boundText(DiagnosticPayloadSummary.sanitizeText(android.util.Log.getStackTraceString(error)), 3_000))
            } else {
                diagnosticSink?.invoke("HTTP_EXCEPTION url=" + DiagnosticPayloadSummary.safeUrl(rawUrl) +
                    "; elapsedMs=" + elapsedMs +
                    "; type=" + error.javaClass.name + "; message=" + error.message +
                    "\n" + android.util.Log.getStackTraceString(error))
            }
            throw error
        } finally {
            active.remove(connection)
            connection.disconnect()
        }
    }

    // Core v1.0.0 has built-in V103 signing and registration-envelope encoding.
    override fun sign(signingJSON: String): String? = null
    override fun registrationEncode(encodingJSON: String): String? = null

    override fun cancelAll() {
        active.toList().forEach { runCatching { it.disconnect() } }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) cancelAll()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun redactHeaderValue(name: String, value: String): String =
        if (DiagnosticPayloadSummary.isSensitiveKey(name)) "[REDACTED]"
        else DiagnosticPayloadSummary.sanitizeText(value)

    private fun formatJsonForLog(raw: String): String = DiagnosticPayloadSummary.summarizeJson(raw)

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("Response body exceeds Core limit")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}

/** One Rust client per process: no parallel Go runtime. */
object CoreClientProvider {
    @Volatile private var instance: BeixiaoguoClient? = null
    @Volatile private var diagnosticSink: ((String) -> Unit)? = null

    fun setDiagnosticSink(sink: ((String) -> Unit)?) {
        diagnosticSink = sink
    }

    fun get(context: Context): BeixiaoguoClient {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }
    }

    private fun create(context: Context): BeixiaoguoClient {
        val metrics = context.resources.displayMetrics
        val device = JSONObject()
            .put("brand", Build.BRAND.ifBlank { "Android" })
            .put("model", Build.MODEL.ifBlank { "Unknown" })
            .put("os_version", Build.VERSION.RELEASE.orEmpty())
            .put("os_api", Build.VERSION.SDK_INT)
            .put("build", Build.DISPLAY.orEmpty())
            .put("rom_version", Build.VERSION.INCREMENTAL.orEmpty())
            .put("resolution", metrics.widthPixels.toString() + "*" + metrics.heightPixels)
            .put("dpi", metrics.densityDpi)
            .put("channel", "beixiaoguo-android")
        // The second argument is initial profile JSON (not a filesystem path); blank selects Core defaults.
        return BeixiaoguoClient.newClient(device.toString(), "", AndroidHttpHostCallbacks { message -> diagnosticSink?.invoke(message) })
    }

    /**
     * Rotate the anonymous device profile in-place while keeping the process-wide
     * Rust client handle valid for repositories and the playback engine.
     */
    fun resetAnonymousDevice(context: Context): Result<Unit> = runCatching {
        val client = get(context.applicationContext)
        diagnosticSink?.invoke("ANONYMOUS_DEVICE_RESET_BEGIN")
        client.replaceDeviceProfile()
        client.ensureActiveDevice()
        diagnosticSink?.invoke("ANONYMOUS_DEVICE_RESET_DONE")
        Unit
    }.onFailure { error ->
        diagnosticSink?.invoke("ANONYMOUS_DEVICE_RESET_FAILED type=" + error.javaClass.simpleName +
            "; message=" + (error.message ?: ""))
    }

    fun closeForTests() {
        synchronized(this) {
            runCatching { instance?.close() }
            instance = null
        }
    }
}
