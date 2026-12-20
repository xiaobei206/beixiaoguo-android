@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.beixiaoguo.player

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicLong

/**
 * A bounded disk cache for direct, non-protected HTTPS media only.
 *
 * Rust Core protected variants always bypass this class and continue through the Core-owned
 * loopback media proxy. We also bypass caching when request headers carry credentials. Cache
 * keys are SHA-256 digests of a canonical URL, so signed query parameters are never written
 * to the cache index as plaintext.
 *
 * ON_DEMAND keeps disk I/O disabled until a resource error opens a short recovery window.
 * ACTIVE reads/writes the cache for eligible direct HTTPS media; OFF always uses the upstream.
 */
internal fun canPrefetchWholeResource(declaredLength: Long, availableBudgetBytes: Long): Boolean =
    declaredLength > 0L &&
        declaredLength != C.LENGTH_UNSET.toLong() &&
        availableBudgetBytes > 0L &&
        declaredLength <= availableBudgetBytes

internal fun shouldDeferProtectedProxy(
    hasCachedStartBytes: Boolean,
    ramCacheEnabled: Boolean,
    transitionModeId: String,
): Boolean = hasCachedStartBytes && ramCacheEnabled && transitionModeId == "instant_ram"

internal class PlaybackMediaCache(context: Context) : ComponentCallbacks2 {
    private val appContext = context.applicationContext
    private val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    @Volatile private var deviceTotalMemoryBytes = 0L
    @Volatile private var deviceAvailableMemoryBytes = 0L
    companion object {
        private const val MIB = 1024L * 1024L
        private const val DISK_FRAGMENT_BYTES = 4L * MIB
        private const val ON_DEMAND_WINDOW_MS = 5 * 60 * 1000L
        private val transientQueryParameters = setOf(
            "token", "access_token", "refresh_token", "signature", "sign", "sig",
            "expires", "expire", "auth", "auth_key", "authorization", "credential",
            "security-token", "hdnea", "__gda__",
            "x-amz-signature", "x-amz-expires", "x-amz-credential", "x-amz-date", "x-amz-security-token",
            "x-oss-signature", "x-oss-expires", "x-oss-credential", "x-oss-date", "x-oss-security-token",
            "x-tos-signature", "x-tos-expires", "x-tos-credential", "x-tos-date", "x-tos-security-token",
            "x-goog-signature", "x-goog-expires", "x-goog-credential", "x-goog-date", "x-goog-security-token"
        )
        private val credentialHeaderNames = setOf(
            "authorization", "cookie", "proxy-authorization", "x-bxg-capability", "x-api-key"
        )
    }

    private val directory = File(context.applicationContext.cacheDir, "beixiaoguo-clear-media")
    @Volatile private var config = PlaybackLabConfig()
    @Volatile private var diskWriteUntilElapsedMs = 0L
    @Volatile private var diskError = ""
    private val diskHitBytes = AtomicLong()
    private val networkBytes = AtomicLong()
    private val prefetchedBytes = AtomicLong()
    private val ramCache = RamByteCache()
    @Volatile private var activeScopeWorkId = ""
    @Volatile private var activeScopeIndex = -1
    @Volatile private var feedWindowWorkIds: Set<String> = emptySet()
    private val evictor = AdaptiveCacheEvictor(config.diskLimitMiB.toLong() * MIB)
    private val cacheDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        directory.mkdirs()
        SimpleCache(directory, evictor)
    }

    init {
        appContext.registerComponentCallbacks(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    override fun onLowMemory() {
        ramCache.trimToBudget(0L)
    }

    override fun onTrimMemory(level: Int) {
        val allocated=ramCache.snapshot().allocatedBytes
        when(level){
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE->ramCache.trimToBudget(allocated*3L/4L)
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,ComponentCallbacks2.TRIM_MEMORY_MODERATE->ramCache.trimToBudget(allocated/2L)
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,ComponentCallbacks2.TRIM_MEMORY_COMPLETE->ramCache.trimToBudget(0L)
            else->Unit
        }
    }

    fun notePrefetchedBytes(bytes: Long) {
        if (bytes > 0L) prefetchedBytes.addAndGet(bytes)
    }

    private val networkCounter = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork && bytesTransferred > 0) networkBytes.addAndGet(bytesTransferred.toLong())
        }
    }

    fun configure(next: PlaybackLabConfig) {
        config = next.normalized()
        evictor.updateMaxBytes(config.diskLimitMiB.toLong() * MIB)
        refreshRamBudget(forceApply=true)
        if(activeScopeWorkId.isNotBlank()&&activeScopeIndex>=0)ramCache.setActiveEpisode(activeScopeWorkId,activeScopeIndex,config.backCacheEpisodes,effectiveForwardCacheEpisodes())
    }

    fun setActiveEpisode(workId:String,episodeIndex:Int,backCacheEpisodes:Int,forwardCacheEpisodes:Int=effectiveForwardCacheEpisodes()){
        activeScopeWorkId=workId;activeScopeIndex=episodeIndex;ramCache.setActiveEpisode(workId,episodeIndex,backCacheEpisodes,forwardCacheEpisodes)
    }
    fun setFeedWindow(keepWorkIds:Set<String>,unlimitedBack:Boolean){
        val valid=keepWorkIds.filterTo(LinkedHashSet()){it.isNotBlank()}
        feedWindowWorkIds=if(unlimitedBack)(feedWindowWorkIds+valid)else valid
        refreshRamBudget();ramCache.setFeedWindow(keepWorkIds,unlimitedBack)
    }
    fun clearFeedWindow(){
        feedWindowWorkIds=emptySet()
        ramCache.clearFeedWindow()
    }
    private fun effectiveForwardCacheEpisodes()=(config.resourceDepth+if(config.mediaPrefetchEnabled)config.mediaPrefetchDepth else 0).coerceIn(0,70)
    private fun refreshRamBudget(forceApply:Boolean=false){
        val info=ActivityManager.MemoryInfo();activityManager.getMemoryInfo(info)
        deviceTotalMemoryBytes=info.totalMem.coerceAtLeast(0L);deviceAvailableMemoryBytes=info.availMem.coerceAtLeast(0L)
        val effective=computeEffectiveRamBudgetBytes(config.ramLimitMiB.toLong()*MIB,deviceTotalMemoryBytes,deviceAvailableMemoryBytes,config.ramCacheEnabled)
        if(forceApply||effective!=ramCache.snapshot().effectiveBudgetBytes)ramCache.configure(effective)
    }
    fun isProtectedResourceFullyCached(scopeKey:String)=ramCache.isFullyCached("cenc-loopback:$scopeKey",scopeKey)
    fun hasProtectedStartBytes(scopeKey:String)=ramCache.hasCoveredByte("cenc-loopback:$scopeKey",scopeKey,0L)
    fun hasClearStartBytes(sourceUrl:String,scopeKey:String)=ramCache.hasCoveredByte(canonicalCacheKey(sourceUrl),scopeKey,0L)

    fun availableRamBudgetBytes(): Long {
        refreshRamBudget()
        val snapshot = ramCache.snapshot()
        return (snapshot.effectiveBudgetBytes - snapshot.allocatedBytes).coerceAtLeast(0L)
    }

    /** Prefetch a bounded prefix into off-heap RAM only. Protected streams must be Core loopback. */
    @OptIn(InternalCoroutinesApi::class)
    suspend fun prefetchRamPrefix(
        sourceUrl: String,
        scopeKey: String,
        maxBytes: Long,
        protected: Boolean,
        headers: Map<String, String>,
    ): Long = withContext(Dispatchers.IO) {
        refreshRamBudget()
        if (!config.ramCacheEnabled || scopeKey.isBlank()) return@withContext 0L
        val before = ramCache.snapshot()
        val free = (before.effectiveBudgetBytes - before.allocatedBytes).coerceAtLeast(0L)
        if (free < RamByteCache.DEFAULT_CHUNK_BYTES.toLong()) return@withContext 0L
        if (protected && !isLoopbackHttp(sourceUrl)) return@withContext 0L
        if (!protected && (!sourceUrl.startsWith("https://", ignoreCase = true) ||
                headers.keys.any { it.lowercase() in credentialHeaderNames })) return@withContext 0L

        val requestLimit = if (maxBytes > 0L) minOf(maxBytes, free) else free
        if (requestLimit <= 0L) return@withContext 0L
        val upstreamFactory = DefaultDataSource.Factory(
            appContext,
            DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(3_000)
                .setReadTimeoutMs(4_000)
                .setAllowCrossProtocolRedirects(false)
                .setDefaultRequestProperties(headers),
        )
        val source = wrap(upstreamFactory, sourceUrl, protected, headers, scopeKey, ramOnly = true).createDataSource()
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion(
            onCancelling = true,
            invokeImmediately = true,
        ) { cause ->
            if (cause != null) runCatching { source.close() }
        }
        try {
            val request = DataSpec.Builder().setUri(Uri.parse(sourceUrl)).apply {
                if (maxBytes > 0L) setLength(requestLimit)
            }.build()
            val declaredLength = source.open(request)
            val cap = if (maxBytes > 0L) {
                requestLimit
            } else {
                if (!canPrefetchWholeResource(declaredLength, free)) return@withContext 0L
                declaredLength
            }
            if (cap <= 0L) return@withContext 0L
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (total < cap) {
                currentCoroutineContext().ensureActive()
                val read = source.read(buffer, 0, minOf(buffer.size.toLong(), cap - total).toInt())
                if (read == C.RESULT_END_OF_INPUT) break
                if (read > 0) total += read.toLong()
            }
            if (total > 0L) notePrefetchedBytes(total)
            total
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            currentCoroutineContext().ensureActive()
            0L
        } finally {
            cancelHandle?.dispose()
            runCatching { source.close() }
        }
    }

    /** Export only a contiguous prefix already resident in RAM; no DataSource or network is opened. */
    fun writeCachedPlainHttpsPrefix(sourceUrl: String, scopeKey: String, maxBytes: Long, destination: File): Long {
        if (!sourceUrl.startsWith("https://", ignoreCase = true) || scopeKey.isBlank() || maxBytes <= 0L) return 0L
        destination.parentFile?.mkdirs()
        val resourceKey = canonicalCacheKey(sourceUrl)
        var position = 0L
        FileOutputStream(destination).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (position < maxBytes) {
                val count = minOf(buffer.size.toLong(), maxBytes - position).toInt()
                val read = ramCache.read(resourceKey, scopeKey, position, buffer, 0, count)
                if (read <= 0) break
                output.write(buffer, 0, read)
                position += read.toLong()
            }
            output.fd.sync()
        }
        if (position <= 0L) destination.delete()
        return position
    }

    /** Import a verified HTTPS starter file back into the bounded direct-buffer cache. */
    fun seedPlainHttpsPrefixFromFile(sourceUrl: String, scopeKey: String, sourceFile: File, maxBytes: Long): Long {
        if (!sourceUrl.startsWith("https://", ignoreCase = true) || scopeKey.isBlank() ||
            !sourceFile.isFile || maxBytes <= 0L || !config.ramCacheEnabled) return 0L
        refreshRamBudget()
        val limit = minOf(sourceFile.length(), maxBytes, availableRamBudgetBytes())
        if (limit <= 0L) return 0L
        val resourceKey = canonicalCacheKey(sourceUrl)
        var position = 0L
        FileInputStream(sourceFile).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (position < limit) {
                val wanted = minOf(buffer.size.toLong(), limit - position).toInt()
                val read = input.read(buffer, 0, wanted)
                if (read < 0) break
                if (read == 0) continue
                ramCache.put(resourceKey, scopeKey, position, buffer, 0, read)
                position += read.toLong()
            }
        }
        return position
    }


    fun noteNetworkTrouble() {
        if (config.diskMode == DiskCacheMode.ON_DEMAND && config.diskLimitMiB > 0) {
            diskWriteUntilElapsedMs = SystemClock.elapsedRealtime() + ON_DEMAND_WINDOW_MS
        }
    }

    private fun shouldUseDisk(): Boolean =
        diskError.isBlank() && config.diskLimitMiB > 0 && when (config.diskMode) {
            DiskCacheMode.OFF -> false
            DiskCacheMode.ACTIVE -> true
            DiskCacheMode.ON_DEMAND -> SystemClock.elapsedRealtime() < diskWriteUntilElapsedMs
        }

    private fun eligible(sourceUrl: String, protected: Boolean, headers: Map<String, String>): Boolean {
        if (protected || !sourceUrl.startsWith("https://", ignoreCase = true)) return false
        if (headers.keys.any { it.lowercase() in credentialHeaderNames }) return false
        return true
    }

    /**
     * The returned factory decides on each DataSource creation whether the current lab profile
     * allows disk caching. The factory is lazy so SimpleCache initialization is done by Media3's
     * loading thread, not on the UI thread. Protected loopback requests never enter this path.
     */
    private fun isLoopbackHttp(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        return when (uri.host?.lowercase()) {
            "127.0.0.1", "localhost", "::1", "[::1]" -> true
            else -> false
        }
    }

    /**
     * CENC variants are resolved to a Core-owned loopback URL. They may use only this
     * process-local RAM tee; the returned protected factory never reaches SimpleCache.
     * Capability headers are held only by the in-memory upstream instance and are not logged.
     */
    /**
     * Protected playback with an already-warmed start uses a stable RAM key before the
     * per-play Core loopback server starts. This branch is RAM-only and never reaches disk.
     */
    fun wrapProtectedDeferred(upstream: DataSource.Factory, episodeScopeKey: String): DataSource.Factory {
        refreshRamBudget()
        val scopeKey = episodeScopeKey.takeIf { it.isNotBlank() } ?: return object : DataSource.Factory {
            override fun createDataSource(): DataSource = upstream.createDataSource().apply {
                addTransferListener(networkCounter)
            }
        }
        val measured = object : DataSource.Factory {
            override fun createDataSource(): DataSource = upstream.createDataSource().apply {
                addTransferListener(networkCounter)
            }
        }
        if (!config.ramCacheEnabled || ramCache.snapshot().effectiveBudgetBytes <= 0L) return measured
        return object : DataSource.Factory {
            override fun createDataSource(): DataSource =
                RamCachingDataSource(measured, ramCache, "cenc-loopback:$scopeKey", scopeKey)
        }
    }

    fun wrap(
        upstream: DataSource.Factory, sourceUrl: String, protected: Boolean, headers: Map<String, String>,
        episodeScopeKey: String = "", ramOnly: Boolean = false,
    ): DataSource.Factory {
        refreshRamBudget()
        val measuredUpstream = object : DataSource.Factory {
            override fun createDataSource(): DataSource = upstream.createDataSource().apply {
                addTransferListener(networkCounter)
            }
        }
        val directEligible = eligible(sourceUrl, protected, headers) || (ramOnly && !protected && sourceUrl.startsWith("https://",ignoreCase=true))
        val protectedLoopbackRamEligible = protected && isLoopbackHttp(sourceUrl) &&
            config.ramCacheEnabled && ramCache.snapshot().effectiveBudgetBytes > 0L
        if (!directEligible && !protectedLoopbackRamEligible) return measuredUpstream

        val scopeKey = episodeScopeKey.takeIf { it.isNotBlank() } ?: "resource#${canonicalCacheKey(sourceUrl)}"
        val resourceKey = playbackResourceKey(sourceUrl, protected, scopeKey, ::canonicalCacheKey)
        val ramAwareUpstream = object : DataSource.Factory {
            override fun createDataSource(): DataSource =
                if (config.ramCacheEnabled && ramCache.snapshot().effectiveBudgetBytes > 0L) {
                    RamCachingDataSource(measuredUpstream, ramCache, resourceKey, scopeKey)
                } else measuredUpstream.createDataSource()
        }

        // Never permit protected loopback bytes, or its headers, into disk/SimpleCache.
        if (protected || ramOnly) return ramAwareUpstream

        return object : DataSource.Factory {
            override fun createDataSource(): DataSource {
                if (!shouldUseDisk()) return ramAwareUpstream.createDataSource()
                return try {
                    val cache = cacheDelegate.value
                    CacheDataSource.Factory()
                        .setCache(cache)
                        .setCacheKeyFactory(CacheKeyFactory { dataSpec ->
                            dataSpec.key ?: canonicalCacheKey(dataSpec.uri.toString())
                        })
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                        .setUpstreamDataSourceFactory(ramAwareUpstream)
                        .setCacheWriteDataSinkFactory(
                            CacheDataSink.Factory()
                                .setCache(cache)
                                .setFragmentSize(DISK_FRAGMENT_BYTES)
                        )
                        .setEventListener(object : CacheDataSource.EventListener {
                            override fun onCacheIgnored(reason: Int) {
                                if (reason == CacheDataSource.CACHE_IGNORED_REASON_ERROR) {
                                    diskError = "内部存储缓存异常；后续请求已旁路缓存"
                                }
                            }

                            override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                                if (cachedBytesRead > 0L) diskHitBytes.addAndGet(cachedBytesRead)
                            }
                        })
                        .createDataSource()
                } catch (error: Exception) {
                    diskError = error.message ?: error.javaClass.simpleName
                    ramAwareUpstream.createDataSource()
                }
            }
        }
    }

    fun snapshot(resourceEntries: Int, resourceBytesEstimate: Long): PlaybackLabStats {
        refreshRamBudget()
        val initialized = cacheDelegate.isInitialized()
        val diskUsed = if (initialized) runCatching { cacheDelegate.value.cacheSpace }.getOrDefault(0L) else 0L
        val status = when {
            diskError.isNotBlank() -> "缓存异常：已回退直读 HTTPS"
            config.diskLimitMiB <= 0 -> "容量为 0：磁盘缓存已停用"
            config.diskMode == DiskCacheMode.OFF -> "已关闭：不读写视频闪存"
            config.diskMode == DiskCacheMode.ACTIVE -> "主动缓存：仅非受保护 HTTPS 媒体"
            SystemClock.elapsedRealtime() < diskWriteUntilElapsedMs -> "按需介入：网络异常恢复窗口已开启"
            else -> "按需待命：网络异常后才启用；受保护 CENC 仅可能使用 RAM"
        }
        val memory = ramCache.snapshot()
        return PlaybackLabStats(
            resourceCacheEntries = resourceEntries,
            resourceCacheBytesEstimate = resourceBytesEstimate,
            memoryTargetBytes = config.ramLimitMiB.toLong() * MIB,
            memoryEffectiveBudgetBytes = memory.effectiveBudgetBytes,
            memoryAllocatedBytes = memory.allocatedBytes,
            memoryCachedBytes = memory.cachedBytes,
            memoryCachedEpisodes = memory.cachedEpisodes,
            memoryHitBytes = memory.hitBytes,
            homeFeedWarmedWorks = ramCache.countWorksWithStartBytes(feedWindowWorkIds),
            deviceTotalMemoryBytes = deviceTotalMemoryBytes,
            deviceAvailableMemoryBytes = deviceAvailableMemoryBytes,
            diskCacheInitialized = initialized,
            diskUsedBytes = diskUsed,
            diskLimitBytes = config.diskLimitMiB.toLong() * MIB,
            diskHitBytes = diskHitBytes.get(),
            networkBytes = networkBytes.get(),
            prefetchedBytes = prefetchedBytes.get(),
            diskStatus = status,
            diskError = diskError
        )
    }

    fun clear() {
        if (!cacheDelegate.isInitialized()) {
            diskHitBytes.set(0L)
            networkBytes.set(0L)
            prefetchedBytes.set(0L)
            return
        }
        runCatching {
            val cache = cacheDelegate.value
            cache.keys.toList().forEach { key -> cache.removeResource(key) }
        }.onFailure { diskError = it.message ?: it.javaClass.simpleName }
        diskHitBytes.set(0L)
        networkBytes.set(0L)
        prefetchedBytes.set(0L)
    }

    fun clearRam() { ramCache.clear(); prefetchedBytes.set(0L) }

    fun release() {
        runCatching { appContext.unregisterComponentCallbacks(this) }
        if (cacheDelegate.isInitialized()) runCatching { cacheDelegate.value.release() }
        ramCache.clear()
        prefetchedBytes.set(0L)
    }

    private fun canonicalCacheKey(raw: String): String {
        val canonical = runCatching {
            val uri = Uri.parse(raw)
            val names = uri.queryParameterNames
            val builder = if (names.any { it.lowercase() in transientQueryParameters }) {
                uri.buildUpon().clearQuery().encodedFragment(null).also { out ->
                    names.filterNot { it.lowercase() in transientQueryParameters }.sorted().forEach { name ->
                        uri.getQueryParameters(name).forEach { value -> out.appendQueryParameter(name, value) }
                    }
                }.build()
            } else {
                uri.buildUpon().encodedFragment(null).build()
            }
            builder.toString()
        }.getOrDefault(raw.substringBefore('#'))
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return "bxg:" + digest.joinToString("") { "%02x".format(it) }
    }

    private inner class AdaptiveCacheEvictor(initialLimitBytes: Long) : CacheEvictor {
        @Volatile private var maxBytes = initialLimitBytes.coerceAtLeast(0L)
        @Volatile private var currentBytes = 0L
        private val lru = TreeSet<CacheSpan> { left, right ->
            val age = left.lastTouchTimestamp.compareTo(right.lastTouchTimestamp)
            if (age != 0) age else left.compareTo(right)
        }

        fun updateMaxBytes(value: Long) {
            maxBytes = value.coerceAtLeast(0L)
        }

        override fun onCacheInitialized() = Unit

        override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
            val requested = if (length > 0L && length != C.LENGTH_UNSET.toLong()) length else DISK_FRAGMENT_BYTES
            evict(cache, requested)
        }

        override fun onSpanAdded(cache: Cache, span: CacheSpan) {
            if (lru.add(span)) currentBytes += span.length
            evict(cache, 0L)
        }

        override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
            lru.remove(span)
            currentBytes = (currentBytes - span.length).coerceAtLeast(0L)
        }

        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
            onSpanRemoved(cache, oldSpan)
            onSpanAdded(cache, newSpan)
        }

        override fun requiresCacheSpanTouches(): Boolean = true

        private fun evict(cache: Cache, requestedBytes: Long) {
            val skipped = ArrayList<CacheSpan>()
            var attempts = lru.size
            while (currentBytes + requestedBytes > maxBytes && attempts > 0) {
                val oldest = lru.pollFirst() ?: break
                val before = currentBytes
                runCatching { cache.removeSpan(oldest) }
                if (currentBytes >= before) skipped += oldest
                attempts--
            }
            lru.addAll(skipped)
        }
    }
}


/** Stable key selection for protected loopback media; avoids transient proxy-port URLs. */
internal fun playbackResourceKey(
    sourceUrl: String,
    isProtected: Boolean,
    episodeScopeKey: String,
    canonicalize: (String) -> String,
): String {
    if (isProtected && episodeScopeKey.isNotBlank()) return "cenc-loopback:$episodeScopeKey"
    return canonicalize(sourceUrl)
}

internal fun computeEffectiveRamBudgetBytes(targetBytes:Long,totalMemBytes:Long,availMemBytes:Long,enabled:Boolean):Long{
    if(!enabled||targetBytes<=0L||totalMemBytes<=0L||availMemBytes<=0L)return 0L
    val sixGiB=6L*1024L*1024L*1024L
    return if(totalMemBytes<=sixGiB) minOf(targetBytes,totalMemBytes*12L/100L,availMemBytes/4L,384L*1024L*1024L).coerceAtLeast(0L)
    else minOf(targetBytes,totalMemBytes/4L,availMemBytes/2L).coerceAtLeast(0L)
}
