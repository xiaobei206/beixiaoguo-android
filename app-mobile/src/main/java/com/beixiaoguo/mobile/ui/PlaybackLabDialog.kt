package com.beixiaoguo.mobile.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.PlaybackLabConfig
import com.beixiaoguo.player.PlaybackLabPreset
import com.beixiaoguo.player.PlaybackLabStore
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackLabDialog(
    context: Context,
    store: PlaybackLabStore,
    engine: CorePlaybackEngine,
    onDismiss: () -> Unit
) {
    val state by store.state.collectAsState()
    var statsRefreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            statsRefreshKey++
        }
    }
    val currentNetworkIsWifi = remember(context) {
        runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return@runCatching false
            val caps = manager.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }
    val wifi = state.isWifi
    var draft by remember(wifi, state.activeConfig) { mutableStateOf(state.activeConfig) }
    var appliedNote by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("播放实验室") },
        text = {
            Column(
                Modifier.fillMaxWidth().height(520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("当前网络", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (currentNetworkIsWifi) "系统检测：Wi-Fi" else "系统检测：非 Wi-Fi / 未识别",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(onClick = {
                        store.setNetworkMode(false)
                        draft = store.state.value.mobileConfig
                    }) { Text(if (!wifi) "当前：移动网" else "移动网配置") }
                    OutlinedButton(onClick = {
                        store.setNetworkMode(true)
                        draft = store.state.value.wifiConfig
                    }) { Text(if (wifi) "当前：Wi-Fi" else "Wi-Fi 配置") }
                }

                Text("一键方案", style = MaterialTheme.typography.titleMedium)
                PlaybackLabPreset.oneTap.forEach { preset ->
                    OutlinedButton(
                        onClick = {
                            draft = PlaybackLabConfig.forPreset(preset)
                            appliedNote = preset.title + " 已载入；点击底部“应用参数”生效。"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(preset.title)
                            Text(preset.summary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自动预热", style = MaterialTheme.typography.titleSmall)
                        Text("仅提前解析后续剧集资源地址，不预下载视频正文。", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = draft.prewarmEnabled, onCheckedChange = { draft = draft.copy(prewarmEnabled = it) })
                }

                Text("稳定播放延时： " + draft.delaySeconds + " 秒", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = draft.delaySeconds.toFloat(),
                    onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, delaySeconds = it.toInt()) },
                    valueRange = 0f..60f,
                    steps = 59
                )
                Text("预热深度： " + draft.resourceDepth + " 集", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = draft.resourceDepth.toFloat(),
                    onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, resourceDepth = it.toInt().coerceIn(1, 5)) },
                    valueRange = 1f..5f,
                    steps = 3
                )

                Text("内存预算目标： " + draft.ramLimitMiB + " MiB", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = draft.ramLimitMiB.toFloat(),
                    onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, ramLimitMiB = it.toInt().coerceIn(16, 4096)) },
                    valueRange = 16f..4096f
                )
                Text(
                    "该数值是设置目标，不会一次性分配内存。当前实现缓存播放资源元数据，不会把未统计的视频字节缓存伪报为 RAM 命中。",
                    style = MaterialTheme.typography.bodySmall
                )

                Text("视频闪存策略", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, diskModeId = "off", diskLimitMiB = 0)
                    }) { Text("关闭") }
                    OutlinedButton(onClick = {
                        draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, diskModeId = "on_demand", diskLimitMiB = 1024)
                    }) { Text("按需") }
                    OutlinedButton(onClick = {
                        draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, diskModeId = "active", diskLimitMiB = 2048)
                    }) { Text("主动") }
                }
                Text(
                    "安全边界：视频闪存缓存只作用于非受保护 HTTPS 直连媒体；Rust Core 受保护流、本地代理和带认证头的请求始终旁路。内存视频字节缓存和整集正文预取仍未接入，RAM 预算目前只是目标值，不会伪报 RAM 命中。",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )

                val stats = remember(statsRefreshKey, draft.diskModeId, draft.diskLimitMiB) {
                    engine.playbackLabStats()
                }
                Text("实时状态", style = MaterialTheme.typography.titleMedium)
                Text("预热状态： " + engine.state.value.prewarmStatus, style = MaterialTheme.typography.bodySmall)
                Text("资源预热条目： " + stats.resourceCacheEntries, style = MaterialTheme.typography.bodySmall)
                Text("资源元数据估算： " + stats.resourceCacheBytesEstimate + " B", style = MaterialTheme.typography.bodySmall)
                Text("闪存占用： " + (stats.diskUsedBytes / (1024L * 1024L)) + " / " +
                    (stats.diskLimitBytes / (1024L * 1024L)) + " MiB", style = MaterialTheme.typography.bodySmall)
                Text("闪存命中： " + stats.diskHitBytes + " B · 网络： " + stats.networkBytes + " B",
                    style = MaterialTheme.typography.bodySmall)
                Text(stats.diskStatus, style = MaterialTheme.typography.bodySmall)
                if (stats.diskError.isNotBlank()) {
                    Text(stats.diskError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = {
                    engine.clearPrewarmCache()
                    appliedNote = "已清除资源预热条目。"
                }, modifier = Modifier.fillMaxWidth()) { Text("清除资源预热缓存") }
                OutlinedButton(onClick = {
                    engine.clearMediaDiskCache()
                    appliedNote = "已请求清除视频闪存缓存；正在使用的缓存片段可能因系统锁定而保留。"
                }, modifier = Modifier.fillMaxWidth()) { Text("清除视频闪存缓存") }
                if (appliedNote.isNotBlank()) Text(appliedNote, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                val safe = draft.normalized()
                store.update(safe, forWifi = wifi)
                engine.configurePlaybackLab(safe)
                appliedNote = "参数已应用到当前播放器。"
            }) { Text("应用参数") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
