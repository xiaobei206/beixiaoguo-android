@file:OptIn(ExperimentalMaterial3Api::class)

package com.beixiaoguo.mobile.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.view.SurfaceView
import android.content.res.Configuration
import android.os.BatteryManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.SleepTimer
import com.beixiaoguo.player.DanmakuOverlayView
import com.beixiaoguo.player.PlaybackSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val ShadowTextStyle = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 6f))
private val QuickSpeeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f, 5f)

private class PlayerHudState {
    var controlsVisible by mutableStateOf(true)
    var controlsPinned by mutableStateOf(false)
    var touchLocked by mutableStateOf(false)
    var orientationLocked by mutableStateOf(false)
    var holding2x by mutableStateOf(false)
    var brightness by mutableFloatStateOf(1f)
    var swipeOffsetY by mutableFloatStateOf(0f)
    var scrubbing by mutableStateOf(false)
    var scrubPositionMs by mutableLongStateOf(0L)
    var toast by mutableStateOf<String?>(null)
    val seekPreview = SeekPreviewState()
    var diagnosticsVisible by mutableStateOf(false)
}

@Composable
fun PlayerScreen(
    detail: WorkDetail,
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    danmakuComments: List<DanmakuComment>,
    danmakuEnabled: Boolean,
    receivingDiagnostics: Boolean = false,
    onToggleReceivingDiagnostics: (Boolean) -> Unit = {},
    library: LocalLibraryStore,
    libraryRevision: Int,
    onToggleDanmaku: () -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
    onOpenSeriesDetail: (WorkCard) -> Unit,
    onOpenTool: (PlayerToolAction) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val config = LocalConfiguration.current
    val tablet = config.smallestScreenWidthDp >= 600
    val landscape = !tablet && config.orientation == Configuration.ORIENTATION_LANDSCAPE && config.screenHeightDp < 500
    val hud = remember { PlayerHudState() }
    var showEpisodesSheet by remember { mutableStateOf(false) }
    var showTabletEpisodes by rememberSaveable { mutableStateOf(false) }

    BackHandler {
        if (showEpisodesSheet) showEpisodesSheet = false else onClose()
    }

    // Restore orientation when leaving the player.
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Darken/hide system bars and keep screen awake while playing.
    PlayerWindowChrome(
        hideBars = landscape || (tablet && !showTabletEpisodes),
        keepOn = playback.isPlaying || playback.status == "buffering",
    )

    // Auto-hide controls after 3 seconds of uninterrupted playback.
    LaunchedEffect(hud.controlsVisible, hud.controlsPinned, hud.holding2x, playback.isPlaying, playback.status) {
        if (!hud.controlsVisible || hud.controlsPinned || hud.holding2x || !playback.isPlaying) return@LaunchedEffect
        delay(3_000)
        if (hud.controlsVisible && !hud.controlsPinned && !hud.holding2x && playback.isPlaying) {
            hud.controlsVisible = false
        }
    }

    LaunchedEffect(hud.toast) {
        if (hud.toast == null) return@LaunchedEffect
        delay(2_000)
        hud.toast = null
    }

    PlayerTheme {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    PlayerVideoStage(
                        detail = detail,
                        engine = engine,
                        playback = playback,
                        hud = hud,
                        danmakuComments = danmakuComments,
                        danmakuEnabled = danmakuEnabled,
                        receivingDiagnostics = receivingDiagnostics,
                        onToggleReceivingDiagnostics = onToggleReceivingDiagnostics,
                        library = library,
                        libraryRevision = libraryRevision,
                        edgeToBottom = landscape || tablet,
                        landscape = landscape,
                        tablet = tablet,
                        tabletEpisodesVisible = showTabletEpisodes,
                        onToggleTabletEpisodes = if (tablet) ({ showTabletEpisodes = !showTabletEpisodes }) else null,
                        onToggleLandscape = {
                            val wantLandscape = !landscape
                            activity?.requestedOrientation = when {
                                hud.orientationLocked && wantLandscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                hud.orientationLocked -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                wantLandscape -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                                else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                        },
                        onToggleDualLock = {
                            val next = !hud.touchLocked
                            hud.touchLocked = next
                            hud.orientationLocked = next
                            activity?.requestedOrientation = if (next) {
                                ActivityInfo.SCREEN_ORIENTATION_LOCKED
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                            hud.toast = if (next) "已同时锁定触摸与自动旋转" else "已解除触摸与自动旋转锁"
                        },
                        onToggleDanmaku = onToggleDanmaku,
                        onToggleFavorite = { onToggleFavorite(detail.card) },
                        onOpenSeriesDetail = { onClose(); onOpenSeriesDetail(detail.card) },
                        onOpenTool = onOpenTool,
                        onClose = onClose,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    if (!landscape && !tablet) {
                        BottomEpisodeBar(total = detail.episodes.size) { showEpisodesSheet = true }
                    }
                }
                if (tablet && showTabletEpisodes) {
                    PlayerEpisodePanel(
                        detail = detail,
                        playback = playback,
                        watchedIndices = remember(detail.card.hardKey, libraryRevision) { library.watchedEpisodeIndices(detail.card) },
                        showStepButtons = true,
                        onPrev = { engine.previousEpisode() },
                        onNext = { engine.nextEpisode() },
                        onPickEpisode = { idx -> engine.chooseEpisode(idx); showTabletEpisodes = false },
                        modifier = Modifier
                            .width(320.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF171717))
                            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)),
                    )
                }
            }
        }

        if (showEpisodesSheet) {
            ModalBottomSheet(
                onDismissRequest = { showEpisodesSheet = false },
                containerColor = Color(0xFF171717),
            ) {
                PlayerEpisodePanel(
                    detail = detail,
                    playback = playback,
                    watchedIndices = remember(detail.card.hardKey, libraryRevision) { library.watchedEpisodeIndices(detail.card) },
                    showStepButtons = false,
                    onPrev = { engine.previousEpisode() },
                    onNext = { engine.nextEpisode() },
                    onPickEpisode = { idx -> engine.chooseEpisode(idx); showEpisodesSheet = false },
                    modifier = Modifier.fillMaxHeight(0.82f),
                )
            }
        }
    }
}

@Composable
private fun PlayerWindowChrome(hideBars: Boolean, keepOn: Boolean) {
    val view = LocalView.current
    val activity = remember(view.context) { view.context.findActivity() }
    val window = activity?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    DisposableEffect(controller) {
        val prevLightStatus = controller.isAppearanceLightStatusBars
        val prevLightNav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = prevLightStatus
            controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }
    DisposableEffect(hideBars) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
}

private sealed interface TouchOutcome {
    data object Tap : TouchOutcome
    data class Drag(val delta: Offset) : TouchOutcome
}

@Composable
private fun PlayerVideoStage(
    detail: WorkDetail,
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    hud: PlayerHudState,
    danmakuComments: List<DanmakuComment>,
    danmakuEnabled: Boolean,
    receivingDiagnostics: Boolean,
    onToggleReceivingDiagnostics: (Boolean) -> Unit,
    library: LocalLibraryStore,
    libraryRevision: Int,
    edgeToBottom: Boolean,
    landscape: Boolean,
    tablet: Boolean,
    tabletEpisodesVisible: Boolean,
    onToggleTabletEpisodes: (() -> Unit)?,
    onToggleLandscape: () -> Unit,
    onToggleDualLock: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSeriesDetail: () -> Unit,
    onOpenTool: (PlayerToolAction) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val hasPrev = playback.episodeIndex > 0
    val hasNext = playback.episodeIndex + 1 < detail.episodes.size

    Box(modifier.clipToBounds()) {
        // Media3 PlayerView guarantees proper aspect ratio & centering in portrait & landscape.
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    engine.onExternalSurfaceAttached()
                    player = engine.player
                    hud.seekPreview.surfaceView = videoSurfaceView as? SurfaceView
                }
            },
            update = { view ->
                if (view.player !== engine.player) {
                    engine.onExternalSurfaceAttached()
                    view.player = engine.player
                }
                hud.seekPreview.surfaceView = view.videoSurfaceView as? SurfaceView
            },
            onRelease = { view ->
                if (hud.seekPreview.surfaceView === view.videoSurfaceView) hud.seekPreview.surfaceView = null
                view.player = null
            },
            modifier = Modifier.fillMaxSize().offset { IntOffset(0, hud.swipeOffsetY.roundToInt()) },
        )

        // Software brightness dimming layer.
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                if (hud.brightness < 1f) drawRect(Color.Black, alpha = (1f - hud.brightness) * 0.8f)
            },
        )

        // Frame-synchronised, calm four-lane white danmaku.
        DanmakuLayer(
            comments = danmakuComments,
            enabled = danmakuEnabled,
            isPlaying = playback.isPlaying,
            positionMsProvider = { engine.player.currentPosition },
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, hud.swipeOffsetY.roundToInt()) }
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
                .padding(top = 52.dp),
        )

        // Full video gesture layer (tap, vertical episode swipe, upper brightness, lower seek, long-press 2x).
        Box(
            Modifier.fillMaxSize().pointerInput(hud.touchLocked, playback.episodeIndex, playback.durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    hud.controlsPinned = true
                    try {
                        if (hud.touchLocked) {
                            if (!hud.controlsVisible) hud.controlsVisible = true
                            else hud.toast = "触摸已锁定，请点顶部锁图标解除"
                            waitUntilPointerUp(down)
                            return@awaitEachGesture
                        }
                        val slop = viewConfiguration.touchSlop
                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var result: TouchOutcome? = null
                            while (result == null) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                result = when {
                                    change == null || !change.pressed -> TouchOutcome.Tap
                                    (change.position - down.position).getDistance() > slop ->
                                        TouchOutcome.Drag(change.position - down.position)
                                    else -> null
                                }
                            }
                            result
                        }
                        when {
                            outcome == null -> {
                                // Long press -> 2x speed while held.
                                val baseSpeed = playback.speed
                                hud.holding2x = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                engine.setSpeed(2f)
                                if (!engine.player.isPlaying) engine.player.play()
                                waitUntilPointerUp(down)
                                hud.holding2x = false
                                engine.setSpeed(baseSpeed)
                            }
                            outcome == TouchOutcome.Tap -> {
                                if (!hud.controlsVisible) hud.controlsVisible = true else engine.pauseOrResume()
                            }
                            outcome is TouchOutcome.Drag && abs(outcome.delta.y) > abs(outcome.delta.x) -> {
                                // Vertical swipe to switch episode.
                                val tracker = VelocityTracker()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                var dy = 0f
                                var lifted = false
                                while (true) {
                                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    tracker.addPosition(c.uptimeMillis, c.position)
                                    if (!c.pressed) { lifted = true; break }
                                    c.consume()
                                    dy = c.position.y - down.position.y
                                    val can = if (dy < 0) hasNext else hasPrev
                                    hud.swipeOffsetY = if (can) dy else dy / 4f
                                }
                                val dir = if (dy < 0) 1 else -1
                                val can = if (dir > 0) hasNext else hasPrev
                                val vy = tracker.calculateVelocity().y
                                val h = size.height.toFloat()
                                val far = abs(dy) > h / 6f || (abs(vy) > 700.dp.toPx() && vy * dy > 0)
                                if (!lifted || !can || !far) {
                                    scope.launch {
                                        animate(hud.swipeOffsetY, 0f, animationSpec = spring(0.8f, 500f)) { v, _ -> hud.swipeOffsetY = v }
                                    }
                                    if (lifted && !can && abs(dy) > 50.dp.toPx()) {
                                        hud.toast = if (dir > 0) "已经是最后一集了" else "已经是第一集了"
                                    }
                                } else {
                                    scope.launch {
                                        animate(hud.swipeOffsetY, if (dy < 0) -h else h, animationSpec = tween(180, easing = FastOutLinearInEasing)) { v, _ -> hud.swipeOffsetY = v }
                                        if (dir > 0) engine.nextEpisode() else engine.previousEpisode()
                                        hud.swipeOffsetY = 0f
                                    }
                                }
                            }
                            outcome is TouchOutcome.Drag && down.position.y < size.height / 2f -> {
                                // Upper-half horizontal swipe -> brightness.
                                val startBrightness = hud.brightness
                                while (true) {
                                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!c.pressed) break
                                    c.consume()
                                    val fraction = (c.position.x - down.position.x) / size.width.toFloat().coerceAtLeast(1f)
                                    hud.brightness = (startBrightness + fraction).coerceIn(0f, 1f)
                                    hud.toast = "亮度 ${(hud.brightness * 100).roundToInt()}%"
                                }
                            }
                            outcome is TouchOutcome.Drag -> {
                                // Lower-half horizontal swipe -> horizontal seek.
                                val duration = playback.durationMs
                                if (duration <= 0L) {
                                    waitUntilPointerUp(down)
                                } else {
                                    val startPos = engine.player.currentPosition.coerceIn(0L, duration)
                                    val wasPlaying = engine.player.playWhenReady && engine.player.isPlaying
                                    var target = startPos
                                    var lifted = false
                                    var lastSeekAt = Long.MIN_VALUE
                                    hud.scrubbing = true
                                    hud.scrubPositionMs = startPos
                                    hud.seekPreview.begin(startPos, startPos, duration)
                                    engine.pause()
                                    try {
                                        while (true) {
                                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) {
                                                lifted = true
                                                break
                                            }
                                            change.consume()
                                            val delta = ((change.position.x - down.position.x) / size.width.toFloat().coerceAtLeast(1f) * duration).toLong()
                                            target = (startPos + delta).coerceIn(0L, duration)
                                            hud.scrubPositionMs = target
                                            hud.seekPreview.positionMs = target
                                            if (lastSeekAt == Long.MIN_VALUE || change.uptimeMillis - lastSeekAt >= 140L) {
                                                engine.seekTo(target)
                                                lastSeekAt = change.uptimeMillis
                                                requestSeekPreviewFrame(hud.seekPreview, scope)
                                            }
                                        }
                                    } finally {
                                        engine.seekTo(if (lifted) target else startPos)
                                        hud.seekPreview.end()
                                        hud.scrubbing = false
                                        if (wasPlaying) engine.player.play()
                                    }
                                }
                            }
                        }
                    } finally {
                        hud.controlsPinned = false
                    }
                }
            },
        )

        // Center playback status overlays (pause / buffering / scrub preview / failure).
        when {
            hud.seekPreview.seeking -> Unit
            playback.status == "loading" || playback.status == "buffering" -> {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            playback.status == "failed" -> {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f)), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.fillMaxWidth().widthIn(max = 420.dp).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(playback.message.ifBlank { "播放失败" }, color = Color.White, textAlign = TextAlign.Center)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { engine.play(detail, playback.episodeIndex, playback.positionMs) }) { Text("重试") }
                            if (hasNext) OutlinedButton(onClick = { engine.nextEpisode() }) { Text("下一集") }
                        }
                    }
                }
            }
            !playback.isPlaying && (playback.status == "paused" || playback.status == "ready") -> {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = "已暂停",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.align(Alignment.Center).size(76.dp),
                )
            }
        }

        SeekPreviewOverlay(
            state = hud.seekPreview,
            wide = engine.player.videoSize.width > engine.player.videoSize.height,
        )
        if (hud.diagnosticsVisible) {
            PlaybackStatsOverlay(
                engine = engine,
                playback = playback,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = if (landscape) 12.dp else 76.dp),
            )
        }

        // Top controls, pills & bottom progress bar.
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(visible = hud.controlsVisible, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
                PlayerTopBar(
                    detail = detail,
                    playback = playback,
                    hud = hud,
                    landscape = landscape,
                    tablet = tablet,
                    tabletEpisodesVisible = tabletEpisodesVisible,
                    isFav = remember(detail.card.hardKey, libraryRevision) { library.isFavorite(detail.card) },
                    danmakuEnabled = danmakuEnabled,
                    receivingDiagnostics = receivingDiagnostics,
                    onToggleReceivingDiagnostics = onToggleReceivingDiagnostics,
                    onSpeedChange = { engine.setSpeed(it) },
                    onSelectVariant = { engine.selectVariant(it) },
                    onToggleAutoPlayNext = { engine.setAutoPlayNext(!playback.autoPlayNext) },
                    onToggleDanmaku = onToggleDanmaku,
                    onToggleFavorite = onToggleFavorite,
                    onOpenSeriesDetail = onOpenSeriesDetail,
                    onOpenTool = onOpenTool,
                    onToggleLandscape = onToggleLandscape,
                    onToggleDualLock = onToggleDualLock,
                    onToggleTabletEpisodes = onToggleTabletEpisodes,
                    onClose = onClose,
                )
            }

            // Transient toast / 2x holding pill.
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.TopCenter) {
                when {
                    hud.holding2x -> PlayerPill("2 倍速播放中", Icons.Filled.FastForward)
                    hud.toast != null -> PlayerPill(hud.toast!!)
                }
            }

            Spacer(Modifier.weight(1f))

            AnimatedVisibility(visible = hud.controlsVisible, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
                PlayerProgressBar(
                    engine = engine,
                    playback = playback,
                    hud = hud,
                    onSeek = { engine.seekTo(it) },
                    modifier = if (edgeToBottom) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                        )
                    } else Modifier,
                )
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.waitUntilPointerUp(down: PointerInputChange) {
    while (true) {
        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return
        if (!c.pressed) return
    }
}

@Composable
private fun PlayerPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlayerTopBar(
    detail: WorkDetail,
    playback: PlaybackSnapshot,
    hud: PlayerHudState,
    landscape: Boolean,
    tablet: Boolean,
    tabletEpisodesVisible: Boolean,
    isFav: Boolean,
    danmakuEnabled: Boolean,
    receivingDiagnostics: Boolean = false,
    onToggleReceivingDiagnostics: (Boolean) -> Unit = {},
    onSpeedChange: (Float) -> Unit,
    onSelectVariant: (Int) -> Unit,
    onToggleAutoPlayNext: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSeriesDetail: () -> Unit,
    onOpenTool: (PlayerToolAction) -> Unit,
    onToggleLandscape: () -> Unit,
    onToggleDualLock: () -> Unit,
    onToggleTabletEpisodes: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val showClock = landscape || (tablet && !tabletEpisodesVisible)
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 4.dp, end = 4.dp, bottom = 18.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBackIos, contentDescription = "退出播放", tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(end = if (showClock) 160.dp else 0.dp)) {
                Text(
                    "第 ${playback.episodeIndex + 1} 集",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.merge(ShadowTextStyle),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    detail.card.title,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall.merge(ShadowTextStyle),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (landscape || hud.touchLocked) {
                IconButton(onClick = onToggleDualLock) {
                    Icon(
                        if (hud.touchLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = "锁定触摸与旋转",
                        tint = if (hud.touchLocked) Color(0xFFE2C27A) else Color.White,
                    )
                }
            }
            CompactSpeedMenu(playback.speed, hud, onSpeedChange)
            if (!tablet) {
                IconButton(onClick = onToggleLandscape) {
                    Icon(Icons.Filled.ScreenRotation, contentDescription = "横竖屏切换", tint = Color.White)
                }
            }
            if (onToggleTabletEpisodes != null) {
                IconButton(onClick = onToggleTabletEpisodes) {
                    Icon(Icons.Filled.GridView, contentDescription = "选集", tint = Color.White)
                }
            }
            IconButton(onClick = { onOpenTool(PlayerToolAction.IN_PLAYER_SEARCH) }) {
                Icon(Icons.Filled.Search, contentDescription = "播放中搜索", tint = Color.White)
            }
            IconButton(onClick = { onOpenTool(PlayerToolAction.CAST_HANDOFF) }) {
                Icon(Icons.Filled.Cast, contentDescription = "投屏与接力", tint = Color.White)
            }
            PlayerMoreMenu(
                playback = playback,
                hud = hud,
                isFav = isFav,
                danmakuEnabled = danmakuEnabled,
                receivingDiagnostics = receivingDiagnostics,
                onToggleReceivingDiagnostics = onToggleReceivingDiagnostics,
                onSpeedChange = onSpeedChange,
                onSelectVariant = onSelectVariant,
                onToggleAutoPlayNext = onToggleAutoPlayNext,
                onToggleDanmaku = onToggleDanmaku,
                onToggleFavorite = onToggleFavorite,
                onOpenSeriesDetail = onOpenSeriesDetail,
                onOpenTool = onOpenTool,
            )
        }
        if (showClock) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
                    .height(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                ClockBatteryPill()
            }
        }
    }
}

@Composable
private fun ClockBatteryBadge() {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var timeText by remember { mutableStateOf(fmt.format(Date())) }
    var batteryPct by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            timeText = fmt.format(Date())
            delay(30_000L)
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) batteryPct = (level * 100f / scale).roundToInt().coerceIn(0, 100)
            }
        }
        val sticky = ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )
        receiver.onReceive(context, sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    Row(
        Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.56f)).padding(horizontal = 11.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(timeText, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        batteryPct?.let { pct ->
            val tint = when {
                pct < 20 -> Color(0xFFF44336)
                pct < 40 -> Color(0xFFFFC107)
                else -> Color(0xFF4CAF50)
            }
            Text("$pct%", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

private fun formatSpeed(speed: Float): String {
    val hundredths = (speed.coerceIn(0.5f, 5f) * 100f).roundToInt()
    val whole = hundredths / 100
    val frac = hundredths % 100
    return when {
        frac == 0 -> whole.toString()
        frac % 10 == 0 -> "$whole.${frac / 10}"
        else -> "$whole.${frac.toString().padStart(2, '0')}"
    }
}

@Composable
private fun CompactSpeedMenu(currentSpeed: Float, hud: PlayerHudState, onSpeedChange: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun close() { open = false; hud.controlsPinned = false }
    Box {
        Row(
            Modifier
                .clip(CircleShape)
                .clickable { open = true; hud.controlsPinned = true }
                .height(44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Speed, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                if (currentSpeed == 1f) "倍速" else "${formatSpeed(currentSpeed)}x",
                color = Color.White,
                modifier = Modifier.width(42.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = ::close) {
            SpeedPickerBody(currentSpeed, onSpeedChange, ::close)
        }
    }
}

@Composable
private fun SpeedPickerBody(currentSpeed: Float, onSpeedChange: (Float) -> Unit, onDone: () -> Unit) {
    Column(Modifier.width(244.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("倍速", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            Text("${formatSpeed(currentSpeed)}×", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = currentSpeed.coerceIn(0.5f, 5f),
            onValueChange = { onSpeedChange((it * 10f).roundToInt() / 10f) },
            valueRange = 0.5f..5f,
            steps = 44,
            modifier = Modifier.fillMaxWidth(),
        )
        for (row in QuickSpeeds.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rate in row) {
                    val selected = abs(currentSpeed - rate) < 0.01f
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { onSpeedChange(rate); onDone() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${formatSpeed(rate)}×",
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

enum class PlayerToolAction { SLEEP_TIMER, PLAYBACK_LAB, CAST_HANDOFF, IN_PLAYER_SEARCH, DIAGNOSTICS_CENTER, DIAGNOSTIC_INBOX, UPDATE, RESET_ANONYMOUS_DEVICE, ABOUT, STATS }

private enum class MorePage { MAIN, SPEED, QUALITY }

@Composable
private fun PlayerMoreMenu(
    playback: PlaybackSnapshot,
    hud: PlayerHudState,
    isFav: Boolean,
    danmakuEnabled: Boolean,
    receivingDiagnostics: Boolean = false,
    onToggleReceivingDiagnostics: (Boolean) -> Unit = {},
    onSpeedChange: (Float) -> Unit,
    onSelectVariant: (Int) -> Unit,
    onToggleAutoPlayNext: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSeriesDetail: () -> Unit,
    onOpenTool: (PlayerToolAction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(MorePage.MAIN) }
    fun close() { open = false; hud.controlsPinned = false }
    Box {
        IconButton(onClick = { page = MorePage.MAIN; open = true; hud.controlsPinned = true }) {
            Icon(Icons.Filled.MoreHoriz, contentDescription = "更多", tint = Color.White)
        }
        DropdownMenu(expanded = open, onDismissRequest = ::close) {
            when (page) {
                MorePage.MAIN -> {
                    DropdownMenuItem(
                        text = { Text("倍速") },
                        leadingIcon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                        trailingIcon = { Text(if (playback.speed == 1f) "正常" else "${formatSpeed(playback.speed)}x", style = MaterialTheme.typography.bodySmall) },
                        onClick = { page = MorePage.SPEED },
                    )
                    if (playback.availableVariants.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("清晰度") },
                            leadingIcon = { Icon(Icons.Filled.HighQuality, contentDescription = null) },
                            trailingIcon = { Text(playback.variantTitle.ifBlank { "默认" }, style = MaterialTheme.typography.bodySmall) },
                            onClick = { page = MorePage.QUALITY },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("自动连播") },
                        trailingIcon = { Switch(checked = playback.autoPlayNext, onCheckedChange = null) },
                        onClick = { onToggleAutoPlayNext() },
                    )
                    DropdownMenuItem(
                        text = { Text("弹幕") },
                        leadingIcon = { Icon(Icons.Filled.Subtitles, contentDescription = null) },
                        trailingIcon = { Switch(checked = danmakuEnabled, onCheckedChange = null) },
                        onClick = { onToggleDanmaku() },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(if (isFav) "取消收藏" else "收藏这部剧") },
                        leadingIcon = { Icon(if (isFav) Icons.Outlined.StarOutline else Icons.Filled.Star, contentDescription = null) },
                        onClick = { onToggleFavorite(); close() },
                    )
                    DropdownMenuItem(
                        text = { Text("剧集详情") },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        onClick = { close(); onOpenSeriesDetail() },
                    )
                    DropdownMenuItem(
                        text = { Text("定时关闭") },
                        leadingIcon = { Icon(Icons.Filled.MoreHoriz, contentDescription = null) },
                        trailingIcon = { Text(sleepTimerLabel(playback.sleepTimer), style = MaterialTheme.typography.bodySmall) },
                        onClick = { close(); onOpenTool(PlayerToolAction.SLEEP_TIMER) },
                    )
                    DropdownMenuItem(
                        text = { Text("播放实验室") },
                        onClick = { close(); onOpenTool(PlayerToolAction.PLAYBACK_LAB) },
                    )
                    DropdownMenuItem(
                        text = { Text("更换匿名设备") },
                        onClick = { close(); onOpenTool(PlayerToolAction.RESET_ANONYMOUS_DEVICE) },
                    )
                    DropdownMenuItem(
                        text = { Text("播放诊断信息") },
                        trailingIcon = { Switch(checked = hud.diagnosticsVisible, onCheckedChange = null) },
                        onClick = { hud.diagnosticsVisible = !hud.diagnosticsVisible; close() },
                    )
                    DropdownMenuItem(
                        text = { Text("接收诊断") },
                        trailingIcon = { Switch(checked = receivingDiagnostics, onCheckedChange = null) },
                        onClick = { onToggleReceivingDiagnostics(!receivingDiagnostics) },
                    )
                    DropdownMenuItem(
                        text = { Text("诊断中心（一键体检 / 精简导出）") },
                        onClick = { close(); onOpenTool(PlayerToolAction.DIAGNOSTICS_CENTER) },
                    )
                    DropdownMenuItem(
                        text = { Text("诊断收件箱") },
                        onClick = { close(); onOpenTool(PlayerToolAction.DIAGNOSTIC_INBOX) },
                    )
                }
                MorePage.SPEED -> {
                    DropdownMenuItem(
                        text = { Text("倍速", fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBackIos, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        onClick = { page = MorePage.MAIN },
                    )
                    HorizontalDivider()
                    SpeedPickerBody(playback.speed, onSpeedChange, ::close)
                }
                MorePage.QUALITY -> {
                    DropdownMenuItem(
                        text = { Text("清晰度", fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBackIos, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        onClick = { page = MorePage.MAIN },
                    )
                    HorizontalDivider()
                    playback.availableVariants.forEachIndexed { idx, title ->
                        DropdownMenuItem(
                            text = { Text(title) },
                            trailingIcon = { if (title == playback.variantTitle) Icon(Icons.Filled.Check, contentDescription = null) },
                            onClick = { onSelectVariant(idx); close() },
                        )
                    }
                }

            }
        }
    }
}

private fun sleepTimerLabel(timer: SleepTimer): String = when (timer) {
    SleepTimer.Off -> "关闭"
    SleepTimer.EndOfEpisode -> "播完本集"
    is SleepTimer.Minutes -> "${timer.minutes} 分钟"
}

@Composable
private fun PlayerProgressBar(
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    hud: PlayerHudState,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val total = playback.durationMs.coerceAtLeast(0L)
    var draggedFraction by remember(playback.episodeId) { mutableStateOf<Float?>(null) }
    val liveFraction = if (total > 0L) (playback.positionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val shown = draggedFraction ?: liveFraction

    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onSeek((playback.positionMs - 10_000L).coerceAtLeast(0L)) }, enabled = total > 0L, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Replay10, contentDescription = "快退 10 秒", tint = Color.White, modifier = Modifier.size(22.dp))
            }
            val shownMs = if (draggedFraction != null) (total * draggedFraction!!).toLong() else playback.positionMs
            Text(
                "${formatClockMs(shownMs)} / ${formatClockMs(total)}",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium.merge(ShadowTextStyle),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onSeek((playback.positionMs + 10_000L).coerceAtMost(total)) }, enabled = total > 0L, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Forward10, contentDescription = "快进 10 秒", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(28.dp).pointerInput(total, playback.episodeId) {
                if (total <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val startPos = engine.player.currentPosition.coerceIn(0L, total)
                    val wasPlaying = engine.player.playWhenReady && engine.player.isPlaying
                    var targetFraction = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    var targetMs = (total * targetFraction).toLong().coerceIn(0L, total)
                    var lifted = false
                    var lastSeekAt = Long.MIN_VALUE
                    draggedFraction = targetFraction
                    hud.controlsPinned = true
                    hud.seekPreview.begin(startPos, targetMs, total)
                    engine.pause()
                    onSeek(targetMs)
                    requestSeekPreviewFrame(hud.seekPreview, scope)
                    lastSeekAt = down.uptimeMillis
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                lifted = true
                                break
                            }
                            change.consume()
                            targetFraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            targetMs = (total * targetFraction).toLong().coerceIn(0L, total)
                            draggedFraction = targetFraction
                            hud.seekPreview.positionMs = targetMs
                            if (change.uptimeMillis - lastSeekAt >= 140L) {
                                onSeek(targetMs)
                                lastSeekAt = change.uptimeMillis
                                requestSeekPreviewFrame(hud.seekPreview, scope)
                            }
                        }
                    } finally {
                        onSeek(if (lifted) targetMs else startPos)
                        hud.seekPreview.end()
                        draggedFraction = null
                        hud.controlsPinned = false
                        if (wasPlaying) engine.player.play()
                    }
                }
            },
        ) {
            if (total <= 0L) return@Canvas
            val active = draggedFraction != null
            val barH = (if (active) 4.dp else 2.dp).toPx()
            val knob = (if (active) 14.dp else 7.dp).toPx()
            val y = size.height / 2f
            val w = size.width
            drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y - barH / 2), Size(w, barH), CornerRadius(barH / 2))
            drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(0f, y - barH / 2), Size(w * shown, barH), CornerRadius(barH / 2))
            drawCircle(Color.White, knob / 2, Offset((w * shown).coerceIn(knob / 2, w - knob / 2), y))
        }
    }
}
@Composable
private fun BottomEpisodeBar(total: Int, onOpen: () -> Unit) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
            .fillMaxWidth()
            .height(44.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(Color(0xFF262626))
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.GridView, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (total > 0) "选集 · 全 $total 集" else "选集",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.weight(1f))
        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = Color.White)
    }
}

@Composable
private fun PlayerEpisodePanel(
    detail: WorkDetail,
    playback: PlaybackSnapshot,
    watchedIndices: Set<Int>,
    showStepButtons: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPickEpisode: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = detail.episodes.size
    val parts = remember(total) {
        if (total <= 100) emptyList() else (0 until total step 100).map { "${it + 1}–${minOf(total, it + 100)}" }
    }
    var part by remember(detail.card.hardKey) { mutableIntStateOf(playback.episodeIndex / 100) }
    val safePart = part.coerceIn(0, (parts.size - 1).coerceAtLeast(0))
    val visible = remember(detail.episodes, safePart) {
        if (total == 0) emptyList() else detail.episodes.subList(safePart * 100, minOf(total, (safePart + 1) * 100))
    }

    Column(modifier) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail.card.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("第 ${playback.episodeIndex + 1} 集 / 共 $total 集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showStepButtons) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onPrev, enabled = playback.episodeIndex > 0, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("上一集")
                    }
                    OutlinedButton(onClick = onNext, enabled = playback.episodeIndex + 1 < total, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("下一集")
                    }
                }
            }
            EpisodePartPicker(parts, safePart, wide = false) { part = it }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(46.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(visible, key = { it.id }) { ep ->
                EpisodeTile(
                    episode = ep,
                    current = ep.index == playback.episodeIndex,
                    watched = ep.index in watchedIndices,
                    onClick = { onPickEpisode(ep.index) },
                )
            }
        }
    }
}
