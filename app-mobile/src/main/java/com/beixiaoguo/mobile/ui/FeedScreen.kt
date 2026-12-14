package com.beixiaoguo.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DanmakuOverlayView
import com.beixiaoguo.player.PlaybackSnapshot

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
    library: LocalLibraryStore,
    libraryRevision: Int,
    onRetryRefresh: () -> Unit,
    onOpenSeries: (WorkCard) -> Unit,
    onOpenFullscreenPlayer: (WorkCard) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
    onToggleFollowUp: (WorkCard) -> Unit,
    onNotInterested: (WorkCard) -> Unit,
) {
    val selectedCard = cards.getOrNull(pagerState.currentPage)
    var feedSeekFraction by remember(playback.episodeId) { mutableStateOf<Float?>(null) }
    val isFav = remember(selectedCard?.hardKey, libraryRevision) {
        selectedCard != null && library.isFavorite(selectedCard)
    }
    val isFollowing = remember(selectedCard?.hardKey, libraryRevision) {
        selectedCard != null && library.isFollowing(selectedCard)
    }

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
                    Button(onClick = onRetryRefresh) { Text("重新加载") }
                }
            }
            return@Box
        }

        // Video layer centered cleanly with Media3 PlayerView (only attached when Feed owns playback).
        if (playerAttachedToFeed) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        player = engine.player
                    }
                },
                update = { view -> if (view.player !== engine.player) view.player = engine.player },
                onRelease = { view -> view.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (selectedCard != null && !playback.isPlaying && playback.firstFrameMs == 0L) {
            AsyncImage(
                model = selectedCard.coverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().alpha(0.45f),
                contentScale = ContentScale.Crop,
            )
        }

        if (playerAttachedToFeed) {
            AndroidView(
                factory = { DanmakuOverlayView(it).apply { setComments(danmakuComments) } },
                update = {
                    it.setComments(danmakuComments)
                    it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
                },
                modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 44.dp),
            )
        }

        // Hongguo-style full-screen VerticalPager for swiping between dramas.
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { index -> cards[index].hardKey },
        ) { page ->
            val card = cards[page]
            val isCurrent = page == pagerState.currentPage
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { if (isCurrent) engine.pauseOrResume() },
            ) {
                // Soft top/bottom vignette for readable text.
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

                // Center pause / loading indicator.
                if (isCurrent) {
                    when {
                        playback.status == "loading" || playback.status == "buffering" ->
                            CircularProgressIndicator(
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.align(Alignment.Center).size(36.dp),
                            )
                        !playback.isPlaying && playback.status == "paused" ->
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "已暂停",
                                tint = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.align(Alignment.Center).size(72.dp),
                            )
                    }
                }

                // Right-side Hongguo-style vertical action rail.
                Column(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 28.dp),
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

                // Bottom-left drama info + click to enter series detail.
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.78f)
                        .padding(start = 16.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable { onOpenFullscreenPlayer(card) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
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
                    if (isCurrent && (playback.status == "failed" || error.isNotBlank())) {
                        Text(
                            playback.message.ifBlank { error },
                            color = Color(0xFFFFB4AB),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        // Seekable progress line: keep the visual line slim, but give it a generous touch target.
        if (playback.durationMs > 0L) {
            val liveFraction = (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
            val shownFraction = (feedSeekFraction ?: liveFraction).coerceIn(0f, 1f)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(playback.durationMs, playback.episodeId) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            var target = (down.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            feedSeekFraction = target
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                target = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                feedSeekFraction = target
                                if (change.pressed) {
                                    change.consume()
                                } else {
                                    break
                                }
                            }
                            engine.seekTo((playback.durationMs.toFloat() * target).toLong().coerceIn(0L, playback.durationMs))
                            feedSeekFraction = null
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                LinearProgressIndicator(
                    progress = { shownFraction },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = Color.White.copy(alpha = 0.9f),
                    trackColor = Color.White.copy(alpha = 0.22f),
                )
            }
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
