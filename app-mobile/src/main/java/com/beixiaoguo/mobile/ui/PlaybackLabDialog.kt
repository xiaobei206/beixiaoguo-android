package com.beixiaoguo.mobile.ui

import com.beixiaoguo.mobile.HomeColdStartCache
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
import com.beixiaoguo.player.PlaybackLabStats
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
    homeColdStartCache: HomeColdStartCache,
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
    var showHomeFeedSettings by remember { mutableStateOf(false) }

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
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { showHomeFeedSettings = true },
                    shape = RoundedCornerShape(14.dp),
                    color = LabPanel,
                    border = BorderStroke(1.dp, Color(0xFF51452D)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("首页刷剧与冷启动设置 ›", color = LabGold, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("首页预热、RAM 命中切换、冷启动快照与片头缓存", color = LabMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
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
                        val presetCfg = PlaybackLabConfig.forPreset(preset)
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
                                        "延时 ${preset.delaySeconds} 秒  ·  资源预热 ${preset.resourceDepth} 集  ·  首页元数据 ${presetCfg.homeFeedMetaDepth} 部 / 正文 ${presetCfg.homeFeedBodyDepth} 部",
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
                        Text("范围 1–20 集。提前向 Rust Core 解析后续剧集的可用流信息；这是资源解析预热，不会自动下载整集视频。", style = MaterialTheme.typography.bodySmall, color = LabMuted)
                        Slider(
                            value = draft.resourceDepth.toFloat(),
                            onValueChange = { draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, resourceDepth = it.roundToInt().coerceIn(1, 20)) },
                            valueRange = 1f..20f,
                            steps = 18,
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
                                    val next = (it / 64f).roundToInt().times(64).coerceIn(64, 8192)
                                    draft = draft.copy(profileId = PlaybackLabPreset.CUSTOM.id, ramLimitMiB = next)
                                },
                                valueRange = 64f..8192f,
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
                        Text("设备物理内存：总 ${labBytes(stats.deviceTotalMemoryBytes)} · 可用 ${labBytes(stats.deviceAvailableMemoryBytes)}", style = MaterialTheme.typography.bodySmall, color = LabText)
                        Text(
                            "RAM 已分配 ${labBytes(stats.memoryAllocatedBytes)} · 有效数据 ${labBytes(stats.memoryCachedBytes)} · 命中 ${labBytes(stats.memoryHitBytes)} · ${stats.memoryCachedEpisodes} 集",
                            style = MaterialTheme.typography.bodySmall,
                            color = LabMuted,
                        )
                        Text("首页正文已预热：${stats.homeFeedWarmedWorks} 部", style = MaterialTheme.typography.bodySmall, color = LabGold)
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
    if (showHomeFeedSettings) {
        HomeFeedSettingsDialog(
            config = draft,
            stats = stats,
            onChange = { draft = it },
            onApply = {
                val safe = draft.normalized()
                store.update(safe, forWifi = editingWifi)
                draft = safe
                if (editingWifi == state.isWifi) engine.configurePlaybackLab(safe)
                actionNote = "首页刷剧与冷启动设置已应用"
                showHomeFeedSettings = false
            },
            onClearCache = {
                homeColdStartCache.clear()
                actionNote = "首页冷启动元数据与片头缓存已清除"
            },
            onDismiss = { showHomeFeedSettings = false },
        )
    }
}

@Composable
private fun HomeFeedSettingsDialog(
    config: PlaybackLabConfig,
    stats: PlaybackLabStats,
    onChange: (PlaybackLabConfig) -> Unit,
    onApply: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).padding(horizontal = 8.dp, vertical = 6.dp),
            shape = RoundedCornerShape(24.dp),
            color = LabBackground,
            contentColor = LabText,
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("首页刷剧与冷启动设置", color = LabGold, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Wi-Fi / 移动数据分别保存；正文只使用堆外 RAM 预算。", color = LabMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onDismiss) { Text("返回") }
                }
                HorizontalDivider(color = LabDivider)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (!config.ramCacheEnabled) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF2B1F14),
                            border = BorderStroke(1.dp, LabGold),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("当前未开启 RAM 视频字节缓存，首页正文预热与 RAM 秒滑不会生效。", color = LabGold, style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(
                                    onClick = {
                                        onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, ramCacheEnabled = true, ramLimitMiB = config.ramLimitMiB.coerceAtLeast(256)))
                                    },
                                    border = BorderStroke(1.dp, LabGold),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LabGold),
                                ) { Text("一键开启 RAM 缓存（256 MiB）") }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("首页预热", color = LabText, style = MaterialTheme.typography.titleMedium)
                            Text("在当前作品附近预解析可播放的分集资源。", color = LabMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = config.homeFeedPrewarmEnabled, onCheckedChange = { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedPrewarmEnabled = it)) })
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("切换方式", color = LabText, style = MaterialTheme.typography.titleMedium)
                        listOf("classic" to "经典切换", "instant_ram" to "RAM 命中优先").forEach { (id, title) ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedTransitionModeId = id)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (config.homeFeedTransitionModeId == id) Color(0xFF292315) else LabPanel,
                                border = BorderStroke(1.dp, if (config.homeFeedTransitionModeId == id) LabGold else Color(0xFF363636)),
                            ) { Text(title, modifier = Modifier.padding(12.dp), color = if (config.homeFeedTransitionModeId == id) LabGold else LabText) }
                        }
                    }
                    HomeDepthSlider(
                        title = "首页元数据深度", value = config.homeFeedMetaDepth,
                        description = "0–30 部。决定后台最多提前解析多少部作品，不阻塞当前首屏。", min = 0, max = 30,
                    ) { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedMetaDepth = it)) }
                    HomeDepthSlider(
                        title = "正文预热深度", value = config.homeFeedBodyDepth,
                        description = "0–20 部。普通 HTTPS 正文与安全闲置时的 CENC 代理正文只进堆外 RAM。", min = 0, max = 20,
                    ) { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedBodyDepth = it)) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("单集正文预热上限", color = LabText, style = MaterialTheme.typography.titleMedium)
                        Text(if (config.homeFeedBodyCapMiB == 0) "整集（完整资源能放入空闲 RAM 预算才尝试）" else "${config.homeFeedBodyCapMiB} MiB", color = LabGold, fontWeight = FontWeight.SemiBold)
                        listOf(0, 4, 8, 16, 32, 64, 128).chunked(4).forEach { rowValues ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowValues.forEach { value ->
                                    OutlinedButton(
                                        onClick = { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedBodyCapMiB = value)) },
                                        modifier = Modifier.weight(1f),
                                        border = BorderStroke(1.dp, if (config.homeFeedBodyCapMiB == value) LabGold else Color(0xFF474137)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (config.homeFeedBodyCapMiB == value) LabGold else LabText),
                                    ) { Text(if (value == 0) "整集" else value.toString(), maxLines = 1) }
                                }
                                repeat(4 - rowValues.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    HomeDepthSlider(
                        title = "跨作品后退缓存", value = config.homeFeedBackCacheWorks,
                        description = "0–20 部。0 不按作品数量淘汰历史，由 RAM LRU 按预算回收。", min = 0, max = 20,
                        tail = if (config.homeFeedBackCacheWorks == 0) "LRU 不限" else "${config.homeFeedBackCacheWorks} 部",
                    ) { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeFeedBackCacheWorks = it)) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("冷启动缓存方式", color = LabText, style = MaterialTheme.typography.titleMedium)
                        listOf(
                            "off" to "关闭",
                            "metadata_only" to "仅元数据（推荐）",
                            "metadata_and_clear_starter" to "元数据 + 普通 HTTPS 片头",
                        ).forEach { (id, title) ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeColdStartCacheModeId = id)) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (config.homeColdStartCacheModeId == id) Color(0xFF292315) else LabPanel,
                                border = BorderStroke(1.dp, if (config.homeColdStartCacheModeId == id) LabGold else Color(0xFF363636)),
                            ) { Text(title, modifier = Modifier.padding(12.dp), color = if (config.homeColdStartCacheModeId == id) LabGold else LabText) }
                        }
                        Text("CENC 永不写入磁盘；可选片头只复制进程 RAM 中已缓存的普通 HTTPS 字节，不在退后台时联网。", color = LabMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    HomeDepthSlider(
                        title = "普通 HTTPS 片头预算", value = config.homeColdStartStarterLimitMiB,
                        description = "8–256 MiB，供最多前三部作品共用。", min = 8, max = 256, steps = 30,
                    ) { onChange(config.copy(profileId = PlaybackLabPreset.CUSTOM.id, homeColdStartStarterLimitMiB = it)) }
                    HorizontalDivider(color = LabDivider)
                    Text("RAM 目标：${labBytes(stats.memoryTargetBytes)} · 实际生效预算：${labBytes(stats.memoryEffectiveBudgetBytes)}", color = LabText)
                    Text("设备物理内存：总 ${labBytes(stats.deviceTotalMemoryBytes)} · 可用 ${labBytes(stats.deviceAvailableMemoryBytes)}", color = LabText, style = MaterialTheme.typography.bodySmall)
                    Text("RAM 已分配：${labBytes(stats.memoryAllocatedBytes)} · 有效数据：${labBytes(stats.memoryCachedBytes)} · 命中：${labBytes(stats.memoryHitBytes)}", color = LabMuted, style = MaterialTheme.typography.bodySmall)
                    Text("首页正文已预热：${stats.homeFeedWarmedWorks} 部", color = LabGold, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Color(0xFF51452D)), colors = ButtonDefaults.outlinedButtonColors(contentColor = LabGold)) { Text("清除首页冷启动缓存") }
                }
                HorizontalDivider(color = LabDivider)
                Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(contentColor = LabMuted)) { Text("返回") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onApply, colors = ButtonDefaults.buttonColors(containerColor = LabGold, contentColor = Color(0xFF19140A))) { Text("应用设置") }
                }
            }
        }
    }
}

@Composable
private fun HomeDepthSlider(
    title: String,
    value: Int,
    description: String,
    min: Int,
    max: Int,
    steps: Int = (max - min - 1).coerceAtLeast(0),
    tail: String = "${value} 部",
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), color = LabText, style = MaterialTheme.typography.titleMedium)
            Text(tail, color = LabGold, fontWeight = FontWeight.SemiBold)
        }
        Text(description, color = LabMuted, style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = steps,
            colors = SliderDefaults.colors(thumbColor = LabGold, activeTrackColor = LabGold, inactiveTrackColor = Color(0xFF484848)),
        )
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