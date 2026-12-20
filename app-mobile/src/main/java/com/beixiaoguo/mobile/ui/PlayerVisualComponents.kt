package com.beixiaoguo.mobile.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.LivePlaybackMetrics
import com.beixiaoguo.player.DanmakuLanes
import com.beixiaoguo.player.PlaybackSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Shared state for the Kaixinguo-style centered frame-preview card while seeking. */
class SeekPreviewState {
    var seeking by mutableStateOf(false)
    var startMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bitmap by mutableStateOf<Bitmap?>(null)
    var requestId by mutableLongStateOf(0L)
    var surfaceView: SurfaceView? = null
    var textureView: TextureView? = null

    fun begin(startMs: Long, initialTargetMs: Long, durationMs: Long) {
        this.startMs = startMs.coerceIn(0L, durationMs)
        this.positionMs = initialTargetMs.coerceIn(0L, durationMs)
        this.durationMs = durationMs.coerceAtLeast(0L)
        this.seeking = true
    }

    fun end() {
        seeking = false
        requestId += 1L
        bitmap = null
    }
}

/** Captures a small frame directly from TextureView or via PixelCopy for SurfaceView. */
fun requestSeekPreviewFrame(state: SeekPreviewState, scope: CoroutineScope) {
    val requestId = ++state.requestId
    scope.launch {
        delay(110L)
        val texture = state.textureView
        if (texture != null && state.seeking && texture.isAvailable && texture.width > 0 && texture.height > 0) {
            val aspect = texture.width.toFloat() / texture.height.toFloat()
            val width = if (aspect >= 1f) 320 else (320 * aspect).roundToInt().coerceAtLeast(1)
            val height = if (aspect >= 1f) (320 / aspect).roundToInt().coerceAtLeast(1) else 320
            val frame = runCatching { texture.getBitmap(width, height) }.getOrNull()
            if (frame != null && state.seeking && state.requestId == requestId) {
                state.bitmap = frame
            } else if (frame != null && !frame.isRecycled) {
                frame.recycle()
            }
            return@launch
        }
        val surface = state.surfaceView ?: return@launch
        if (!state.seeking || !surface.isAttachedToWindow || surface.width <= 0 || surface.height <= 0) {
            return@launch
        }
        val aspect = surface.width.toFloat() / surface.height.toFloat()
        val bitmapWidth = if (aspect >= 1f) 320 else (320 * aspect).roundToInt().coerceAtLeast(1)
        val bitmapHeight = if (aspect >= 1f) (320 / aspect).roundToInt().coerceAtLeast(1) else 320
        val frame = runCatching {
            Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: return@launch

        val callback = PixelCopy.OnPixelCopyFinishedListener { result ->
            if (result == PixelCopy.SUCCESS && state.seeking && state.requestId == requestId) {
                state.bitmap = frame
            } else if (!frame.isRecycled) {
                frame.recycle()
            }
        }
        runCatching {
            PixelCopy.request(surface, frame, callback, Handler(Looper.getMainLooper()))
        }.onFailure {
            if (!frame.isRecycled) frame.recycle()
        }
    }
}

/** Centered frame preview card + dim scrim shown while dragging progress bar or scrubbing video. */
@Composable
fun SeekPreviewOverlay(
    state: SeekPreviewState,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!state.seeking) return
    val duration = state.durationMs.coerceAtLeast(0L)
    val position = state.positionMs.coerceIn(0L, duration)
    val delta = position - state.startMs
    val fraction = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.52f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 260.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xE6111111))
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                (if (delta >= 0L) "快进 " else "后退 ") + formatPreviewClockMs(abs(delta)),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (wide) 16f / 9f else 9f / 16f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF242424)),
                contentAlignment = Alignment.Center,
            ) {
                val frame = state.bitmap
                if (frame != null && !frame.isRecycled) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "拖动进度预览画面",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        if (delta >= 0L) Icons.Filled.FastForward else Icons.Filled.Replay10,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(Color(0xFFFF4242)),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatPreviewClockMs(position), color = Color.White, style = MaterialTheme.typography.labelSmall)
                Text(formatPreviewClockMs(duration), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/**
 * Kaixinguo-aligned danmaku overlay:
 * - Pure white translucent text with subtle dark edge and shadow (no rainbow colors).
 * - Confined to 4 calm top lanes.
 * - Smooth edge fade-in and fade-out, frame-synced directly to ExoPlayer position.
 * - Larger, legible typography (16sp on phones, 18sp on tablets).
 */
@Composable
fun DanmakuLayer(
    comments: List<DanmakuComment>,
    enabled: Boolean,
    isPlaying: Boolean,
    positionMsProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    if (!enabled || comments.isEmpty()) return
    val wide = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val style = remember(wide) {
        TextStyle(
            color = Color.White.copy(alpha = 0.80f),
            fontSize = if (wide) 18.sp else 16.sp,
            fontWeight = FontWeight.Normal,
        )
    }
    var nowMs by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(isPlaying, enabled) {
        while (true) {
            nowMs = positionMsProvider().coerceAtLeast(0L)
            if (isPlaying) withFrameMillis {} else delay(250L)
        }
    }
    val measurer = rememberTextMeasurer()
    Spacer(
        modifier.drawWithCache {
            val em = style.fontSize.toPx().coerceAtLeast(1f)
            val laneHeight = em * 1.55f
            val lanes = DanmakuLanes(comments, size.width / em, DanmakuLanes.DEFAULT_LANE_COUNT)
            val texts = arrayOfNulls<TextLayoutResult>(lanes.flights.size)
            val edge = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round)
            val edgeColor = Color.Black.copy(alpha = 0.36f)
            val glow = Shadow(color = Color.Black.copy(alpha = 0.32f), blurRadius = 2.4f * density)
            onDrawBehind {
                val ms = nowMs
                if (ms < 0L) return@onDrawBehind
                lanes.at(ms) { index, xEms ->
                    val f = lanes.flights[index]
                    val fade = lanes.alpha(f, xEms)
                    if (fade <= 0f) return@at
                    val text = texts[index] ?: measurer.measure(
                        f.comment.text,
                        style = style,
                        softWrap = false,
                        maxLines = 1,
                    ).also { texts[index] = it }
                    val at = Offset(xEms * em, f.lane * laneHeight + (laneHeight - text.size.height) / 2f)
                    drawText(text, edgeColor, at, alpha = fade, drawStyle = edge)
                    drawText(text, topLeft = at, alpha = fade, shadow = glow, drawStyle = Fill)
                }
            }
        },
    )
}

/** Fullscreen clock + drawn horizontal battery icon aligned with Kaixinguo. */
@Composable
fun ClockBatteryPill() {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var timeText by remember { mutableStateOf(fmt.format(Date())) }
    var batteryPct by remember { mutableStateOf<Int?>(null) }
    var charging by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val nowMillis = System.currentTimeMillis()
            timeText = fmt.format(Date(nowMillis))
            delay(60_000L - nowMillis % 60_000L)
        }
    }
    DisposableEffect(context) {
        fun updateBattery(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                batteryPct = (level * 100f / scale).roundToInt().coerceIn(0, 100)
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val externallyPowered = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                (status == BatteryManager.BATTERY_STATUS_FULL && externallyPowered)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) = updateBattery(intent)
        }
        val sticky = ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )
        updateBattery(sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    Row(
        Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.58f))
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(timeText, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        batteryPct?.let { pct ->
            val levelTint = when {
                pct < 20 -> Color(0xFFF44336)
                pct < 40 -> Color(0xFFFFC107)
                else -> Color(0xFF4CAF50)
            }
            val iconTint = if (charging) Color(0xFF29B6F6) else levelTint
            HorizontalBatteryIcon(percent = pct, tint = iconTint, charging = charging)
            Text("$pct%", color = levelTint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun HorizontalBatteryIcon(percent: Int, tint: Color, charging: Boolean) {
    Canvas(Modifier.size(width = 26.dp, height = 14.dp)) {
        val border = 1.25.dp.toPx()
        val terminalWidth = 2.2.dp.toPx()
        val bodyLeft = border / 2f
        val bodyTop = border / 2f
        val bodyRight = size.width - terminalWidth
        val bodyBottom = size.height - border / 2f
        val bodyWidth = bodyRight - bodyLeft
        val bodyHeight = bodyBottom - bodyTop

        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(2.2.dp.toPx()),
            style = Stroke(width = border),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyRight, size.height * 0.32f),
            size = Size(terminalWidth, size.height * 0.36f),
            cornerRadius = CornerRadius(terminalWidth * 0.3f),
        )

        val inset = border + 1.dp.toPx()
        val innerLeft = bodyLeft + inset
        val innerTop = bodyTop + inset
        val innerWidth = (bodyWidth - inset * 2f).coerceAtLeast(0f)
        val innerHeight = (bodyHeight - inset * 2f).coerceAtLeast(0f)
        if (innerWidth > 0f && innerHeight > 0f) {
            val innerRadius = CornerRadius(1.dp.toPx())
            drawRoundRect(
                color = Color.White.copy(alpha = 0.18f),
                topLeft = Offset(innerLeft, innerTop),
                size = Size(innerWidth, innerHeight),
                cornerRadius = innerRadius,
            )
            val fillWidth = innerWidth * (percent.coerceIn(0, 100) / 100f)
            if (fillWidth > 0f) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(innerLeft, innerTop),
                    size = Size(fillWidth, innerHeight),
                    cornerRadius = innerRadius,
                )
            }
            if (charging) {
                val centerX = innerLeft + innerWidth * 0.52f
                val bolt = Path().apply {
                    moveTo(centerX + innerWidth * 0.14f, innerTop + innerHeight * 0.04f)
                    lineTo(centerX - innerWidth * 0.15f, innerTop + innerHeight * 0.52f)
                    lineTo(centerX + innerWidth * 0.01f, innerTop + innerHeight * 0.52f)
                    lineTo(centerX - innerWidth * 0.08f, innerTop + innerHeight * 0.96f)
                    lineTo(centerX + innerWidth * 0.20f, innerTop + innerHeight * 0.41f)
                    lineTo(centerX + innerWidth * 0.05f, innerTop + innerHeight * 0.41f)
                    close()
                }
                drawPath(path = bolt, color = Color(0xFF123E2E), style = Stroke(width = 0.9.dp.toPx(), join = StrokeJoin.Round))
                drawPath(path = bolt, color = Color.White)
            }
        }
    }
}

private data class PlaybackStatsSample(
    val speedBps: Long = 0L,
    val networkBytes: Long = 0L,
    val bufferSeconds: Float = 0f,
)

private const val STATS_SAMPLE_INTERVAL_MS = 500L
private const val STATS_SAMPLE_COUNT = 40

/** Kaixinguo-aligned non-blocking Stats for nerds overlay pinned over the video corner. */
@Composable
fun PlaybackStatsOverlay(
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    modifier: Modifier = Modifier,
) {
    var snapshot by remember(playback.episodeId) { mutableStateOf(LivePlaybackMetrics.snapshot()) }
    var labStats by remember(playback.episodeId) { mutableStateOf(engine.playbackLabStats()) }
    var bufferSeconds by remember(playback.episodeId) { mutableFloatStateOf(0f) }
    val graphHistory = remember(playback.episodeId) {
        mutableStateOf(List(STATS_SAMPLE_COUNT) { PlaybackStatsSample() })
    }
    val sweepPosition = remember(playback.episodeId) { mutableFloatStateOf(0f) }

    LaunchedEffect(playback.episodeId) {
        var sampleIndex = 0
        var smoothedGraphSpeedBps = 0.0
        while (true) {
            val currentSnapshot = LivePlaybackMetrics.snapshot()
            snapshot = currentSnapshot
            labStats = engine.playbackLabStats()
            val current = engine.player.currentPosition
            val buffered = engine.player.bufferedPosition
            bufferSeconds = if (buffered >= current && buffered >= 0L) {
                ((buffered - current) / 1000f).coerceAtLeast(0f)
            } else {
                0f
            }
            val reportedSpeed = currentSnapshot.connectionSpeedBps.toDouble()
            smoothedGraphSpeedBps = when {
                reportedSpeed > 0.0 -> if (smoothedGraphSpeedBps <= 0.0) reportedSpeed else smoothedGraphSpeedBps * 0.62 + reportedSpeed * 0.38
                else -> smoothedGraphSpeedBps * 0.78
            }
            if (smoothedGraphSpeedBps < 25_000.0) smoothedGraphSpeedBps = 0.0
            val networkBytes = currentSnapshot.networkSamples.takeLast(2).sum()
            val sample = PlaybackStatsSample(
                speedBps = smoothedGraphSpeedBps.toLong(),
                networkBytes = networkBytes,
                bufferSeconds = bufferSeconds,
            )
            graphHistory.value = graphHistory.value.toMutableList().also { it[sampleIndex] = sample }

            val frameStart = withFrameMillis { it }
            var elapsed = 0L
            while (elapsed < STATS_SAMPLE_INTERVAL_MS) {
                val frame = withFrameMillis { it }
                elapsed = (frame - frameStart).coerceAtLeast(0L)
                sweepPosition.floatValue = sampleIndex + (elapsed.toFloat() / STATS_SAMPLE_INTERVAL_MS).coerceIn(0f, 1f)
            }
            sampleIndex = (sampleIndex + 1) % STATS_SAMPLE_COUNT
            if (sampleIndex == 0) sweepPosition.floatValue = 0f
        }
    }

    val width = snapshot.width.takeIf { it > 0 } ?: playback.videoWidth
    val height = snapshot.height.takeIf { it > 0 } ?: playback.videoHeight
    val currentRes = if (width > 0 && height > 0) "${width}×${height}" else playback.variantTitle.ifBlank { "—" }
    val optimal = playback.availableVariants.firstOrNull() ?: "—"
    val fps = if (snapshot.frameRate > 0f) String.format(Locale.US, "  %.0ffps", snapshot.frameRate) else ""
    val videoCodec = snapshot.videoCodec.ifBlank { "—" }
    val audioCodec = snapshot.audioCodec
    val codecs = if (audioCodec.isNotBlank()) "$videoCodec · $audioCodec" else videoCodec
    val decoderKind = when (snapshot.decoderHardware) {
        true -> "硬件解码"
        false -> "软件解码"
        null -> "等待解码器"
    }
    val activeDecoder = snapshot.decoderName.ifBlank { playback.decoderName }
    val decoder = if (activeDecoder.isNotBlank()) "$decoderKind · $activeDecoder" else decoderKind
    val speed = if (snapshot.connectionSpeedBps > 0L) {
        String.format(Locale.US, "%.1f Mbps", snapshot.connectionSpeedBps / 1_000_000.0)
    } else {
        "等待数据"
    }
    val netKb = snapshot.networkBytesLast20Seconds / 1024.0
    val net = if (netKb >= 1024.0) {
        String.format(Locale.US, "%.1f MB/20s", netKb / 1024.0)
    } else {
        String.format(Locale.US, "%.0f KB/20s", netKb)
    }
    val buffer = String.format(Locale.US, "%.1f s", bufferSeconds)

    Column(
        modifier
            .widthIn(max = 370.dp)
            .fillMaxWidth(0.96f)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xE8101010))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text("Stats for nerds", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        StatsTextRow("Current / Optimal Res", "$currentRes$fps / $optimal")
        StatsTextRow("Codecs", codecs)
        StatsTextRow("Decoder", decoder)
        StatsTextRow("播放器", "Rust Core · Media3 ExoPlayer")
        StatsTextRow("切集引擎", playback.transitionStatus)
        StatsTextRow("切集首帧", playback.lastSwitchLatencyMs?.let { "${it} ms" } ?: "暂无")
        StatsTextRow("RAM 媒体缓存", "${labStats.memoryCachedEpisodes} 集 · ${labStats.memoryCachedBytes / (1024L * 1024L)} MiB")
        StatsTextRow("正文预取累计", "${labStats.prefetchedBytes / (1024L * 1024L)} MiB")
        StatsTextRow("资源预热", "${labStats.resourceCacheEntries} 集 · 闪存 ${labStats.diskUsedBytes / (1024L * 1024L)} MiB")
        StatsGraphRow("Connection Speed", speed, graphHistory.value, StatsGraphKind.SPEED) { sweepPosition.floatValue }
        StatsGraphRow("Network Activity", net, graphHistory.value, StatsGraphKind.NETWORK) { sweepPosition.floatValue }
        StatsGraphRow("Buffer Health", buffer, graphHistory.value, StatsGraphKind.BUFFER) { sweepPosition.floatValue }
        StatsTextRow("Dropped Frames", snapshot.droppedFrames.toString())
    }
}

@Composable
private fun StatsTextRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = 0.83f), fontSize = 9.sp, modifier = Modifier.width(112.dp), maxLines = 1)
        Text(value, color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

private enum class StatsGraphKind { SPEED, NETWORK, BUFFER }

private fun networkActivityColor(bytes: Long): Color = when {
    bytes <= 0L -> Color(0xFF262626)
    bytes < 20L * 1024L -> Color(0xFFF44336)
    bytes < 40L * 1024L -> Color(0xFFFF7043)
    bytes < 80L * 1024L -> Color(0xFFFFEE58)
    bytes < 160L * 1024L -> Color(0xFFD4E157)
    else -> Color(0xFF9CCC65)
}

private fun bufferHealthColor(seconds: Float): Color = when {
    seconds <= 0f -> Color(0xFF262626)
    seconds < 15f -> Color(0xFFFFEE58)
    seconds < 30f -> Color(0xFFD4E157)
    seconds < 60f -> Color(0xFF26A69A)
    seconds < 90f -> Color(0xFF2196F3)
    else -> Color.White
}

@Composable
private fun StatsGraphRow(
    label: String,
    value: String,
    samples: List<PlaybackStatsSample>,
    kind: StatsGraphKind,
    sweepPosition: () -> Float,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = 0.83f), fontSize = 9.sp, modifier = Modifier.width(112.dp), maxLines = 1)
        Canvas(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(1.dp))) {
            drawRect(Color(0xFF181818))
            drawLine(
                Color(0xFF343434),
                Offset(0f, size.height - 0.5.dp.toPx()),
                Offset(size.width, size.height - 0.5.dp.toPx()),
                strokeWidth = 0.7.dp.toPx(),
            )
            val count = samples.size.coerceAtLeast(1)
            val slot = size.width / count
            val gap = 0.8.dp.toPx()

            when (kind) {
                StatsGraphKind.SPEED -> {
                    val maxSpeedBps = 80_000_000.0
                    val floorSpeedBps = 100_000.0
                    val maxLog = kotlin.math.ln(1.0 + maxSpeedBps / floorSpeedBps)
                    val ratios = samples.map { sample ->
                        if (sample.speedBps <= 0L) 0f
                        else (kotlin.math.ln(1.0 + sample.speedBps.toDouble() / floorSpeedBps) / maxLog).toFloat().coerceIn(0f, 1f)
                    }
                    val baselineY = size.height - 0.65.dp.toPx()
                    val curveHeight = (size.height - 1.4.dp.toPx()).coerceAtLeast(1f)
                    val points = ratios.mapIndexed { idx, ratio -> Offset((idx + 0.5f) * slot, baselineY - ratio * curveHeight) }
                    val speedBlue = Color(0xFF42A5F5)
                    drawLine(speedBlue.copy(alpha = 0.18f), Offset(0f, baselineY), Offset(size.width, baselineY), strokeWidth = 0.8.dp.toPx())
                    for (idx in 0 until points.lastIndex) {
                        val p0 = points[(idx - 1).coerceAtLeast(0)]
                        val p1 = points[idx]
                        val p2 = points[idx + 1]
                        val p3 = points[(idx + 2).coerceAtMost(points.lastIndex)]
                        val dx = p2.x - p1.x
                        val c1Y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(0f, size.height)
                        val c2Y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(0f, size.height)
                        val curve = Path().apply {
                            moveTo(p1.x, p1.y)
                            cubicTo(p1.x + dx / 3f, c1Y, p2.x - dx / 3f, c2Y, p2.x, p2.y)
                        }
                        val intensity = ((ratios[idx] + ratios[idx + 1]) / 2f).coerceIn(0f, 1f)
                        drawPath(
                            curve,
                            speedBlue.copy(alpha = 0.08f + intensity * 0.12f),
                            style = Stroke(width = (2.6f + intensity * 1.0f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            curve,
                            speedBlue.copy(alpha = 0.32f + intensity * 0.68f),
                            style = Stroke(width = (1.15f + intensity * 0.45f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
                StatsGraphKind.NETWORK -> {
                    val maxBytesPerSlot = 2L * 1024L * 1024L
                    val barWidth = (slot * 0.62f).coerceAtLeast(1.dp.toPx()).coerceAtMost(slot)
                    samples.forEachIndexed { idx, sample ->
                        val bytes = sample.networkBytes
                        if (bytes > 0L) {
                            val ratio = kotlin.math.sqrt((bytes.toDouble() / maxBytesPerSlot).coerceIn(0.0, 1.0)).toFloat()
                            val barHeight = (size.height * ratio).coerceAtLeast(0.65.dp.toPx()).coerceAtMost(size.height)
                            val x = idx * slot + (slot - barWidth) / 2f
                            drawRect(
                                networkActivityColor(bytes),
                                Offset(x, size.height - barHeight),
                                Size((barWidth - gap * 0.15f).coerceAtLeast(0.8.dp.toPx()), barHeight),
                            )
                        }
                    }
                }
                StatsGraphKind.BUFFER -> {
                    val maxSeconds = 90f
                    for (idx in 1 until samples.size) {
                        val prev = samples[idx - 1].bufferSeconds.coerceIn(0f, maxSeconds)
                        val cur = samples[idx].bufferSeconds.coerceIn(0f, maxSeconds)
                        if (prev <= 0f && cur <= 0f) continue
                        val x1 = (idx - 1 + 0.5f) * slot
                        val x2 = (idx + 0.5f) * slot
                        val y1 = size.height - prev / maxSeconds * size.height
                        val y2 = size.height - cur / maxSeconds * size.height
                        val color = bufferHealthColor(maxOf(prev, cur))
                        val area = Path().apply {
                            moveTo(x1, size.height); lineTo(x1, y1); lineTo(x2, y2); lineTo(x2, size.height); close()
                        }
                        drawPath(area, color.copy(alpha = 0.16f))
                        drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.7.dp.toPx())
                    }
                }
            }

            val cursor = (sweepPosition() % count.toFloat()).coerceIn(0f, count.toFloat())
            val cursorWidth = 1.3.dp.toPx()
            val safeCursorX = ((cursor / count) * size.width).coerceIn(0f, (size.width - cursorWidth).coerceAtLeast(0f))
            drawRect(Color(0xFF080808), Offset(safeCursorX, 0f), Size(cursorWidth, size.height))
            drawLine(
                Color.White.copy(alpha = 0.32f),
                Offset((safeCursorX + cursorWidth).coerceAtMost(size.width), 0f),
                Offset((safeCursorX + cursorWidth).coerceAtMost(size.width), size.height),
                strokeWidth = 0.6.dp.toPx(),
            )
        }
        Text(value, color = Color.White, fontSize = 9.sp, modifier = Modifier.width(62.dp).padding(start = 4.dp), textAlign = TextAlign.End, maxLines = 1)
    }
}

private fun formatPreviewClockMs(milliseconds: Long): String {
    val totalSeconds = (milliseconds.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    } else {
        "%d:%02d".format(Locale.ROOT, minutes, seconds)
    }
}
