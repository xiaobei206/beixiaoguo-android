@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.beixiaoguo.mobile.ui

import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ThumbDownOffAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import coil.compose.AsyncImage
import com.beixiaoguo.mobile.HOME_FEED_CHANNELS
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.PlaybackSnapshot
import kotlinx.coroutines.delay

@Composable
fun FeedScreen(
    cards: List<WorkCard>,
    pagerState: PagerState,
    loading: Boolean,
    error: String,
    engine: CorePlaybackEngine,
    playback: PlaybackSnapshot,
    danmakuComments: List<DanmakuComment>,
    danmakuEnabled: Boolean,
    playerAttachedToFeed: Boolean,
    feedChannel: String,
    feedRefreshEpoch: Int,
    onSelectFeedChannel: (String) -> Unit,
    onRefreshFeed: () -> Unit,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onRetryRefresh: () -> Unit,
    onRetryPlayback: (WorkCard) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSeries: (WorkCard) -> Unit,
    onOpenFullscreenPlayer: (WorkCard) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
    onToggleFollowUp: (WorkCard) -> Unit,
    onNotInterested: (WorkCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val seekPreview = remember { SeekPreviewState() }
    LaunchedEffect(cards.size) {
        if (cards.isNotEmpty() && pagerState.currentPage >= cards.size) {
            pagerState.scrollToPage(cards.lastIndex)
        }
    }
    val selectedCard = cards.getOrNull(pagerState.settledPage)
    var feedSeekFraction by remember(playback.episodeId) { mutableStateOf<Float?>(null) }
    val isFav = remember(selectedCard?.hardKey, libraryRevision) {
        selectedCard != null && library.isFavorite(selectedCard)
    }
    val isFollowing = remember(selectedCard?.hardKey, libraryRevision) {
        selectedCard != null && library.isFollowing(selectedCard)
    }
    val isWideVideo = engine.player.videoSize.width > 0 && engine.player.videoSize.height > 0 && engine.player.videoSize.width > engine.player.videoSize.height

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (cards.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(color = Color.White)
                    Text("正在加载推荐短剧…", color = Color.White.copy(alpha = 0.85f))
                } else {
                    Text("贝小果", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(error.ifBlank { "暂时没有可展示的短剧" }, color = Color.White.copy(alpha = 0.78f))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onRetryRefresh) { Text("重新加载") }
                        androidx.compose.material3.OutlinedButton(onClick = onOpenDiagnostics) {
                            Text("诊断体检", color = Color.White)
                        }
                    }
                }
            }
            return@Box
        }

        // This effect is only composed once cards exist, so scrollToPage never waits
        // for a VerticalPager hidden by the empty-feed return above.
        LaunchedEffect(feedChannel, feedRefreshEpoch) {
            if (pagerState.currentPage != 0) {
                runCatching { pagerState.scrollToPage(0) }
            }
        }

        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { index -> cards.getOrNull(index)?.hardKey ?: "feed-stale-page-$index" },
        ) { page ->
            val card = cards.getOrNull(page) ?: return@VerticalPager
            val isCurrent = page == pagerState.settledPage
            val currentPlayingThisCard = isCurrent && playback.workId == card.id
            val currentFailed = isCurrent && (playback.status == "failed" || error.isNotBlank())
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (!isCurrent) return@clickable
                        if (currentFailed || !currentPlayingThisCard || playback.status == "idle") onRetryPlayback(card)
                        else engine.pauseOrResume()
                    },
            ) {
                // TextureView moves/clips with VerticalPager without SurfaceView z-order holes.
                if (playerAttachedToFeed && isCurrent) {
                    AndroidView(
                        factory = { ctx ->
                            AspectRatioFrameLayout(ctx).apply {
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setBackgroundColor(android.graphics.Color.BLACK)
                                val texture = TextureView(ctx).apply {
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                }
                                addView(texture)
                                tag = texture
                                engine.attach(texture)
                                seekPreview.textureView = texture
                            }
                        },
                        update = { frame ->
                            val texture = frame.tag as? TextureView ?: return@AndroidView
                            val vw = playback.videoWidth.takeIf { it > 0 } ?: engine.player.videoSize.width
                            val vh = playback.videoHeight.takeIf { it > 0 } ?: engine.player.videoSize.height
                            if (vw > 0 && vh > 0) frame.setAspectRatio(vw.toFloat() / vh.toFloat())
                            engine.attach(texture)
                            seekPreview.textureView = texture
                        },
                        onRelease = { frame ->
                            val texture = frame.tag as? TextureView ?: return@AndroidView
                            if (seekPreview.textureView === texture) seekPreview.textureView = null
                            engine.detach(texture)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (!currentPlayingThisCard || (isCurrent && playback.firstFrameMs == 0L)) {
                    AsyncImage(
                        model = card.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.35f),
                            0.22f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.78f),
                        )
                    )
                )

                if (isCurrent && playerAttachedToFeed) {
                    DanmakuLayer(
                        comments = danmakuComments,
                        enabled = danmakuEnabled,
                        isPlaying = playback.isPlaying,
                        positionMsProvider = { engine.player.currentPosition.coerceAtLeast(0L) },
                        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 44.dp),
                    )
                }

                val isBufferingThisCard = isCurrent && currentPlayingThisCard &&
                    (playback.status == "loading" || playback.status == "buffering")
                var showBufferingSpinner by remember(card.hardKey, playback.episodeId) { mutableStateOf(false) }
                LaunchedEffect(isBufferingThisCard) {
                    if (isBufferingThisCard) {
                        delay(350L)
                        showBufferingSpinner = true
                    } else {
                        showBufferingSpinner = false
                    }
                }
                if (isCurrent && !seekPreview.seeking) {
                    when {
                        showBufferingSpinner ->
                            CircularProgressIndicator(
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.align(Alignment.Center).size(36.dp),
                            )
                        currentPlayingThisCard && !playback.isPlaying && (playback.status == "paused" || playback.status == "ready") ->
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "已暂停",
                                tint = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.align(Alignment.Center).size(72.dp),
                            )
                    }
                }

                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    FeedRailAction(Icons.Filled.Fullscreen, "正片") { onOpenFullscreenPlayer(card) }
                    FeedRailAction(Icons.Filled.GridView, "选集") { onOpenSeries(card) }
                    FeedRailAction(
                        icon = if (isCurrent && isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        label = if (isCurrent && isFav) "已收藏" else "收藏",
                        tint = if (isCurrent && isFav) Color(0xFFFFD54F) else Color.White,
                    ) { onToggleFavorite(card) }
                    FeedRailAction(
                        icon = if (isCurrent && isFollowing) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
                        label = if (isCurrent && isFollowing) "已追更" else "追更",
                        tint = if (isCurrent && isFollowing) Color(0xFF7CC24A) else Color.White,
                    ) { onToggleFollowUp(card) }
                    FeedRailAction(Icons.Outlined.ThumbDownOffAlt, "不看") { onNotInterested(card) }
                }

                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.78f)
                        .padding(start = 16.dp, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                            .clickable { onOpenFullscreenPlayer(card) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            buildString {
                                if (card.episodeCount > 0) append("全 ${card.episodeCount} 集 · ")
                                append("点击进入正文 ›")
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        card.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onOpenSeries(card) },
                    )
                    if (card.description.isNotBlank()) {
                        Text(
                            card.description,
                            color = Color.White.copy(alpha = 0.82f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (currentFailed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                playback.message.ifBlank { error },
                                color = Color(0xFFFFB4AB),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Button(onClick = { onRetryPlayback(card) }) { Text("重试播放") }
                        }
                    }
                }

        // Centered Kaixinguo-style seek preview card when dragging the bottom progress line.
        if (isCurrent && currentPlayingThisCard) SeekPreviewOverlay(state = seekPreview, wide = isWideVideo)

        // Seekable progress line with live frame preview and generous touch target.
        if (isCurrent && currentPlayingThisCard && playback.durationMs > 0L) {
            val total = playback.durationMs
            val liveFraction = (playback.positionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val shownFraction = (feedSeekFraction ?: liveFraction).coerceIn(0f, 1f)
            Canvas(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(total, playback.episodeId) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val startPos = engine.player.currentPosition.coerceIn(0L, total)
                            val wasPlaying = engine.player.playWhenReady && engine.player.isPlaying
                            var targetFraction = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            var targetMs = (total * targetFraction).toLong().coerceIn(0L, total)
                            var lifted = false
                            var lastSeekAt = Long.MIN_VALUE

                            feedSeekFraction = targetFraction
                            seekPreview.begin(startPos, targetMs, total)
                            engine.pause()
                            engine.seekTo(targetMs)
                            requestSeekPreviewFrame(seekPreview, scope)
                            lastSeekAt = down.uptimeMillis

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        lifted = true
                                        break
                                    }
                                    change.consume()
                                    targetFraction = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    targetMs = (total * targetFraction).toLong().coerceIn(0L, total)
                                    feedSeekFraction = targetFraction
                                    seekPreview.positionMs = targetMs
                                    if (change.uptimeMillis - lastSeekAt >= 140L) {
                                        engine.seekTo(targetMs)
                                        lastSeekAt = change.uptimeMillis
                                        requestSeekPreviewFrame(seekPreview, scope)
                                    }
                                }
                            } finally {
                                engine.seekTo(if (lifted) targetMs else startPos)
                                seekPreview.end()
                                feedSeekFraction = null
                                if (wasPlaying) engine.player.play()
                            }
                        }
                    },
            ) {
                val active = feedSeekFraction != null
                val barH = (if (active) 4.dp else 2.dp).toPx()
                val knob = (if (active) 12.dp else 0.dp).toPx()
                val y = size.height - 6.dp.toPx()
                val w = size.width
                drawRoundRect(Color.White.copy(alpha = 0.24f), Offset(0f, y - barH / 2), Size(w, barH), CornerRadius(barH / 2))
                drawRoundRect(Color.White.copy(alpha = 0.92f), Offset(0f, y - barH / 2), Size(w * shownFraction, barH), CornerRadius(barH / 2))
                if (active) {
                    drawCircle(Color.White, knob / 2, Offset((w * shownFraction).coerceIn(knob / 2, w - knob / 2), y))
                }
            }
        }

            }
        }

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HOME_FEED_CHANNELS.forEach { channel ->
                FilterChip(
                    selected = feedChannel == channel,
                    onClick = { if (feedChannel != channel) onSelectFeedChannel(channel) },
                    label = { Text(channel, maxLines = 1) },
                )
            }
            TextButton(onClick = onRefreshFeed) { Text("换一批") }
        }
    }
}

@Composable
private fun FeedRailAction(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.36f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}