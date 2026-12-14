package com.beixiaoguo.player

import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.TreeMap

/**
 * Process-local, bounded playback metrics. This tracks network transfer bytes and decoder metadata,
 * not protected media URLs, request headers, or the Rust proxy's per-request capability token.
 */
object LivePlaybackMetrics : TransferListener {
    data class Snapshot(
        val connectionSpeedBps: Long,
        val networkSamples: List<Long>,
        val networkBytesLast20Seconds: Long,
        val networkActive: Boolean,
        val videoCodec: String,
        val audioCodec: String,
        val decoderName: String,
        val decoderHardware: Boolean?,
        val width: Int,
        val height: Int,
        val frameRate: Float,
        val bitrate: Int,
        val droppedFrames: Long,
        val totalNetworkBytes: Long
    )

    private const val BUCKET_MS = 250L
    private const val BUCKETS = 80
    private const val SPEED_HOLD_MS = 8_000L
    private val lock = Any()
    private val bytesByBucket = TreeMap<Long, Long>()
    private var activeTransfers = 0
    private var activeEpisodeId = ""
    private var totalNetworkBytes = 0L

    @Volatile private var bandwidthEstimateBps = 0L
    @Volatile private var bandwidthEstimateAt = 0L
    @Volatile private var lastValidSpeedBps = 0L
    @Volatile private var lastValidSpeedAt = 0L
    @Volatile private var videoCodec = ""
    @Volatile private var audioCodec = ""
    @Volatile private var decoderName = ""
    @Volatile private var decoderHardware: Boolean? = null
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var frameRate = 0f
    @Volatile private var bitrate = 0
    @Volatile private var droppedFrames = 0L

    fun beginEpisode(episodeId: String, sourceWidth: Int = 0, sourceHeight: Int = 0) {
        val changed = synchronized(lock) {
            val isNew = activeEpisodeId != episodeId
            if (isNew) {
                activeEpisodeId = episodeId
                bytesByBucket.clear()
                activeTransfers = 0
                totalNetworkBytes = 0L
            }
            isNew
        }
        if (changed) {
            bandwidthEstimateBps = 0L
            bandwidthEstimateAt = 0L
            lastValidSpeedBps = 0L
            lastValidSpeedAt = 0L
            videoCodec = ""
            audioCodec = ""
            decoderName = ""
            decoderHardware = null
            frameRate = 0f
            bitrate = 0
            droppedFrames = 0L
        }
        if (sourceWidth > 0) width = sourceWidth
        if (sourceHeight > 0) height = sourceHeight
    }

    fun onBandwidthEstimate(bitsPerSecond: Long) {
        if (bitsPerSecond > 0L) {
            bandwidthEstimateBps = bitsPerSecond
            bandwidthEstimateAt = SystemClock.elapsedRealtime()
        }
    }

    fun onVideoFormat(format: Format) {
        videoCodec = format.codecs?.takeIf { it.isNotBlank() }
            ?: format.sampleMimeType?.substringAfterLast('/')?.uppercase() ?: "未知"
        if (format.width > 0) width = format.width
        if (format.height > 0) height = format.height
        frameRate = format.frameRate.takeIf { it > 0f && it.isFinite() } ?: frameRate
        bitrate = format.bitrate.takeIf { it > 0 } ?: bitrate
    }

    fun onAudioFormat(format: Format) {
        audioCodec = format.codecs?.takeIf { it.isNotBlank() }
            ?: format.sampleMimeType?.substringAfterLast('/')?.uppercase() ?: "未知"
    }

    fun onDecoderInitialized(name: String) {
        decoderName = name
        decoderHardware = isHardwareDecoder(name)
    }

    fun onDroppedVideoFrames(count: Int) {
        if (count > 0) droppedFrames += count.toLong()
    }

    fun snapshot(): Snapshot {
        val now = SystemClock.elapsedRealtime()
        val bucket = now / BUCKET_MS
        val samples = synchronized(lock) {
            val oldest = bucket - BUCKETS + 1
            while (bytesByBucket.isNotEmpty() && bytesByBucket.firstKey() < oldest) {
                bytesByBucket.pollFirstEntry()
            }
            (0 until BUCKETS).map { bytesByBucket[bucket - BUCKETS + 1 + it] ?: 0L }
        }
        val recentBytes = samples.takeLast(4).sum()
        val measuredBps = recentBytes * 8L
        val estimateFresh = bandwidthEstimateAt > 0L && now - bandwidthEstimateAt < SPEED_HOLD_MS
        val candidateSpeed = when {
            recentBytes > 0L && estimateFresh -> maxOf(measuredBps, bandwidthEstimateBps)
            recentBytes > 0L -> measuredBps
            estimateFresh && bandwidthEstimateBps > 0L -> bandwidthEstimateBps
            else -> 0L
        }
        val candidateAt = if (recentBytes > 0L) now else bandwidthEstimateAt
        if (candidateSpeed > 0L && candidateAt > lastValidSpeedAt) {
            lastValidSpeedBps = candidateSpeed
            lastValidSpeedAt = candidateAt
        }
        val speed = if (lastValidSpeedBps > 0L && now - lastValidSpeedAt < SPEED_HOLD_MS) lastValidSpeedBps else 0L
        val active: Boolean
        val total: Long
        synchronized(lock) {
            active = activeTransfers > 0
            total = totalNetworkBytes
        }
        return Snapshot(
            connectionSpeedBps = speed,
            networkSamples = samples,
            networkBytesLast20Seconds = samples.sum(),
            networkActive = active,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            decoderName = decoderName,
            decoderHardware = decoderHardware,
            width = width,
            height = height,
            frameRate = frameRate,
            bitrate = bitrate,
            droppedFrames = droppedFrames,
            totalNetworkBytes = total
        )
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) synchronized(lock) { activeTransfers++ }
    }

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork || bytesTransferred <= 0) return
        val bucket = SystemClock.elapsedRealtime() / BUCKET_MS
        synchronized(lock) {
            bytesByBucket[bucket] = (bytesByBucket[bucket] ?: 0L) + bytesTransferred
            totalNetworkBytes += bytesTransferred.toLong()
            val oldest = bucket - BUCKETS + 1
            while (bytesByBucket.isNotEmpty() && bytesByBucket.firstKey() < oldest) {
                bytesByBucket.pollFirstEntry()
            }
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (isNetwork) synchronized(lock) { activeTransfers = (activeTransfers - 1).coerceAtLeast(0) }
    }

    @Suppress("DEPRECATION")
    private fun isHardwareDecoder(name: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .firstOrNull { it.name == name }?.isHardwareAccelerated ?: legacyHardwareGuess(name)
        } else legacyHardwareGuess(name)
    }.getOrElse { legacyHardwareGuess(name) }

    private fun legacyHardwareGuess(name: String): Boolean =
        !name.startsWith("OMX.google.", true) && !name.startsWith("c2.android.", true)
}
