package com.beixiaoguo.mobile

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.view.View
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DanmakuOverlayView
import com.beixiaoguo.player.PlaybackSnapshot
import com.beixiaoguo.player.SleepTimer
import kotlinx.coroutines.delay

@Composable
internal fun ImmersivePlayerScreen(
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    activeDetail: WorkDetail,
    danmakuComments: List<DanmakuComment>,
    danmakuEnabled: Boolean,
    isFavorite: Boolean,
    isFollowing: Boolean,
    onToggleDanmaku: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleFollowUp: () -> Unit,
    onBack: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenPlaybackLab: () -> Unit,
    onOpenCast: () -> Unit,
    onOpenSearch: () -> Unit,
    onCheckUpdates: () -> Unit,
    onResetAnonymousDevice: () -> Unit,
    onShowLicense: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val clipboard = LocalClipboardManager.current
    val configuration = LocalConfiguration.current
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var showMore by rememberSaveable { mutableStateOf(false) }
    var showSleepTimer by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showSeriesInfo by rememberSaveable { mutableStateOf(false) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    var touchLocked by rememberSaveable { mutableStateOf(false) }
    var holdingSpeed by remember { mutableStateOf(false) }
    var restoreSpeed by remember { mutableFloatStateOf(playback.speed) }
    var toastText by remember { mutableStateOf("") }
    var seekFraction by remember(playback.episodeId) { mutableFloatStateOf(0f) }
    var dragging by remember(playback.episodeId) { mutableStateOf(false) }
    val latestPosition by rememberUpdatedState(playback.positionMs)
    val latestDuration by rememberUpdatedState(playback.durationMs)
    val latestSpeed by rememberUpdatedState(playback.speed)
    val view = LocalView.current


    LaunchedEffect(controlsVisible, touchLocked, playback.isPlaying, showMore, showSleepTimer, showStats) {
        if (!controlsVisible || touchLocked || !playback.isPlaying || showMore || showSleepTimer || showStats) return@LaunchedEffect
        delay(3_000L)
        controlsVisible = false
    }
    LaunchedEffect(toastText) {
        if (toastText.isBlank()) return@LaunchedEffect
        val shown = toastText
        delay(2_000L)
        if (toastText == shown) toastText = ""
    }
    DisposableEffect(view, playback.isPlaying) {
        view.keepScreenOn = playback.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(activity, landscape) {
        val decor = activity?.window?.decorView
        val previous = decor?.systemUiVisibility ?: 0
        if (landscape) {
            decor?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        onDispose { decor?.systemUiVisibility = previous }
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { TextureView(it).also(engine::attach) },
            modifier = Modifier.fillMaxSize(),
            onRelease = { engine.detach(it) }
        )
        AndroidView(
            factory = { DanmakuOverlayView(it).apply { setComments(danmakuComments) } },
            update = {
                it.setComments(danmakuComments)
                it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
            },
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().pointerInput(playback.workId, playback.episodeId) {
            detectTapGestures(
                onTap = {
                    if (touchLocked) {
                        toastText = "触摸已锁定，请点击顶部解锁按钮"
                    } else if (!holdingSpeed) {
                        controlsVisible = !controlsVisible
                    }
                },
                onDoubleTap = { offset ->
                    if (touchLocked) {
                        toastText = "触摸已锁定"
                    } else {
                        val duration = latestDuration
                        if (duration > 0L) {
                            val delta = if (offset.x < size.width / 2f) -10_000L else 10_000L
                            val target = (latestPosition + delta).coerceIn(0L, duration)
                            engine.seekTo(target)
                            toastText = if (delta < 0L) "快退 10 秒" else "快进 10 秒"
                            controlsVisible = true
                        }
                    }
                },
                onLongPress = {
                    if (!touchLocked && !holdingSpeed) {
                        restoreSpeed = latestSpeed
                        holdingSpeed = true
                        engine.setSpeed(2f)
                        toastText = "长按临时 2×"
                    }
                },
                onPress = {
                    tryAwaitRelease()
                    if (holdingSpeed) {
                        engine.setSpeed(restoreSpeed)
                        holdingSpeed = false
                        toastText = "恢复 " + playerSpeed(restoreSpeed) + "×"
                    }
                }
            )
        })

        if (toastText.isNotBlank()) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 78.dp),
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(toastText, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }

        if (controlsVisible) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onBack) { Text("‹ 返回", color = Color.White) }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            playback.workTitle.ifBlank { activeDetail.card.title },
                            color = Color.White, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            playback.episodeTitle.ifBlank { "第 " + (playback.episodeIndex + 1) + " 集" },
                            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall,
                            maxLines = 1
                        )
                    }
                    TextButton(onClick = {
                        touchLocked = !touchLocked
                        if (activity != null) {
                            activity.requestedOrientation = if (touchLocked) {
                                ActivityInfo.SCREEN_ORIENTATION_LOCKED
                            } else if (landscape) {
                                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                        }
                        controlsVisible = true
                        toastText = if (touchLocked) "已锁定触摸与自动旋转" else "已解除触摸与自动旋转锁"
                    }) { Text(if (touchLocked) "🔓 解锁" else "🔒 锁定", color = Color.White) }
                    if (landscape || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
                        configuration.smallestScreenWidthDp >= 600
                    ) {
                        PlayerStatusBadge()
                    }
                    TextButton(onClick = { if (!touchLocked) showMore = true }) { Text("⋯ 更多", color = Color.White) }
                }

                if (!touchLocked) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { engine.previousEpisode() }, enabled = playback.episodeIndex > 0) {
                            Text("上一集", color = Color.White)
                        }
                        Surface(
                            shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.5f),
                            modifier = Modifier.size(76.dp).clickable { engine.pauseOrResume() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(if (playback.isPlaying) "Ⅱ" else "▶", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                        TextButton(
                            onClick = { engine.nextEpisode() },
                            enabled = activeDetail.episodes.isNotEmpty() && playback.episodeIndex + 1 < activeDetail.episodes.size
                        ) { Text("下一集", color = Color.White) }
                    }
                }
                Spacer(Modifier.weight(1f))

                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))))
                        .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 18.dp)
                ) {
                    Text(
                        activeDetail.card.title, color = Color.White, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(activeDetail.episodes.size.coerceAtLeast(activeDetail.card.episodeCount).toString() + " 集",
                            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                        Text(playback.variantTitle.ifBlank { "自动清晰度" },
                            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            landscape = !landscape
                            activity?.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }) { Text(if (landscape) "退出横屏" else "横屏", color = Color.White) }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(playerClock(playback.positionMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = if (dragging) seekFraction else if (playback.durationMs > 0L)
                                (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                            onValueChange = { seekFraction = it; dragging = true },
                            onValueChangeFinished = {
                                if (playback.durationMs > 0L) engine.seekTo((playback.durationMs.toDouble() * seekFraction).toLong())
                                dragging = false
                            },
                            enabled = playback.durationMs > 0L,
                            modifier = Modifier.weight(1f)
                        )
                        Text(playerClock(playback.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = onOpenEpisodes) { Text("选集") }
                        OutlinedButton(onClick = onOpenQuality, enabled = playback.availableVariants.isNotEmpty()) { Text("清晰度") }
                        OutlinedButton(onClick = onOpenSpeed) { Text(playerSpeed(playback.speed) + "×") }
                        TextButton(onClick = onToggleDanmaku) { Text(if (danmakuEnabled) "弹幕开" else "弹幕关", color = Color.White) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onToggleFavorite) { Text(if (isFavorite) "★ 已收藏" else "☆ 收藏", color = Color.White) }
                        TextButton(onClick = onToggleFollowUp) { Text(if (isFollowing) "♥ 已追更" else "♡ 追更", color = Color.White) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { engine.setAutoPlayNext(!playback.autoPlayNext) }) {
                            Text(if (playback.autoPlayNext) "连播开" else "连播关", color = Color.White)
                        }
                    }
                    if (playback.status == "failed") {
                        Text(playback.message.ifBlank { "播放失败" }, color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { engine.play(activeDetail, playback.episodeIndex, playback.positionMs) }) { Text("重试", color = Color.White) }
                    } else if (playback.status == "buffering" || playback.status == "loading") {
                        Text(playback.message, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                }
            }
        }
    }

    if (showMore) {
        AlertDialog(
            onDismissRequest = { showMore = false },
            title = { Text("播放更多") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { showMore = false; showSleepTimer = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("定时关闭 · " + sleepTimerLabel(playback))
                    }
                    TextButton(onClick = { showMore = false; onOpenPlaybackLab() }, modifier = Modifier.fillMaxWidth()) { Text("播放实验室") }
                    TextButton(onClick = { showMore = false; onOpenCast() }, modifier = Modifier.fillMaxWidth()) { Text("自建投屏 / 接力播放") }
                    TextButton(onClick = { showMore = false; onOpenSearch() }, modifier = Modifier.fillMaxWidth()) { Text("播中搜索") }
                    TextButton(onClick = {
                        showMore = false
                        if (Build.VERSION.SDK_INT >= 26 && activity != null &&
                            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) == true
                        ) {
                            activity.enterPictureInPictureMode(
                                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                            )
                        } else {
                            toastText = "当前设备不支持画中画"
                            controlsVisible = true
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("画中画") }
                    TextButton(onClick = { showMore = false; showStats = true }, modifier = Modifier.fillMaxWidth()) { Text("播放诊断 / Stats for nerds") }
                    TextButton(onClick = { showMore = false; showSeriesInfo = true }, modifier = Modifier.fillMaxWidth()) { Text("剧集详情") }
                    TextButton(onClick = { showMore = false; onCheckUpdates() }, modifier = Modifier.fillMaxWidth()) { Text("立即检查更新") }
                    TextButton(onClick = { showMore = false; showResetConfirm = true }, modifier = Modifier.fillMaxWidth()) { Text("更换匿名设备") }
                    TextButton(onClick = { showMore = false; onShowLicense() }, modifier = Modifier.fillMaxWidth()) { Text("第三方许可证") }
                    TextButton(onClick = { showMore = false; showAbout = true }, modifier = Modifier.fillMaxWidth()) { Text("关于贝小果") }
                }
            },
            confirmButton = { TextButton(onClick = { showMore = false }) { Text("关闭") } }
        )
    }

    if (showSleepTimer) {
        AlertDialog(
            onDismissRequest = { showSleepTimer = false },
            title = { Text("定时关闭") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { engine.setSleepTimer(SleepTimer.Off); showSleepTimer = false }, modifier = Modifier.fillMaxWidth()) { Text("不开启") }
                    TextButton(onClick = { engine.setSleepTimer(SleepTimer.EndOfEpisode); showSleepTimer = false }, modifier = Modifier.fillMaxWidth()) { Text("播完本集") }
                    listOf(15, 30, 60, 90).forEach { minutes ->
                        TextButton(onClick = { engine.setSleepTimer(SleepTimer.Minutes(minutes)); showSleepTimer = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(minutes.toString() + " 分钟")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepTimer = false }) { Text("取消") } }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("更换匿名设备") },
            text = { Text("这会让贝小果核心重新生成并注册匿名设备身份。收藏、追更、历史记录和播放进度保留在本机。") },
            confirmButton = { Button(onClick = { showResetConfirm = false; onResetAnonymousDevice() }) { Text("确认更换") } },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("取消") } }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("关于贝小果") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("贝小果 Android", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("版本：" + BuildConfig.VERSION_NAME)
                    Text("内核：Beixiaoguo Rust Core")
                    Text("Android API：" + Build.VERSION.SDK_INT)
                    Text("项目：https://github.com/xiaobei206/beixiaoguo-android")
                    Text("更换匿名设备不会清空本机收藏、追更、历史和进度。")
                }
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("关闭") } }
        )
    }

    if (showSeriesInfo) {
        AlertDialog(
            onDismissRequest = { showSeriesInfo = false },
            title = { Text(activeDetail.card.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(activeDetail.episodes.size.coerceAtLeast(activeDetail.card.episodeCount).toString() + " 集")
                    Spacer(Modifier.height(8.dp))
                    Text(activeDetail.card.description.ifBlank { "暂无简介" })
                }
            },
            confirmButton = { TextButton(onClick = { showSeriesInfo = false }) { Text("关闭") } }
        )
    }

    if (showStats) {
        val report = engine.diagnosticsSnapshot()
        AlertDialog(
            onDismissRequest = { showStats = false },
            title = { Text("Stats for nerds / 播放诊断") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LivePlaybackStatsPanel(engine, playback)
                    Text(report, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(report)) }) { Text("复制诊断") } },
            dismissButton = { TextButton(onClick = { showStats = false }) { Text("关闭") } }
        )
    }
}

private fun playerClock(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    val remain = seconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, remain) else "%d:%02d".format(minutes, remain)
}

private fun playerSpeed(value: Float): String {
    val tenths = kotlin.math.round((value.takeIf { it.isFinite() } ?: 1f).coerceIn(0.5f, 5f) * 10f).toInt()
    val whole = tenths / 10
    val fraction = tenths % 10
    return if (fraction == 0) whole.toString() else whole.toString() + "." + fraction.toString()
}

private fun sleepTimerLabel(snapshot: PlaybackSnapshot): String = when (val timer = snapshot.sleepTimer) {
    SleepTimer.Off -> "未开启"
    SleepTimer.EndOfEpisode -> "播完本集"
    is SleepTimer.Minutes -> {
        val remain = ((snapshot.sleepAtEpochMs - System.currentTimeMillis()).coerceAtLeast(0L) + 59_999L) / 60_000L
        timer.minutes.toString() + " 分钟（剩余 " + remain.toString() + " 分钟）"
    }
}
