package com.beixiaoguo.mobile

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class LatestRelease(
    val tagName: String,
    val versionName: String,
    val pageUrl: String,
    val publishedAt: String,
    val notes: String,
    val assets: List<String>,
    val isNewer: Boolean
)

internal object AppUpdater {
    private const val RELEASE_API = "https://api.github.com/repos/xiaobei206/beixiaoguo-android/releases/latest"
    private const val RELEASE_PAGE = "https://github.com/xiaobei206/beixiaoguo-android/releases/latest"

    suspend fun checkLatest(context: Context): LatestRelease = withContext(Dispatchers.IO) {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Beixiaoguo-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        val root = try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("GitHub 更新检查失败：HTTP " + code)
            val raw = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (raw.length > 1_000_000) throw IllegalStateException("GitHub 返回的 Release 元数据过大")
            JSONObject(raw)
        } finally {
            connection.disconnect()
        }

        val tag = root.optString("tag_name").trim()
        val page = root.optString("html_url").takeIf {
            it.startsWith("https://github.com/xiaobei206/beixiaoguo-android/releases/")
        } ?: RELEASE_PAGE
        if (tag.isBlank()) throw IllegalStateException("Release 响应没有 tag_name")
        val releaseVersion = tag.removePrefix("v")
        val currentVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault(BuildConfig.VERSION_NAME)
        val assets = root.optJSONArray("assets")
        val names = if (assets == null) emptyList() else (0 until assets.length()).mapNotNull { index ->
            assets.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
        }
        LatestRelease(
            tagName = tag,
            versionName = releaseVersion,
            pageUrl = page,
            publishedAt = root.optString("published_at"),
            notes = root.optString("body").take(2_000),
            assets = names,
            isNewer = compareVersions(releaseVersion, currentVersion) > 0
        )
    }

    internal fun compareVersions(first: String, second: String): Int {
        fun parts(value: String): List<Int>? {
            val found = Regex("""^v?([0-9]+)(?:[.]([0-9]+))?(?:[.]([0-9]+))?.*$""").matchEntire(value.trim())
                ?: return null
            return (1..3).map { found.groupValues[it].toIntOrNull() ?: 0 }
        }
        val left = parts(first) ?: return first.compareTo(second)
        val right = parts(second) ?: return first.compareTo(second)
        for (i in 0..2) {
            val cmp = left[i].compareTo(right[i])
            if (cmp != 0) return cmp
        }
        return 0
    }
}
