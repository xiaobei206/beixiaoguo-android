package com.beixiaoguo.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.PlaybackSnapshot
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun LivePlaybackStatsPanel(engine: CorePlaybackEngine, playback: PlaybackSnapshot) {
    var snapshot by remember(playback.episodeId) { mutableStateOf(engine.playbackMetricsSnapshot()) }

    LaunchedEffect(playback.episodeId) {
        while (true) {
            snapshot = engine.playbackMetricsSnapshot()
            delay(250L)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("网络瞬时速率", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatBitRate(snapshot.connectionSpeedBps), style = MaterialTheme.typography.titleMedium)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (snapshot.networkActive) "网络读取中" else "网络空闲",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (snapshot.networkActive) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant)
                Text("累计 " + formatBytes(snapshot.totalNetworkBytes), style = MaterialTheme.typography.bodySmall)
            }
        }

        Text("网络吞吐（最近 20 秒）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(color = Color(0xFF111820), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
            Canvas(Modifier.fillMaxWidth().height(62.dp).padding(6.dp)) {
                val values = snapshot.networkSamples
                if (values.isEmpty()) return@Canvas
                val maxValue = (values.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
                val slot = size.width / values.size
                values.forEachIndexed { index, bytes ->
                    if (bytes <= 0L) return@forEachIndexed
                    val barHeight = (bytes.toFloat() / maxValue).coerceIn(0f, 1f) * size.height
                    drawRect(
                        color = Color(0xFF4EA1FF),
                        topLeft = Offset(index * slot, size.height - barHeight),
                        size = Size((slot - 1.2f).coerceAtLeast(0.8f), barHeight)
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("视频", snapshot.videoCodec.ifBlank { "等待轨道" }, Modifier.weight(1f))
            StatCell("音频", snapshot.audioCodec.ifBlank { "等待轨道" }, Modifier.weight(1f))
            StatCell("分辨率", if (snapshot.width > 0 && snapshot.height > 0) snapshot.width.toString() + "×" + snapshot.height.toString() else "未知", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("帧率", snapshot.frameRate.takeIf { it > 0f }?.let { String.format(Locale.US, "%.1f fps", it) } ?: "未知", Modifier.weight(1f))
            StatCell("码率", if (snapshot.bitrate > 0) formatBitRate(snapshot.bitrate.toLong()) else "未知", Modifier.weight(1f))
            StatCell("丢帧", snapshot.droppedFrames.toString(), Modifier.weight(1f))
        }
        Text(
            "解码器：" + snapshot.decoderName.ifBlank { playback.decoderName.ifBlank { "等待首帧" } } +
                (snapshot.decoderHardware?.let { if (it) " · 硬件" else " · 软件" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "网络字节 " + formatBytes(snapshot.networkBytesLast20Seconds) + " / 20 秒 · 当前 " +
                formatClock(playback.positionMs) + " / " + formatClock(playback.durationMs) + " · " +
                formatSpeed(playback.speed) + "×",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0x141C2630), RoundedCornerShape(6.dp)).padding(7.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

private fun formatBitRate(bitsPerSecond: Long): String = when {
    bitsPerSecond >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps", bitsPerSecond / 1_000_000f)
    bitsPerSecond >= 1_000L -> String.format(Locale.US, "%.0f Kbps", bitsPerSecond / 1_000f)
    else -> "$bitsPerSecond bps"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= (1L shl 30) -> String.format(Locale.US, "%.2f GiB", bytes / (1L shl 30).toFloat())
    bytes >= (1L shl 20) -> String.format(Locale.US, "%.1f MiB", bytes / (1L shl 20).toFloat())
    bytes >= (1L shl 10) -> String.format(Locale.US, "%.0f KiB", bytes / (1L shl 10).toFloat())
    else -> "$bytes B"
}

private fun formatClock(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
    return if (seconds >= 3_600L) "%d:%02d:%02d".format(seconds / 3_600L, (seconds % 3_600L) / 60L, seconds % 60L)
    else "%d:%02d".format(seconds / 60L, seconds % 60L)
}

private fun formatSpeed(speed: Float): String {
    val tenths = kotlin.math.round((speed.takeIf { it.isFinite() } ?: 1f).coerceIn(0.5f, 5f) * 10f).toInt()
    return if (tenths % 10 == 0) (tenths / 10).toString() else (tenths / 10).toString() + "." + (tenths % 10).toString()
}
