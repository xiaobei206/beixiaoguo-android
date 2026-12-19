package com.beixiaoguo.player

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import com.beixiaoguo.core.BeixiaoguoClient
import com.beixiaoguo.coreadapter.DiagnosticPayloadSummary
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.WorkCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale

data class SelfCheckStep(
    val name: String,
    val status: String,
    val elapsedMs: Long,
    val detail: String,
)

data class SelfCheckOutcome(
    val steps: List<SelfCheckStep>,
    val summary: String,
    val formattedReport: String,
)

/**
 * Runs six read-only probes with stage-specific budgets so normal 2–5 second
 * Core catalogue operations are not misreported as failures. Each step reports
 * a timeout as WARN; blocking native calls may finish before coroutine cancellation is observed.
 */
object DiagnosticSelfCheck {
    private const val MAX_IMAGE_PROBE_BYTES = 512 * 1024
    private const val MAX_PROXY_RANGE_BYTES = 1024

    suspend fun run(
        context: Context,
        client: BeixiaoguoClient,
        repository: CoreCatalogRepository,
        onProgress: (String) -> Unit = {},
    ): SelfCheckOutcome = withContext(Dispatchers.IO) {
        suspend fun reportProgress(message: String) {
            withContext(Dispatchers.Main.immediate) { onProgress(message) }
        }
        val steps = mutableListOf<SelfCheckStep>()
        var sampleCard: WorkCard? = null
        var sampleCoverUrl = ""

        reportProgress("1/6 检查网络与 DNS…")
        steps += runStep("network_dns", 3_000L) {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = network?.let { cm.getNetworkCapabilities(it) }
                ?: return@runStep "FAIL" to "没有可用活动网络"
            val transports = buildList {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("WIFI")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("CELLULAR")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("ETHERNET")
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
            }.joinToString("+").ifBlank { "OTHER" }
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            (if (validated && internet) "PASS" else "WARN") to "transports=" + transports +
                " internet=" + internet + " validated=" + validated + " (DNS 将由封面直连探针验证)"
        }

        reportProgress("2/6 检查 Rust Core 匿名设备激活…")
        steps += runStep("core_device_activation", 8_000L) {
            val detail = repository.diagnosticActivateDevice()
            "PASS" to detail
        }

        reportProgress("3/6 探测推荐目录与封面字段…")
        steps += runStep("catalog_discover", 12_000L) {
            val page = repository.discoverPage("推荐", "")
            val cards = page.items
            sampleCard = cards.firstOrNull()
            sampleCoverUrl = cards.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
            val empty = cards.count { it.coverUrl.isBlank() }
            val http = cards.count { it.coverUrl.startsWith("http://", true) }
            val https = cards.count { it.coverUrl.startsWith("https://", true) }
            val heic = cards.count {
                val path = it.coverUrl.substringBefore('?').lowercase(Locale.ROOT)
                path.endsWith(".heic") || path.endsWith(".heif")
            }
            val state = when {
                cards.isEmpty() -> "FAIL"
                empty == cards.size || http > 0 -> "WARN"
                else -> "PASS"
            }
            state to "items=" + cards.size + " hasMore=" + page.hasMore + " covers(empty=" + empty +
                " http=" + http + " https=" + https + " heic=" + heic + ") sampleWorkId=" + (sampleCard?.id ?: "none")
        }

        reportProgress("4/6 实测封面 HTTP、魔数和解码…")
        steps += runStep("image_http_magic_decode", 10_000L) {
            if (sampleCoverUrl.isBlank()) return@runStep "FAIL" to "推荐目录没有非空 coverUrl；请检查 Core 字段映射"
            val scheme = sampleCoverUrl.substringBefore("://", if (sampleCoverUrl.isBlank()) "empty" else "other").lowercase(Locale.ROOT)
            val host = runCatching { URL(sampleCoverUrl).host }.getOrDefault("")
            val ext = sampleCoverUrl.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT).take(8)
            val primary = probeImageUrl(sampleCoverUrl)
            if (scheme == "http") {
                val httpsUrl = "https://" + sampleCoverUrl.substringAfter("://")
                val comparison = probeImageUrl(httpsUrl)
                val state = if (comparison.startsWith("OK")) "WARN" else "FAIL"
                state to "scheme=http host=" + host + " ext=" + ext + "; HTTP probe=" + primary + "; HTTPS comparison=" + comparison
            } else {
                val state = if (primary.startsWith("OK")) "PASS" else "FAIL"
                state to ("scheme=" + scheme + " host=" + host + " ext=" + ext + "; " + primary)
            }
        }

        reportProgress("5/6 实测详情、播放解析与 CENC 代理状态…")
        steps += runStep("detail_playback_proxy", 15_000L) {
            val card = sampleCard ?: return@runStep "SKIP" to "推荐目录无卡片"
            val detail = repository.detail(card)
            val episode = detail.episodes.firstOrNull { it.playable || !it.playabilityKnown }
                ?: return@runStep "FAIL" to "workId=" + card.id + " episodes=" + detail.episodes.size + " 无可解析分集"
            val proxyWasActiveBefore = isMediaProxyActive(runCatching { client.mediaProxyStatus() }.getOrDefault(""))
            var stopProxyAfterCheck = false
            try {
                val options = JSONObject().put("quality", "1080p")
                    .put("capabilities", DecoderCapabilities.jsonCapabilities()).toString()
                val raw = client.resolvePlayback(episode.id, options)
                val root = JSONObject(raw)
                val okFlag = root.optBoolean("success", root.optBoolean("ok", true))
                val outer = root.optJSONObject("data") ?: root
                val payload = outer.optJSONObject("data") ?: outer
                val playback = payload.optJSONObject("playback") ?: root.optJSONObject("playback")
                val selected = payload.optJSONObject("selected_stream") ?: root.optJSONObject("selected_stream")
                val protection = payload.optJSONObject("protection") ?: root.optJSONObject("protection")
                val streams = (playback?.optJSONArray("streams") ?: payload.optJSONArray("streams"))?.length() ?: 0
                val selectedUrl = selected?.optString("url").orEmpty()
                val selectedScheme = selectedUrl.substringBefore("://", if (selectedUrl.isBlank()) "empty" else "other")
                val selectedHost = runCatching { URL(selectedUrl).host }.getOrDefault("")
                val codec = selected?.optString("codec").orEmpty()
                val protected = protection?.optBoolean("selected_stream_protected", false)
                    ?: selected?.optBoolean("protected", false) ?: false
                val cencArmed = protection?.optBoolean("cenc_proxy_decryption_armed", false) ?: false
                val keyFailure = protection?.optJSONArray("cenc_key_failures")?.optJSONObject(0)?.optString("reason").orEmpty()

                var proxyActiveAfter = proxyWasActiveBefore
                var proxyRange = "SKIP(proxy already active; refusing to interrupt current playback)"
                if (!proxyWasActiveBefore && selectedUrl.isNotBlank() && !isLoopbackUrl(selectedUrl)) {
                    // Start a bounded loopback proxy specifically for this read-only health
                    // probe, then validate a single 1 KiB Range request against that URL.
                    // The finally block stops it even if the probe or later parsing fails.
                    val startedRaw = client.startMediaProxy(selectedUrl)
                    val startedRoot = JSONObject(startedRaw)
                    val started = startedRoot.optJSONObject("data") ?: startedRoot
                    proxyActiveAfter = started.optBoolean("active", startedRoot.optBoolean("active", false))
                    stopProxyAfterCheck = proxyActiveAfter
                    val loopbackUrl = listOf("url", "proxy_url", "proxyUrl", "local_url", "localUrl", "stream_url", "streamUrl")
                        .asSequence()
                        .map { key -> started.optString(key).ifBlank { startedRoot.optString(key) } }
                        .firstOrNull { it.isNotBlank() }
                    val headersObject = started.optJSONObject("headers")
                        ?: startedRoot.optJSONObject("headers")
                        ?: JSONObject()
                    val capability = headersObject.let { headers ->
                        val keys = headers.keys()
                        var value = ""
                        while (keys.hasNext()) {
                            val key = keys.next()
                            if (key.equals("X-BXG-Capability", ignoreCase = true)) value = headers.optString(key)
                        }
                        value
                    }
                    proxyRange = if (!proxyActiveAfter || loopbackUrl == null) {
                        "FAIL(proxy start returned no loopback URL)"
                    } else {
                        probeLoopbackRange(loopbackUrl, capability)
                    }
                } else if (!proxyWasActiveBefore && isLoopbackUrl(selectedUrl)) {
                    proxyActiveAfter = true
                    proxyRange = probeLoopbackRange(selectedUrl, capabilityHeader(selected, protection))
                } else if (!proxyWasActiveBefore) {
                    proxyRange = "SKIP(no selected stream URL to proxy)"
                }

                val state = when {
                    !okFlag || streams == 0 -> "FAIL"
                    protected && !cencArmed -> "FAIL"
                    protected && proxyActiveAfter && proxyRange.startsWith("FAIL") -> "FAIL"
                    selectedScheme.equals("http", true) && !isLoopbackUrl(selectedUrl) -> "WARN"
                    proxyRange.startsWith("WARN") -> "WARN"
                    proxyRange.startsWith("SKIP") -> "WARN"
                    else -> "PASS"
                }
                state to "workId=" + card.id + " episodes=" + detail.episodes.size + " episodeId=" + episode.id +
                    " ok=" + okFlag + " streams=" + streams + " scheme=" + selectedScheme + " host=" + selectedHost +
                    " codec=" + codec + " protected=" + protected + " cenc_proxy_decryption_armed=" + cencArmed +
                    " cenc_key_failures=" + keyFailure.ifBlank { "none" } +
                    " mediaProxyActive=" + proxyActiveAfter + " proxyRange=" + proxyRange
            } finally {
                // Do not tear down a proxy that was already active before the check (it may
                // belong to current playback). Stop only a proxy this health probe activated.
                if (!proxyWasActiveBefore &&
                    (stopProxyAfterCheck || isMediaProxyActive(runCatching { client.mediaProxyStatus() }.getOrDefault("")))) {
                    runCatching { client.stopMediaProxy() }
                        .onFailure { PlaybackDiagnostics.record("SELF_CHECK_PROXY_CLEANUP_FAILED type=" + it.javaClass.simpleName) }
                    PlaybackDiagnostics.record("SELF_CHECK_PROXY_CLEANUP stopped=true")
                }
            }
        }

        reportProgress("6/6 实测热搜与关键词搜索…")
        steps += runStep("search_hot_search", 10_000L) {
            val hot = repository.hotSearch()
            val page = repository.searchPage("总裁", "", 10)
            val empty = page.items.count { it.coverUrl.isBlank() }
            (if (page.items.isNotEmpty()) "PASS" else "WARN") to "hotTerms=" + hot.size +
                " searchItems=" + page.items.size + " hasMore=" + page.hasMore + " emptyCovers=" + empty
        }

        val pass = steps.count { it.status == "PASS" }
        val warn = steps.count { it.status == "WARN" }
        val fail = steps.count { it.status == "FAIL" }
        val skip = steps.count { it.status == "SKIP" }
        val summary = "PASS=" + pass + " WARN=" + warn + " FAIL=" + fail + " SKIP=" + skip
        val report = buildString {
            appendLine("SelfCheckSummary: " + summary)
            steps.forEach { step ->
                appendLine("- [" + step.status + "] " + step.name + " (" + step.elapsedMs + "ms): " +
                    DiagnosticPayloadSummary.sanitizeText(step.detail))
            }
        }.trimEnd()
        PlaybackDiagnostics.setSelfCheckReport(report, summary)
        SelfCheckOutcome(steps, summary, report)
    }

    private suspend fun runStep(
        name: String,
        timeoutMs: Long,
        block: suspend () -> Pair<String, String>,
    ): SelfCheckStep {
        val start = SystemClock.elapsedRealtime()
        return try {
            val result = withTimeoutOrNull(timeoutMs) { block() }
            if (result == null) {
                SelfCheckStep(name, "WARN", SystemClock.elapsedRealtime() - start,
                    "步骤超过 " + timeoutMs + "ms 预算，已取消等待")
            } else {
                SelfCheckStep(name, result.first, SystemClock.elapsedRealtime() - start, result.second.take(900))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            SelfCheckStep(name, "FAIL", SystemClock.elapsedRealtime() - start,
                (error.javaClass.simpleName + ": " + (error.message ?: "")).take(260))
        }
    }

    private fun isMediaProxyActive(rawStatus: String): Boolean = runCatching {
        val root = JSONObject(rawStatus)
        (root.optJSONObject("data") ?: root).optBoolean("active", root.optBoolean("active", false))
    }.getOrDefault(false)

    private fun isLoopbackUrl(rawUrl: String): Boolean {
        val host = runCatching { URL(rawUrl).host.lowercase(Locale.ROOT) }.getOrDefault("")
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }

    private fun findLoopbackUrl(rawStatus: String): String? {
        val pattern = Regex("""https?://(?:127\.0\.0\.1|localhost|\[::1\]):[0-9]{1,5}(?:/[^\s"']*)?""")
        return pattern.find(rawStatus)?.value?.trimEnd(',', ';', ')', ']')
    }

    private fun capabilityHeader(selected: JSONObject?, protection: JSONObject?): String {
        val direct = protection?.optString("proxy_capability").orEmpty()
        if (direct.isNotBlank()) return direct
        val headers = selected?.opt("headers")
        if (headers is JSONObject) {
            val keys = headers.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.equals("X-BXG-Capability", ignoreCase = true)) return headers.optString(key)
            }
        }
        if (headers is org.json.JSONArray) {
            for (index in 0 until headers.length()) {
                val pair = headers.optJSONArray(index) ?: continue
                if (pair.optString(0).equals("X-BXG-Capability", ignoreCase = true)) return pair.optString(1)
            }
        }
        return ""
    }

    private fun probeLoopbackRange(rawUrl: String, capability: String): String {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2_000
                readTimeout = 2_000
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-" + (MAX_PROXY_RANGE_BYTES - 1))
                setRequestProperty("User-Agent", "Beixiaoguo-Diagnostic/1")
                if (capability.isNotBlank()) setRequestProperty("X-BXG-Capability", capability)
            }
            val status = connection.responseCode
            val input = if (status >= 400) connection.errorStream else runCatching { connection.inputStream }.getOrNull()
            val readBytes = input?.use { stream ->
                val buffer = ByteArray(256)
                var total = 0
                while (total < MAX_PROXY_RANGE_BYTES) {
                    val count = stream.read(buffer, 0, minOf(buffer.size, MAX_PROXY_RANGE_BYTES - total))
                    if (count <= 0) break
                    total += count
                }
                total
            } ?: 0
            when {
                status == 206 && readBytes > 0 -> "PASS(HTTP=206;bytes=" + readBytes + ")"
                status in 200..299 && readBytes > 0 -> "WARN(HTTP=" + status + ";bytes=" + readBytes + ";range ignored)"
                else -> "FAIL(HTTP=" + status + ";bytes=" + readBytes + ")"
            }
        } catch (error: Throwable) {
            "FAIL(" + error.javaClass.simpleName + ":" + (error.message ?: "").take(100) + ")"
        } finally {
            connection?.disconnect()
        }
    }

    private fun probeImageUrl(rawUrl: String): String {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
                instanceFollowRedirects = true
                useCaches = false
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=0-" + (MAX_IMAGE_PROBE_BYTES - 1))
                setRequestProperty("User-Agent", "Beixiaoguo-Diagnostic/1")
            }
            val status = connection.responseCode
            val contentType = connection.contentType.orEmpty().substringBefore(';').trim()
            val finalUrl = connection.url
            val finalScheme = finalUrl.protocol.orEmpty().lowercase(Locale.ROOT)
            val finalHost = finalUrl.host.orEmpty().lowercase(Locale.ROOT)
            val original = URL(rawUrl)
            val redirected = finalUrl.toExternalForm() != original.toExternalForm()
            val redirectInfo = " finalScheme=" + finalScheme + " finalHost=" + finalHost + " redirected=" + redirected
            val stream = if (status >= 400) connection.errorStream else runCatching { connection.inputStream }.getOrNull()
            val bytes = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (total < MAX_IMAGE_PROBE_BYTES) {
                    val count = input.read(buffer, 0, minOf(buffer.size, MAX_IMAGE_PROBE_BYTES - total))
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
                output.toByteArray()
            } ?: ByteArray(0)
            val magic = bytes.take(12).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (status !in 200..299 || bytes.isEmpty()) {
                return "HTTP_" + status + " type=" + contentType + redirectInfo +
                    " bytes=" + bytes.size + " magic=" + magic
            }
            val decoded = decodeImage(bytes)
            if (decoded.startsWith("DECODED")) "OK http=" + status + " type=" + contentType + redirectInfo +
                " bytes=" + bytes.size + " magic=" + magic + " " + decoded
            else "DECODE_FAIL http=" + status + " type=" + contentType + redirectInfo +
                " bytes=" + bytes.size + " magic=" + magic + " " + decoded
        } catch (error: Throwable) {
            "ERR " + error.javaClass.simpleName + ":" + (error.message ?: "").take(160)
        } finally {
            connection?.disconnect()
        }
    }

    private fun decodeImage(bytes: ByteArray): String {
        if (Build.VERSION.SDK_INT >= 28) {
            val result = runCatching {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                val text = "DECODED(ImageDecoder=" + bitmap.width + "x" + bitmap.height + ")"
                bitmap.recycle()
                text
            }
            if (result.isSuccess) return result.getOrThrow()
        }
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            ?: return "BitmapFactory=null"
        val text = "DECODED(BitmapFactory=" + bitmap.width + "x" + bitmap.height + ")"
        bitmap.recycle()
        return text
    }
}
