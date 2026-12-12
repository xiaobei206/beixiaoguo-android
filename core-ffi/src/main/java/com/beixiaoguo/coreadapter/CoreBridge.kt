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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Core builds and validates service requests; this adapter only performs raw HTTP exchange. */
class AndroidHttpHostCallbacks : BeixiaoguoHostCallbacks {
    private val active = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private val closed = AtomicBoolean(false)

    override fun exchange(requestJSON: String): String {
        check(!closed.get()) { "HTTP adapter is closed" }
        val request = JSONObject(requestJSON)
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
            val encodedBody = request.optString("body_base64", "")
            if (encodedBody.isNotEmpty() && encodedBody != "null") {
                val body = Base64.decode(encodedBody, Base64.DEFAULT)
                val maxRequest = request.optInt("max_request_body_bytes", 3 * 1024 * 1024)
                    .coerceIn(0, 3 * 1024 * 1024)
                if (body.size > maxRequest) throw IOException("Request body exceeds Core limit")
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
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
            return JSONObject()
                .put("status", status)
                // Redirects are disabled; Core independently rejects a changed final URL.
                .put("final_url", rawUrl)
                .put("headers", responseHeaders)
                .put("body_base64", Base64.encodeToString(body, Base64.NO_WRAP))
                .toString()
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
        return BeixiaoguoClient.newClient(device.toString(), "", AndroidHttpHostCallbacks())
    }

    fun closeForTests() {
        synchronized(this) {
            runCatching { instance?.close() }
            instance = null
        }
    }
}
