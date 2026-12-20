package com.beixiaoguo.mobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.beixiaoguo.core.BeixiaoguoClient
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.mobile.BuildConfig
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DecoderCapabilities
import com.beixiaoguo.player.DiagnosticExportMode
import com.beixiaoguo.player.DiagnosticLanDiscovery
import com.beixiaoguo.player.DiagnosticLanSender
import com.beixiaoguo.player.DiagnosticPeer
import com.beixiaoguo.player.DiagnosticSelfCheck
import com.beixiaoguo.player.PlaybackDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagnosticsCenterDialog(
    client: BeixiaoguoClient,
    repository: CoreCatalogRepository,
    engine: CorePlaybackEngine,
    captureUiSnapshot: () -> String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(DiagnosticExportMode.COMPACT) }
    var overview by remember { mutableStateOf(PlaybackDiagnostics.healthOverview()) }
    var preview by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var showLanPeers by remember { mutableStateOf(false) }
    var showDecoderDetails by remember { mutableStateOf(false) }
    var lanPeers by remember { mutableStateOf<List<DiagnosticPeer>>(emptyList()) }
    val discovery = remember(context) { DiagnosticLanDiscovery(context) }

    fun makeReport(exportMode: DiagnosticExportMode = mode): String {
        val playbackSnapshot = runCatching { engine.diagnosticsSnapshot() }.getOrDefault("")
        val uiSnapshot = runCatching { captureUiSnapshot() }.getOrDefault("")
        return PlaybackDiagnostics.buildReport(context, exportMode, playbackSnapshot, uiSnapshot)
    }

    fun refreshPreview() {
        overview = PlaybackDiagnostics.healthOverview()
        preview = makeReport()
    }

    LaunchedEffect(mode) { refreshPreview() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            overview = PlaybackDiagnostics.healthOverview()
        }
    }
    DisposableEffect(showLanPeers) {
        if (showLanPeers) discovery.start { lanPeers = it } else discovery.stop()
        onDispose { discovery.stop() }
    }

    val previewKb = preview.toByteArray(Charsets.UTF_8).size / 1024.0
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.95f).padding(8.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("贝小果诊断中心", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            String.format(Locale.US, "v%s · %s模式 · 当前 %.1f KB（上限 %.0f KB）",
                                BuildConfig.VERSION_NAME, mode.label, previewKb, mode.maxBytes / 1024.0),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "图片 OK:" + overview.imageSucceeded + " / 失败:" + overview.imageFailed +
                                " / 取消:" + overview.imageCancelled + "（内存:" + overview.imageMemoryHits +
                                " 磁盘:" + overview.imageDiskHits + " 网络:" + overview.imageNetworkHits + "）",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "明文:" + overview.imageCleartextFailed + " 403:" + overview.imageHttp403Failed +
                                " 解码:" + overview.imageDecodeFailed + " · 封面空:" + overview.catalogEmptyCovers +
                                " HTTP:" + overview.catalogHttpCovers + " HEIC:" + overview.catalogHeicCovers,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "播放起播:" + overview.playbackAttempts + " / 首帧:" + overview.playbackFirstFrames +
                                " / 错误:" + overview.errorEvents + "（播放:" + overview.playbackErrors +
                                " 目录:" + overview.catalogErrors + "） · HTTP错误:" + overview.httpErrors +
                                " · 首页派发:" + overview.feedPlayAttempts + " 首帧:" + overview.feedFirstFrames +
                                " · 折叠206:" + overview.mediaRangeSuccesses,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        overview.findings.take(3).forEach { finding ->
                            Text(
                                finding,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (finding.startsWith("P0")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            statusText = "正在启动 6 项只读体检…"
                            scope.launch {
                                val outcome = runCatching {
                                    DiagnosticSelfCheck.run(context, client, repository) { statusText = it }
                                }
                                busy = false
                                statusText = outcome.fold(
                                    { "体检完成：" + it.summary },
                                    { "体检中断：" + it.javaClass.simpleName + ": " + it.message.orEmpty().take(120) },
                                )
                                refreshPreview()
                            }
                        },
                    ) { Text(if (busy) "体检中…" else "一键全面体检") }

                    OutlinedButton(
                        enabled = !busy,
                        onClick = { mode = if (mode == DiagnosticExportMode.COMPACT) DiagnosticExportMode.DETAILED else DiagnosticExportMode.COMPACT },
                    ) { Text("模式：" + mode.label) }

                    OutlinedButton(
                        onClick = {
                            val report = makeReport()
                            preview = report
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Beixiaoguo Diagnostic", report))
                            val kb = report.toByteArray(Charsets.UTF_8).size / 1024.0
                            statusText = String.format(Locale.US, "已复制%s报告（%.1f KB）", mode.label, kb)
                            Toast.makeText(context, statusText, Toast.LENGTH_SHORT).show()
                        },
                    ) { Text("复制报告") }

                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            statusText = "正在写入 Downloads…"
                            val playbackSnapshot = runCatching { engine.diagnosticsSnapshot() }.getOrDefault("")
                            val uiSnapshot = runCatching { captureUiSnapshot() }.getOrDefault("")
                            scope.launch {
                                val exported = runCatching {
                                    PlaybackDiagnostics.exportToDownloads(context, playbackSnapshot, mode, uiSnapshot)
                                }
                                busy = false
                                statusText = exported.fold(
                                    { String.format(Locale.US, "已导出 %.1f KB → %s", it.bytesWritten / 1024.0, it.displayLocation) },
                                    { "导出失败：" + it.javaClass.simpleName + ": " + it.message.orEmpty().take(120) },
                                )
                            }
                        },
                    ) { Text("导出 TXT") }

                    OutlinedButton(onClick = { showDecoderDetails = true }) { Text("解码器详情") }

                    OutlinedButton(
                        onClick = {
                            val report = makeReport()
                            preview = report
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "贝小果 Android 诊断报告 v" + BuildConfig.VERSION_NAME)
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "分享诊断报告")) }
                                .onFailure { statusText = "无法打开系统分享：" + it.javaClass.simpleName }
                        },
                    ) { Text("系统分享") }

                    OutlinedButton(
                        enabled = !busy,
                        onClick = { showLanPeers = !showLanPeers },
                    ) { Text(if (showLanPeers) "收起局域网" else "局域网发送") }

                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            PlaybackDiagnostics.clear()
                            statusText = "正在清空诊断统计与本地日志…"
                            scope.launch {
                                PlaybackDiagnostics.flush()
                                refreshPreview()
                                busy = false
                                statusText = "已清空本次统计与本地日志"
                            }
                        },
                    ) { Text("清空本次统计") }
                }

                if (statusText.isNotBlank()) {
                    Text(statusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }

                if (showLanPeers) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("局域网诊断接收端（" + lanPeers.size + "）", style = MaterialTheme.typography.labelMedium)
                            if (lanPeers.isEmpty()) Text("正在搜索另一台设备上的「接收诊断」…", style = MaterialTheme.typography.bodySmall)
                            lanPeers.forEach { peer ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(peer.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(peer.host + ":" + peer.port, style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            busy = true
                                            val report = makeReport()
                                            preview = report
                                            scope.launch {
                                                val result = runCatching {
                                                    DiagnosticLanSender.send(
                                                        peer,
                                                        "贝小果 Android · " + Build.MANUFACTURER + " " + Build.MODEL,
                                                        BuildConfig.VERSION_NAME,
                                                        report,
                                                    )
                                                }
                                                busy = false
                                                statusText = result.fold(
                                                    { if (it.first) "已发送到 " + peer.label + "：" + it.second else "接收端拒绝：" + it.second },
                                                    { "发送失败：" + it.javaClass.simpleName + ": " + it.message.orEmpty().take(120) },
                                                )
                                            }
                                        },
                                    ) { Text("发送") }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text(
                    preview,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .background(Color(0xFF0E1014), RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState()).padding(10.dp),
                    color = Color(0xFFD7E2D9),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
        }
    }

    if (showDecoderDetails) {
        AlertDialog(
            onDismissRequest = { showDecoderDetails = false },
            title = { Text("本机视频解码器") },
            text = {
                Text(
                    DecoderCapabilities.report(),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()).padding(4.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = { TextButton(onClick = { showDecoderDetails = false }) { Text("关闭") } },
        )
    }
}
