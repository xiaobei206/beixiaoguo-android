package com.beixiaoguo.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DiskCacheMode
import com.beixiaoguo.player.EpisodeTransitionMode
import com.beixiaoguo.player.PlaybackLabConfig
import com.beixiaoguo.player.PlaybackLabPreset
import com.beixiaoguo.player.PlaybackLabStore
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private val LabGold = Color(0xFFE1BF72)
private val LabBackground = Color(0xFF101010)
private val LabPanel = Color(0xFF1B1B1B)
private val LabMuted = Color(0xFFB7B7B7)
private val LabText = Color(0xFFF4F0E7)
private val LabDivider = Color(0xFF39332A)

@Composable
internal fun PlaybackLabDialog(
    store: PlaybackLabStore,
    engine: CorePlaybackEngine,
    onDismiss: () -> Unit,
) {
    val state by store.state.collectAsState()
    val playback by engine.state.collectAsState()
    var editingWifi by remember(store) { mutableStateOf(state.isWifi) }
    var draft by remember(store, editingWifi) { mutableStateOf(state.configFor(editingWifi)) }
    val active = state.configFor(editingWifi)
    val dirty = draft != active
    var stats by remember { mutableStateOf(engine.playbackLabStats()) }
    var actionNote by remember { mutableStateOf("") }

    LaunchedEffect(engine) {
        while (true) {
            stats = engine.playbackLabStats()
            delay(1_000L)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.96f)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            shape = RoundedCornerShape(26.dp),
            color = LabBackground,
            contentColor = LabText,
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "播放实验室",
                            style = MaterialTheme.typography.headlineSmall,
                            color = LabGold,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "PLAYBACK LAB  ·  GEEK CONTROLS",
                            style = MaterialTheme.typography.labelSmall,
                            color = LabMuted,
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = LabGold),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                        Text("关闭")
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = LabDivider)

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(false, true).forEach { wifi ->
                        val selected = editingWifi == wifi
                        Surface(
                            modifier = Modifier.weight(1f).clickable {
                                editingWifi = wifi
                                draft = state.configFor(wifi)
                            },
                            shape = RoundedCornerShape(13.dp),
                            color = if (selected) Color(0xFF292315) else LabPanel,
                            border = BorderStroke(1.dp, if (selected) LabGold else Color(0xFF363636)),
                        ) {
                            Column(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    if (wifi) "Wi-Fi 模式" else "移动数据模式",
                                    color = if (selected) LabGold else LabText,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (wifi) "可提前准备更多剧集资源" else "兼顾流量与稳定播放",
                                    color = LabMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
                Text(
                    if (editingWifi == state.isWifi) {
                        "当前网络：${if (state.isWifi) "Wi-Fi" else "非 Wi-Fi"} · 正在编辑生效配置"
                    } else {
                        "当前网络：${if (state.isWifi) "Wi-Fi" else "非 Wi-Fi"} · 修改仅保存到另一种网络"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = LabMuted,
                )
                Spacer(Modifier.height(4.dp))

                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("一键方案", style = MaterialTheme.typography.titleLarge, color = LabText, fontWeight = FontWeight.SemiBold)
                        Text("一键套用整套预热参数；更细的设置可在下方逐项调整。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                    }

                    PlaybackLabPreset.oneTap.forEach { preset ->
                        val selected = draft.profileId == preset.id && !dirty
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                store.applyPreset(preset, editingWifi)
                                val updated = store.state.value.configFor(editingWifi)
                                draft = updated
                                if (editingWifi == state.isWifi) engine.configurePlaybackLab(updated)
                            },
                            shape = RoundedCornerShape(18.dp),
                            color = if (selected) Color(0xFF292315) else LabPanel,
                            border = BorderStroke(1.dp, if (selected) LabGold else Color(0xFF363636)),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) Color(0xFF40351C) else Color(0xFF282828),
                                ) {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = if (selected) LabGold else LabMuted,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            preset.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) LabGold else LabText,
                                        )
                                        if (preset == PlaybackLabPreset.DEFAULT) {
                                            Text("普通设备推荐", style = MaterialTheme.typography.labelSmall, color = LabMuted)
                                        }
                                    }
                                    Text(preset.summary, style = MaterialTheme.typography.bodySmall, color = LabMuted)
                                    Text(
                                        "延时 ${preset.delaySeconds} 秒  ·  资源预热 ${preset.resourceDepth} 集  ·  首页缓冲 ${preset.homeFeedBufferCount} 部",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) LabGold else LabText,
                                    )
                                    Text(
                                        "RAM 字节缓存：${if (preset.ramCacheEnabled) "开启" else "关闭"}  ·  目标 ${preset.ramLimitMiB} MiB  ·  闪存：${DiskCacheMode.fromId(preset.diskModeId).title}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) LabGold else LabMuted,
                                    )
                                }
                                if (selected) Text("已选", color = LabGold, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    HorizontalDivider(color = LabDivider)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Geek 参数", style = MaterialTheme.typography.titleLarge, color = LabGold, fontWeight = FontWeight.SemiBold)
                        Text("下列参数直接控制播放器的真实预热与缓存策略。修改后点击底部“应用参数”。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("自动预热", style = MaterialTheme.typography.titleMedium, color = LabText)
                            Text("提前解析后续剧集播放资源，关闭后不再主动预热。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        }
                        Switch(
                            checked = draft.prewarmEnabled,
                            onCheckedChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, prewarmEnabled = it) },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("稳定播放延时", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                            Text("${draft.delaySeconds} 秒", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                        }
                        Text("范围 0–60 秒，越小越早开始准备下一集播放资源；0 表示立即预热。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Slider(
                            value = draft.delaySeconds.toFloat(),
                            onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, delaySeconds = it.roundToInt()) },
                            valueRange = 0f..60f,
                            steps = 59,
                            colors = SliderDefaults.colors(
                                thumbColor = LabGold,
                                activeTrackColor = LabGold,
                                inactiveTrackColor = Color(0xFF484848),
                                activeTickColor = LabBackground,
                                inactiveTickColor = Color(0xFF686868),
                            ),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("资源预热深度", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                            Text("${draft.resourceDepth} 集", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                        }
                        Text("范围 1–10 集。提前向 Rust Core 解析后续剧集的可用流信息；这是资源解析预热，不会自动下载整集视频。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Slider(
                            value = draft.resourceDepth.toFloat(),
                            onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, resourceDepth = it.roundToInt().coerceIn(1, 10)) },
                            valueRange = 1f..10f,
                            steps = 8,
                            colors = SliderDefaults.colors(
                                thumbColor = LabGold,
                                activeTrackColor = LabGold,
                                inactiveTrackColor = Color(0xFF484848),
                                activeTickColor = LabBackground,
                                inactiveTickColor = Color(0xFF686868),
                            ),
                        )
                    }

                    HorizontalDivider(color = LabDivider)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("首页向后缓冲", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                            Text(if (draft.homeFeedBufferCount == 0) "关闭" else "${draft.homeFeedBufferCount} 部", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "预取后续短剧的详情和首集播放资源，滑动到下一部时更容易接上。0 表示关闭；最多 8 部。不是整集下载。设置写入本机配置，重启后保留；视频字节是否落闪存仍由下方闪存缓存策略决定。",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabMuted,
                        )
                        Slider(
                            value = draft.homeFeedBufferCount.toFloat(),
                            onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedBufferCount = it.roundToInt().coerceIn(0, 8)) },
                            valueRange = 0f..8f,
                            steps = 7,
                            colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                        )
                    }

                    HorizontalDivider(color = LabDivider)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("连播切集引擎", style = MaterialTheme.typography.titleLarge, color = LabGold, fontWeight = FontWeight.SemiBold)
                        Text("方案 A 在非受保护 HTTPS 直连媒体上可用单播放器队列预排；CENC 受保护流保持 Rust Core 单代理安全回退。方案 B 暂未启用第二播放器双核渲染，选择后会明确显示单核回退状态。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        EpisodeTransitionMode.entries.forEach { mode ->
                            val selected = draft.transitionModeId == mode.id
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, transitionModeId = mode.id)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) Color(0xFF292315) else LabPanel,
                                border = BorderStroke(1.dp, if (selected) LabGold else Color(0xFF363636)),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(mode.title, color = if (selected) LabGold else LabText, fontWeight = FontWeight.SemiBold)
                                    Text(mode.summary, color = LabMuted, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (draft.transitionModeId != EpisodeTransitionMode.CLASSIC.id) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("队列提前量", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text(if (draft.queueLeadSeconds == 0) "资源就绪即入队" else "${draft.queueLeadSeconds} 秒", color = LabGold, fontWeight = FontWeight.SemiBold)
                            }
                            Slider(
                                value = draft.queueLeadSeconds.toFloat(),
                                onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, queueLeadSeconds = it.roundToInt().coerceIn(0, 120)) },
                                valueRange = 0f..120f,
                                steps = 119,
                                colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                            )
                            Text("跨季预排尚未接入；到本季末集仍使用既有跨季解析。双核接力参数已持久化，但当前不会创建副播放器。", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD6C7A3))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("自动连播不弹控制栏", style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text("自动切集首帧后隐藏控制栏；手动操作仍可唤出。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                            }
                            Switch(
                                checked = draft.suppressControlsOnAutoNext,
                                onCheckedChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, suppressControlsOnAutoNext = it) },
                            )
                        }
                    }

                    HorizontalDivider(color = LabDivider)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("RAM 视频字节缓存", style = MaterialTheme.typography.titleLarge, color = LabGold, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("启用 RAM 缓存", style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text("缓存播放器实际读取的字节。普通 HTTPS 按闪存策略缓存；受保护 CENC loopback 只进程内 RAM 命中，永不进入 SimpleCache。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                            }
                            Switch(checked = draft.ramCacheEnabled, onCheckedChange = {
                                draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, ramCacheEnabled = it)
                            })
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("RAM 目标容量", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text("${draft.ramLimitMiB} MiB", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                            }
                            Text("这是容量上限；实际生效值会保留应用堆内存余量，并在状态区显示。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                            Slider(
                                value = draft.ramLimitMiB.toFloat(),
                                onValueChange = {
                                    val next = if (it <= 16f) 16 else (it / 64f).roundToInt().times(64).coerceIn(16, 4096)
                                    draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, ramLimitMiB = next)
                                },
                                valueRange = 16f..4096f,
                                colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("保留前序剧集", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text(if (draft.backCacheEpisodes == 0) "不限集数" else "${draft.backCacheEpisodes} 集", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                            }
                            Text("范围 0–50 集。0 表示不按集数主动淘汰历史，由 RAM LRU 在预算满时回收。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                            Slider(
                                value = draft.backCacheEpisodes.toFloat(),
                                onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, backCacheEpisodes = it.roundToInt().coerceIn(0, 50)) },
                                valueRange = 0f..50f,
                                steps = 49,
                                colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(color = LabDivider)
                            Text("媒体正文预取", style = MaterialTheme.typography.titleLarge, color = LabGold, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("预热后续媒体正文", style = MaterialTheme.typography.titleMedium, color = LabText)
                                    Text("只对不带鉴权/能力头的普通 HTTPS 直连流预读；CENC 与敏感请求自动跳过正文预取。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                                }
                                Switch(
                                    checked = draft.mediaPrefetchEnabled,
                                    onCheckedChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, mediaPrefetchEnabled = it) },
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("额外正文缓存集数", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text("${draft.mediaPrefetchDepth} 集", color = LabGold, fontWeight = FontWeight.SemiBold)
                            }
                            Slider(
                                value = draft.mediaPrefetchDepth.toFloat(),
                                onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, mediaPrefetchDepth = it.roundToInt().coerceIn(0, 50)) },
                                valueRange = 0f..50f,
                                steps = 49,
                                enabled = draft.mediaPrefetchEnabled,
                                colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("每集正文预取上限", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                                Text(if (draft.prefetchLimitMiB == 0) "尽量整集" else "${draft.prefetchLimitMiB} MiB", color = LabGold, fontWeight = FontWeight.SemiBold)
                            }
                            Text("0 表示尽量读到整集结束（未知长度最多读 1 GiB）；其余值按 16 MiB 步进设置，最大 1024 MiB。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                            Slider(
                                value = draft.prefetchLimitMiB.toFloat(),
                                onValueChange = {
                                    val limit = if (it < 8f) 0 else (it / 16f).roundToInt().times(16).coerceIn(16, 1024)
                                    draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, prefetchLimitMiB = limit)
                                },
                                valueRange = 0f..1024f,
                                enabled = draft.mediaPrefetchEnabled,
                                colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                            )
                        }
                        Text("安全边界：受保护 CENC 只能走进程内 RAM 缓存；永不写入 SimpleCache/闪存，也不持久化或记录 X-BXG-Capability。普通媒体正文预取仅对无敏感头的 HTTPS 直连流执行。", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD6C7A3))
                    }

                    HorizontalDivider(color = LabDivider)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("内部存储缓存", style = MaterialTheme.typography.titleLarge, color = LabGold, fontWeight = FontWeight.SemiBold)
                        Text("闪存策略", style = MaterialTheme.typography.titleMedium, color = LabText)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                            DiskCacheMode.entries.forEach { mode ->
                                val selected = draft.diskModeId == mode.id
                                Surface(
                                    modifier = Modifier.weight(1f).clickable {
                                        val nextLimit = when {
                                            mode == DiskCacheMode.OFF -> 0
                                            draft.diskLimitMiB <= 0 -> if (mode == DiskCacheMode.ACTIVE) 2048 else 1024
                                            else -> draft.diskLimitMiB
                                        }
                                        draft = draft.copy(
                                            profileId = PlaybackLabPreset.CUSTOM.id,
                                            diskModeId = mode.id,
                                            diskLimitMiB = nextLimit,
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) Color(0xFF292315) else LabPanel,
                                    border = BorderStroke(1.dp, if (selected) LabGold else Color(0xFF363636)),
                                ) {
                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(mode.title, color = if (selected) LabGold else LabText, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        Text(mode.summary, color = LabMuted, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("内部存储上限", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = LabText)
                            Text("${draft.diskLimitMiB} MiB", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = draft.diskLimitMiB.toFloat(),
                            onValueChange = {
                                val value = ((it / 256f).roundToInt() * 256).coerceIn(0, 16 * 1024)
                                draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, diskLimitMiB = value)
                            },
                            valueRange = 0f..(16 * 1024).toFloat(),
                            colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF1F1C16),
                            border = BorderStroke(1.dp, Color(0xFF3E3524)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "Rust Core 安全边界：闪存缓存仅作用于非受保护 HTTPS 直连媒体；带凭证请求不进入缓存；受保护 CENC 流与本机 loopback 代理永不落盘，仅允许进程内 RAM 缓存。",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD6C7A3),
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LabPanel, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("实时预热状态", style = MaterialTheme.typography.titleMedium, color = LabGold, fontWeight = FontWeight.SemiBold)
                        Text(playback.prewarmStatus, style = MaterialTheme.typography.bodyMedium, color = LabText)
                        val episodes = playback.prewarmEpisodes
                        Text(
                            if (episodes.isEmpty()) "本轮已准备：暂无" else "本轮已准备：" + episodes.joinToString("、") { "第 ${it + 1} 集" },
                            style = MaterialTheme.typography.bodySmall,
                            color = LabMuted,
                        )
                        Text(
                            if (playback.workId.isBlank()) "当前没有打开剧集播放器。" else "当前播放：${playback.workTitle} · 第 ${playback.episodeIndex + 1} 集",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabMuted,
                        )
                        HorizontalDivider(color = LabDivider)
                        Text("切集引擎：${playback.transitionStatus}", style = MaterialTheme.typography.bodySmall, color = LabText)
                        Text("上次切集首帧：${playback.lastSwitchLatencyMs?.let { "${it} ms" } ?: "暂无"} · ${if (playback.lastTransitionWasAuto) "自动" else "手动/初次"}", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Text("正文预取累计：${labBytes(stats.prefetchedBytes)}", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Text("资源预热缓存：${stats.resourceCacheEntries} 集 · 约 ${labBytes(stats.resourceCacheBytesEstimate)}", style = MaterialTheme.typography.bodySmall, color = LabText)
                        Text(
                            "内部存储：${if (stats.diskCacheInitialized) labBytes(stats.diskUsedBytes) else "尚未初始化"} / ${if (stats.diskLimitBytes == 0L) "0 MiB" else labBytes(stats.diskLimitBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabText,
                        )
                        Text("闪存状态：${stats.diskStatus}", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Text(
                            "RAM：${if (draft.ramCacheEnabled) "启用" else "关闭"} · 实际预算 ${labBytes(stats.memoryEffectiveBudgetBytes)} / 目标 ${labBytes(stats.memoryTargetBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabText,
                        )
                        Text(
                            "RAM 已分配 ${labBytes(stats.memoryAllocatedBytes)} · 有效数据 ${labBytes(stats.memoryCachedBytes)} · 命中 ${labBytes(stats.memoryHitBytes)} · ${stats.memoryCachedEpisodes} 集",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabMuted,
                        )
                        Text("闪存命中：${labBytes(stats.diskHitBytes)} · 网络读取：${labBytes(stats.networkBytes)}", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        if (stats.diskError.isNotBlank()) {
                            Text("闪存异常，已回退直读：${stats.diskError}", style = MaterialTheme.typography.bodySmall, color = Color(0xFFE5A190))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    engine.clearPrewarmCache()
                                    actionNote = "已清除资源预热缓存"
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color(0xFF474137)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = LabText),
                            ) { Text("清预热缓存", maxLines = 1) }
                            OutlinedButton(
                                onClick = {
                                    engine.clearMediaDiskCache()
                                    actionNote = "已请求清除视频闪存缓存"
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color(0xFF474137)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = LabText),
                            ) { Text("清闪存缓存", maxLines = 1) }
                            OutlinedButton(
                                onClick = {
                                    engine.clearMediaRamCache()
                                    actionNote = "已清除 RAM 视频字节缓存"
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color(0xFF474137)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = LabText),
                            ) { Text("清 RAM", maxLines = 1) }
                        }
                        if (actionNote.isNotBlank()) {
                            Text(actionNote, style = MaterialTheme.typography.labelSmall, color = LabGold)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                HorizontalDivider(color = LabDivider)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            store.applyPreset(PlaybackLabPreset.DEFAULT, editingWifi)
                            val reset = store.state.value.configFor(editingWifi)
                            draft = reset
                            if (editingWifi == state.isWifi) engine.configurePlaybackLab(reset)
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = LabMuted),
                    ) { Text("恢复默认") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val safe = draft.normalized()
                            store.update(safe, forWifi = editingWifi)
                            draft = safe
                            if (editingWifi == state.isWifi) engine.configurePlaybackLab(safe)
                        },
                        enabled = dirty,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LabGold,
                            contentColor = LabBackground,
                            disabledContainerColor = Color(0xFF353535),
                            disabledContentColor = LabMuted,
                        ),
                    ) { Text("应用参数") }
                }
                if (dirty) {
                    Text(
                        "有尚未应用的修改",
                        modifier = Modifier.align(Alignment.End).padding(top = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = LabGold,
                    )
                }
            }
        }
    }
}

private fun labBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    return when {
        value >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GiB", value.toDouble() / (1024.0 * 1024.0 * 1024.0))
        value >= 1024L * 1024L -> "${value / (1024L * 1024L)} MiB"
        value >= 1024L -> "${value / 1024L} KiB"
        else -> "$value B"
    }
}