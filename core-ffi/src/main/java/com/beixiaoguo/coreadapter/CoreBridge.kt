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
        try {
            val requestHeadersForLog = request.optJSONArray("headers") ?: JSONArray()
            val safeHeaders = JSONArray()
            for (i in 0 until requestHeadersForLog.length()) {
                val pair = requestHeadersForLog.optJSONArray(i) ?: continue
                if (pair.length() < 2) continue
                val headerName = pair.optString(0)
                safeHeaders.put(JSONArray().put(headerName).put(redactHeaderValue(headerName, pair.optString(1))))
            }
            val bodyValue = request.opt("body_base64")
            val requestBodyForLog = decodeRequestBody(
                method = connection.requestMethod,
                encodedBody = bodyValue as? String,
                bodyIsJsonNull = request.isNull("body_base64")
            )
            diagnosticSink?.invoke("HTTP_REQUEST method=" + connection.requestMethod +
                "; url=" + rawUrl + "; timeoutMs=" + timeout + "; maxResponseBytes=" + maxResponse +
                "; headers=" + safeHeaders + "; bodyBytes=" + requestBodyForLog.size +
                "; bodySha256=" + sha256(requestBodyForLog) +
                "; body=" + if (requestBodyForLog.isEmpty()) "<empty>" else
                    formatJsonForLog(String(requestBodyForLog, Charsets.UTF_8)))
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
                connection.outputStream.use { it.write(requestBodyForLog) }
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
            val safeResponseHeaders = JSONArray()
            connection.headerFields.forEach { (name, values) ->
                if (name != null && values != null) values.filterNotNull().forEach { value ->
                    safeResponseHeaders.put(JSONArray().put(name).put(redactHeaderValue(name, value)))
                }
            }
            val contentType = connection.contentType.orEmpty()
            val responseText = String(body, Charsets.UTF_8)
            val trimmedBody = responseText.trimStart()
            val responseBodyLog = if (trimmedBody.startsWith("{") || trimmedBody.startsWith("[")) {
                formatJsonForLog(responseText)
            } else if (responseText.none { it == '\u0000' } && body.size <= 1_048_576) {
                responseText
            } else {
                "<non-text-or-large-body; firstBytesBase64=" +
                    Base64.encodeToString(body.copyOfRange(0, minOf(body.size, 256)), Base64.NO_WRAP) + ">"
            }
            diagnosticSink?.invoke("HTTP_RESPONSE status=" + status +
                "; elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - startedAt) +
                "; url=" + rawUrl + "; contentType=" + contentType +
                "; bytes=" + body.size + "; bodySha256=" + sha256(body) +
                "; headers=" + safeResponseHeaders + "; body=" + responseBodyLog)
            return JSONObject()
                .put("status", status)
                // Redirects are disabled; Core independently rejects a changed final URL.
                .put("final_url", rawUrl)
                .put("headers", responseHeaders)
                .put("body_base64", Base64.encodeToString(body, Base64.NO_WRAP))
                .toString()
        } catch (error: Throwable) {
            diagnosticSink?.invoke("HTTP_EXCEPTION url=" + rawUrl +
                "; elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - startedAt) +
                "; type=" + error.javaClass.name + "; message=" + error.message +
                "\n" + android.util.Log.getStackTraceString(error))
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

    private fun redactHeaderValue(name: String, value: String): String {
        val key = name.lowercase().replace("-", "").replace("_", "")
        return if (key.contains("authorization") || key.contains("cookie") ||
            key.contains("token") || key.contains("secret") || key.contains("signature") ||
            key == "xssstub" || key.contains("apikey")) "[REDACTED]" else value
    }

    private fun formatJsonForLog(raw: String): String {
        fun sensitive(key: String): Boolean {
            val normalized = key.lowercase().replace("-", "").replace("_", "")
            return normalized.contains("authorization") || normalized.contains("cookie") ||
                normalized.contains("token") || normalized.contains("secret") ||
                normalized.contains("signature") || normalized.contains("accesskey") ||
                normalized.contains("contentkey") || normalized.contains("aeskey") ||
                normalized.contains("keymaterial") || normalized == "key" ||
                normalized.contains("xssstub") || normalized.contains("passport")
        }
        fun redact(value: Any?, key: String = ""): Any? {
            if (sensitive(key)) return "[REDACTED]"
            return when (value) {
                is JSONObject -> JSONObject().apply {
                    val iterator = value.keys()
                    while (iterator.hasNext()) {
                        val childKey = iterator.next()
                        put(childKey, redact(value.opt(childKey), childKey))
                    }
                }
                is JSONArray -> JSONArray().apply {
                    for (index in 0 until value.length()) put(redact(value.opt(index), key))
                }
                JSONObject.NULL -> JSONObject.NULL
                else -> value
            }
        }
        val text = raw.trim()
        return runCatching {
            when {
                text.startsWith("{") -> redact(JSONObject(text)).toString()
                text.startsWith("[") -> redact(JSONArray(text)).toString()
                else -> raw.replace(
                    Regex("(?i)(authorization|proxy-authorization|cookie|set-cookie|access_token|refresh_token|token|signature|x-ss-stub|api_key)=([^&\\s,;]+)")
                ) { it.groupValues[1] + "=[REDACTED]" }
            }
        }.getOrElse { raw }
    }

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

    fun closeForTests() {
        synchronized(this) {
            runCatching { instance?.close() }
            instance = null
        }
    }
}
