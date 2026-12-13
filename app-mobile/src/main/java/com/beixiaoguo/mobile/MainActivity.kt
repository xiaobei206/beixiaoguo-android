package com.beixiaoguo.mobile

import android.os.Bundle
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import coil.compose.AsyncImage
import com.beixiaoguo.coreadapter.CoreClientProvider
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.FollowUpNotice
import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.LocalLibraryBackupIO
import com.beixiaoguo.domain.RankGroup
import com.beixiaoguo.domain.RankedWork
import com.beixiaoguo.domain.ReleaseEntry
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DanmakuOverlayView
import com.beixiaoguo.player.DecoderCapabilities
import com.beixiaoguo.player.PlaybackDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackDiagnostics.initialize(applicationContext)
        CoreClientProvider.setDiagnosticSink(PlaybackDiagnostics::record)
        val coreBuildProvenance = runCatching {
            assets.open("CORE_BUILD_PROVENANCE.txt").bufferedReader().use { it.readText().trimEnd() }
        }.getOrElse { "CORE_BUILD_PROVENANCE_MISSING; " + it.javaClass.simpleName + ": " + (it.message ?: "") }
        PlaybackDiagnostics.record(
            "CORE_BUILD_PROVENANCE_BEGIN\n" + coreBuildProvenance + "\nCORE_BUILD_PROVENANCE_END"
        )
        PlaybackDiagnostics.record("APP_ACTIVITY_CREATE; savedInstanceState=" + (savedInstanceState != null))
        window.statusBarColor = android.graphics.Color.rgb(253, 253, 248)
        window.navigationBarColor = android.graphics.Color.rgb(253, 253, 248)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF4A8C2A),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFFC3E58F),
                    onPrimaryContainer = Color(0xFF0F2400),
                    secondary = Color(0xFF56624B),
                    background = Color(0xFFFDFDF8),
                    surface = Color(0xFFFDFDF8),
                    onSurface = Color(0xFF1A1C18),
                    surfaceVariant = Color(0xFFE0E4D6),
                    onSurfaceVariant = Color(0xFF5B6052),
                    error = Color(0xFFB3261E)
                )
            ) { MobileRoot(lifecycleOwner = this@MainActivity) }
        }
    }
}

private enum class MobileTab(val label: String) { FEED("推荐"), RANK("榜单"), NEW("新剧"), SAVED("我的"), SEARCH("搜索") }


@Composable
private fun MobileRoot(lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    val client = remember { CoreClientProvider.get(context) }
    val library = remember { LocalLibraryStore(context) }
    val repository = remember { CoreCatalogRepository(client, library, PlaybackDiagnostics::record) }
    val engine = remember { CorePlaybackEngine(context, client) }
    val playback by engine.state.collectAsState()
    val scope = rememberCoroutineScope()

    var feed by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var feedLoading by remember { mutableStateOf(true) }
    var feedCursor by remember { mutableStateOf("") }
    var feedHasMore by remember { mutableStateOf(false) }
    var feedLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }
    var danmakuComments by remember { mutableStateOf<List<DanmakuComment>>(emptyList()) }
    var danmakuEnabled by rememberSaveable { mutableStateOf(library.booleanSetting("danmaku_enabled", true)) }
    var followUpNotices by remember { mutableStateOf<List<FollowUpNotice>>(emptyList()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var playerCard by remember { mutableStateOf<WorkCard?>(null) }
    var feedPageIndex by rememberSaveable { mutableIntStateOf(0) }
    var feedSelectedCard by remember { mutableStateOf<WorkCard?>(null) }
    var activeDetail by remember { mutableStateOf<WorkDetail?>(null) }
    var showEpisodes by rememberSaveable { mutableStateOf(false) }
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    var showQuality by rememberSaveable { mutableStateOf(false) }
    var showLicense by rememberSaveable { mutableStateOf(false) }
    var licenseText by remember { mutableStateOf("") }
    var speedValue by remember { mutableFloatStateOf(1f) }

    suspend fun refreshFeed() {
        PlaybackDiagnostics.record("HOME_REFRESH_START")
        feedLoading = true
        feedLoadingMore = false
        loadError = ""
        feed = emptyList()
        feedPageIndex = 0
        feedSelectedCard = null
        feedCursor = ""
        feedHasMore = false
        try {
            val page = repository.discoverPage("推荐", "")
            feed = page.items.distinctBy { it.hardKey }
            feedSelectedCard = feed.firstOrNull()
            feedCursor = page.cursor
            feedHasMore = page.hasMore && page.cursor.isNotBlank()
            PlaybackDiagnostics.record("HOME_REFRESH_DONE pages=1; cards=" + feed.size +
                "; hasMore=" + feedHasMore + "; cursorLength=" + feedCursor.length)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PlaybackDiagnostics.recordThrowable("HOME_REFRESH_FAILED", error)
            loadError = error.message ?: "推荐目录请求失败"
        } finally {
            feedLoading = false
        }
    }

    suspend fun loadMoreFeed() {
        if (feedLoadingMore || !feedHasMore || feedCursor.isBlank()) return
        val previousCursor = feedCursor
        PlaybackDiagnostics.record("HOME_LOAD_MORE_START; cursorLength=" + previousCursor.length +
            "; existingCards=" + feed.size)
        feedLoadingMore = true
        try {
            val page = repository.discoverPage("推荐", previousCursor)
            if (page.cursor == previousCursor && page.items.isEmpty()) {
                feedHasMore = false
            } else {
                feed = (feed + page.items).distinctBy { it.hardKey }
                feedCursor = page.cursor
                feedHasMore = page.hasMore && page.cursor.isNotBlank() && page.cursor != previousCursor
            }
            PlaybackDiagnostics.record("HOME_LOAD_MORE_DONE; totalCards=" + feed.size +
                "; pageItems=" + page.items.size + "; hasMore=" + feedHasMore)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PlaybackDiagnostics.recordThrowable("HOME_LOAD_MORE_FAILED", error)
            loadError = error.message ?: "推荐流加载更多失败"
        } finally {
            feedLoadingMore = false
        }
    }

    fun playWork(card: WorkCard) {
        PlaybackDiagnostics.record("UI_PLAY_WORK; id=" + card.id + "; title=" + card.title +
            "; source=" + card.sourceId + "; episodeCount=" + card.episodeCount)
        loadError = ""
        playerCard = card
        playerOpen = true
    }

    LaunchedEffect(Unit) {
        refreshFeed()
        followUpNotices = runCatching { repository.scanFollowUps() }.getOrDefault(emptyList())
    }

    LaunchedEffect(tab) {
        if (tab == 3) {
            val newNotices = runCatching { repository.scanFollowUps() }.getOrDefault(emptyList())
            if (newNotices.isNotEmpty()) followUpNotices = newNotices
        }
    }

    // Shared playback state machine for feed autoplay and the full player.
    LaunchedEffect(tab, playerOpen, playerCard?.hardKey, feedSelectedCard?.hardKey) {
        val card = when {
            playerOpen -> playerCard
            tab == 0 -> feedSelectedCard
            else -> null
        }
        if (card == null) {
            if (engine.state.value.isPlaying) engine.pause()
            return@LaunchedEffect
        }
        val snapshot = engine.state.value
        if (snapshot.workId != card.id || snapshot.status == "idle" ||
            snapshot.status == "failed" || snapshot.status == "ended"
        ) {
            try {
                PlaybackDiagnostics.record(
                    (if (playerOpen) "UI_OPEN_FULL_PLAYER" else "UI_AUTOPLAY_FEED") +
                        "; id=" + card.id + "; title=" + card.title
                )
                engine.cancelCurrentAndAwait()
                val detail = repository.detail(card)
                currentCoroutineContext().ensureActive()
                val stillCurrent = if (playerOpen) playerCard?.hardKey == card.hardKey
                    else tab == 0 && !playerOpen && feedSelectedCard?.hardKey == card.hardKey
                if (!stillCurrent) return@LaunchedEffect
                activeDetail = detail
                val resume = library.progress(card)
                engine.play(detail, resume?.episodeIndex ?: 0, resume?.positionMs ?: 0L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val stillCurrent = if (playerOpen) playerCard?.hardKey == card.hardKey
                    else tab == 0 && !playerOpen && feedSelectedCard?.hardKey == card.hardKey
                if (stillCurrent) loadError = error.message ?: "播放详情读取失败"
            }
        } else if (engine.state.value.status == "paused") {
            engine.player.play()
        }
        if (!playerOpen && tab == 0) {
            delay(5_000)
            if (engine.player.isPlaying && engine.state.value.workId == card.id &&
                feedSelectedCard?.hardKey == card.hardKey && tab == 0 && !playerOpen
            ) library.markFeedSeen(card)
        }
    }

    LaunchedEffect(playback.workId, playback.episodeId, activeDetail?.card?.hardKey) {
        danmakuComments = emptyList()
        val detail = activeDetail ?: return@LaunchedEffect
        val episode = detail.episodes.firstOrNull { it.id == playback.episodeId } ?: return@LaunchedEffect
        var cursor = ""
        var pagesLoaded = 0
        while (pagesLoaded < 50) {
            val page = runCatching { repository.danmakuPage(detail.card, episode, cursor) }.getOrNull() ?: break
            danmakuComments = (danmakuComments + page.items)
                .distinctBy { it.id }
                .sortedBy { it.offsetMs }
                .take(2_000)
            if (!page.hasMore || page.cursor.isBlank() || page.endMs <= 0L) break
            cursor = page.cursor
            pagesLoaded++
            val threshold = (page.endMs - 5_000L).coerceAtLeast(page.startMs)
            val reached = engine.state.first { state ->
                state.episodeId != episode.id || state.positionMs >= threshold ||
                    state.status == "failed" || state.status == "ended"
            }
            if (reached.episodeId != episode.id || reached.status == "failed" || reached.status == "ended") break
        }
    }

    LaunchedEffect(playback.workId, playback.episodeId, playback.positionMs / 10_000L) {
        val detail = activeDetail
        if (detail != null && playback.episodeId.isNotBlank() && playback.positionMs > 0L) {
            library.recordProgress(detail.card, playback.episodeId, playback.episodeIndex, playback.positionMs)
        }
    }

    DisposableEffect(lifecycleOwner, engine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                engine.pause()
                val detail = activeDetail
                val snapshot = engine.state.value
                if (detail != null && snapshot.episodeId.isNotBlank() && snapshot.positionMs > 0L) {
                    library.recordProgress(detail.card, snapshot.episodeId, snapshot.episodeIndex, snapshot.positionMs)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            engine.release()
        }
    }

    BackHandler(enabled = showEpisodes || showSpeed || showQuality || showLicense || playerOpen) {
        when {
            showEpisodes -> showEpisodes = false
            showSpeed -> showSpeed = false
            showQuality -> showQuality = false
            showLicense -> showLicense = false
            playerOpen -> {
                playerOpen = false
                engine.pause()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(if (tab == 0) Color(0xFF08090C) else Color(0xFFFDFDF8))) {
        if (tab == 0) {
            FeedPage(
                feed = feed, loading = feedLoading, loadingMore = feedLoadingMore, hasMore = feedHasMore,
                error = loadError, initialPage = feedPageIndex, active = !playerOpen, playback = playback,
                activeDetail = activeDetail, comments = danmakuComments, danmakuEnabled = danmakuEnabled, engine = engine,
                onPageChanged = { index, card ->
                    feedPageIndex = index
                    if (feedSelectedCard?.hardKey != card?.hardKey) {
                        feedSelectedCard = card
                        if (card != null) PlaybackDiagnostics.record(
                            "UI_FEED_PAGE_SELECTED index=" + index + "; id=" + card.id + "; title=" + card.title
                        )
                    }
                },
                onRefresh = { scope.launch { refreshFeed() } },
                onLoadMore = { scope.launch { loadMoreFeed() } },
                onPlay = ::playWork,
                onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ },
                onFollowUp = { card -> library.toggleFollowUp(card); libraryRevision++ },
                onNotInterested = { card ->
                    library.markNotInterested(card)
                    val remaining = feed.filterNot { it.hardKey == card.hardKey }
                    feed = remaining
                    feedPageIndex = feedPageIndex.coerceAtMost((remaining.size - 1).coerceAtLeast(0))
                    feedSelectedCard = remaining.getOrNull(feedPageIndex)
                    libraryRevision++
                },
                isFavorite = library::isFavorite, isFollowing = library::isFollowing,
                onShowEpisodes = { showEpisodes = true }, onShowQuality = { showQuality = true },
                onShowSpeed = { speedValue = playback.speed; showSpeed = true },
                onToggleAutoPlay = { engine.setAutoPlayNext(!playback.autoPlayNext) },
                onToggleDanmaku = {
                    danmakuEnabled = !danmakuEnabled
                    library.setBooleanSetting("danmaku_enabled", danmakuEnabled)
                },
                onRetry = { activeDetail?.let { engine.play(it, playback.episodeIndex, playback.positionMs) } }
            )
            if (!playerOpen) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xDD08090C))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                ) {
                    MobileTab.entries.forEachIndexed { index, item ->
                        TextButton(
                            onClick = { if (tab != index) tab = index else if (index == 0) scope.launch { refreshFeed() } },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(item.label, color = if (tab == index) Color(0xFFBFD0FF) else Color.White.copy(alpha = 0.76f),
                                fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        1 -> RankPage(repository, library, libraryRevision, onPlay = ::playWork,
                            onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ })
                        2 -> NewReleasesPage(repository, library, libraryRevision, onPlay = ::playWork,
                            onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ })
                        3 -> SavedPage(
                            library = library, revision = libraryRevision, engine = engine, onPlay = ::playWork,
                            onRefresh = { libraryRevision++ },
                            onLicense = {
                                licenseText = runCatching {
                                    context.assets.open("licenses/CORE_THIRD_PARTY_LICENSES_AND_NOTICES.md").bufferedReader().use { it.readText() }
                                }.getOrElse { "第三方许可证清单尚未下载。运行 scripts/fetch-core-aar.sh 后重新构建即可查看完整声明。 " + it.message }
                                showLicense = true
                            }
                        )
                        else -> SearchPage(repository = repository, library = library, libraryRevision = libraryRevision,
                            onPlay = ::playWork, onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ })
                    }
                }
                if (!playerOpen) {
                    Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        MobileTab.entries.forEachIndexed { index, item ->
                            TextButton(onClick = { tab = index }) {
                                Text(item.label, color = if (tab == index) MaterialTheme.colorScheme.primary else Color(0xFF65718A),
                                    fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }
        if (playerOpen && playerCard != null) {
            PlayerScreen(
                card = playerCard!!, playback = playback, comments = danmakuComments,
                danmakuEnabled = danmakuEnabled, engine = engine,
                onClose = { playerOpen = false; engine.pause() },
                onToggleDanmaku = { danmakuEnabled = !danmakuEnabled; library.setBooleanSetting("danmaku_enabled", danmakuEnabled) },
                onShowEpisodes = { showEpisodes = true }, onShowQuality = { showQuality = true },
                onShowSpeed = { speedValue = playback.speed; showSpeed = true },
                onToggleAutoPlay = { engine.setAutoPlayNext(!playback.autoPlayNext) },
                onRetry = { activeDetail?.let { engine.play(it, playback.episodeIndex, playback.positionMs) } }
            )
        }
    }

    if (showEpisodes && activeDetail != null) {
        AlertDialog(
            onDismissRequest = { showEpisodes = false },
            title = { Text(activeDetail!!.card.title + " · 选集") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(activeDetail!!.episodes.take(300), key = { it.id }) { episode ->
                        TextButton(
                            onClick = {
                                engine.chooseEpisode(episode.index)
                                showEpisodes = false
                            },
                            enabled = episode.playable || !episode.playabilityKnown,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val suffix = when {
                                episode.playabilityKnown && !episode.playable -> " · 暂不可播"
                                episode.index == playback.episodeIndex -> " · 正在播放"
                                else -> ""
                            }
                            Text(episode.title + suffix, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showEpisodes = false }) { Text("关闭") } }
        )
    }

    if (showQuality) {
        AlertDialog(
            onDismissRequest = { showQuality = false },
            title = { Text("选择清晰度") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(playback.availableVariants.mapIndexed { index, title -> index to title }, key = { it.first }) { item ->
                        TextButton(
                            onClick = { engine.selectVariant(item.first); showQuality = false },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(item.second + if (item.second == playback.variantTitle) " · 当前" else "") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQuality = false }) { Text("关闭") } }
        )
    }

    if (showSpeed) {
        AlertDialog(
            onDismissRequest = { showSpeed = false },
            title = { Text("播放速度 · " + String.format(Locale.US, "%.1fx", speedValue)) },
            text = {
                Column {
                    Slider(value = speedValue, onValueChange = { speedValue = (it * 10).roundToInt() / 10f },
                        valueRange = 0.5f..5f, steps = 44)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("0.5×"); Text("1×"); Text("2.5×"); Text("5×")
                    }
                }
            },
            confirmButton = { Button(onClick = { engine.setSpeed(speedValue); showSpeed = false }) { Text("应用") } },
            dismissButton = { TextButton(onClick = { showSpeed = false }) { Text("取消") } }
        )
    }

    if (followUpNotices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { followUpNotices = emptyList() },
            title = { Text("追更有新进展") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    followUpNotices.take(5).forEach { notice ->
                        Text(
                            notice.card.title + "：更新至 " + notice.currentEpisodeCount +
                                " 集（此前 " + notice.previousEpisodeCount + " 集）"
                        )
                    }
                    if (followUpNotices.size > 5) Text("另有 " + (followUpNotices.size - 5) + " 部作品有更新")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val card = followUpNotices.firstOrNull()?.card
                    followUpNotices = emptyList()
                    if (card != null) playWork(card)
                }) { Text("查看作品") }
            },
            dismissButton = { TextButton(onClick = { followUpNotices = emptyList() }) { Text("知道了") } }
        )
    }

    if (showLicense) {
        AlertDialog(
            onDismissRequest = { showLicense = false },
            title = { Text("第三方许可证与声明") },
            text = { Text(licenseText, Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { showLicense = false }) { Text("关闭") } }
        )
    }
}

@Composable
private fun FeedPage(
    feed: List<WorkCard>, loading: Boolean, loadingMore: Boolean, hasMore: Boolean, error: String,
    initialPage: Int, active: Boolean, playback: com.beixiaoguo.player.PlaybackSnapshot,
    activeDetail: WorkDetail?, comments: List<DanmakuComment>, danmakuEnabled: Boolean, engine: CorePlaybackEngine,
    onPageChanged: (Int, WorkCard?) -> Unit, onRefresh: () -> Unit, onLoadMore: () -> Unit,
    onPlay: (WorkCard) -> Unit, onFavorite: (WorkCard) -> Unit, onFollowUp: (WorkCard) -> Unit,
    onNotInterested: (WorkCard) -> Unit, isFavorite: (WorkCard) -> Boolean, isFollowing: (WorkCard) -> Boolean,
    onShowEpisodes: () -> Unit, onShowQuality: () -> Unit, onShowSpeed: () -> Unit,
    onToggleAutoPlay: () -> Unit, onToggleDanmaku: () -> Unit, onRetry: () -> Unit
) {
    val pagerState = rememberPagerState(initialPage = initialPage.coerceAtLeast(0), pageCount = { feed.size })
    val selectedCard = feed.getOrNull(pagerState.currentPage)
    LaunchedEffect(initialPage, feed.size) {
        if (feed.isNotEmpty()) {
            val target = initialPage.coerceIn(0, feed.lastIndex)
            if (pagerState.currentPage != target) pagerState.scrollToPage(target)
        }
    }
    LaunchedEffect(pagerState.currentPage, feed.size) {
        onPageChanged(pagerState.currentPage, feed.getOrNull(pagerState.currentPage))
    }
    LaunchedEffect(pagerState.currentPage, feed.size, hasMore, loadingMore) {
        if (feed.isNotEmpty() && hasMore && !loadingMore &&
            pagerState.currentPage >= (feed.size - 4).coerceAtLeast(0)
        ) onLoadMore()
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
        if (active && selectedCard != null && !playback.isPlaying) {
            AsyncImage(model = selectedCard.coverUrl, contentDescription = null,
                modifier = Modifier.fillMaxSize().alpha(0.44f), contentScale = ContentScale.Crop)
        }
        if (active) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val videoAspect = if (playback.videoWidth > 0 && playback.videoHeight > 0)
                    playback.videoWidth.toFloat() / playback.videoHeight.toFloat() else 0f
                val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 0f
                val videoModifier = when {
                    videoAspect <= 0f || containerAspect <= 0f -> Modifier.fillMaxSize()
                    videoAspect > containerAspect -> Modifier.fillMaxWidth().aspectRatio(videoAspect)
                    else -> Modifier.fillMaxHeight().aspectRatio(videoAspect)
                }
                AndroidView(factory = { TextureView(it).also(engine::attach) }, modifier = videoModifier,
                    onRelease = { engine.detach(it) })
            }
            AndroidView(factory = { DanmakuOverlayView(it).apply { setComments(comments) } }, update = {
                it.setComments(comments)
                it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
            }, modifier = Modifier.fillMaxSize())
        }
        if (feed.isEmpty()) {
            Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("贝小果", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(when { loading -> "正在连接贝小果核心并加载推荐…"; error.isNotBlank() -> error; else -> "暂时没有可展示的短剧" },
                    color = Color.White.copy(alpha = 0.85f))
                if (!loading) { Spacer(Modifier.height(10.dp)); Button(onClick = onRefresh) { Text("重新加载") } }
            }
        } else {
            VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize(), key = { page -> feed[page].hardKey }) { page ->
                val card = feed[page]
                Box(Modifier.fillMaxSize().clickable { onPlay(card) }
                    .background(Brush.verticalGradient(listOf(Color(0x44000000), Color.Transparent, Color(0xE6000000))))) {
                    Column(Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 20.dp)) {
                        Text("BEIXIAOGUO", color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelMedium)
                        Text("贝小果", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Text("上下滑动自动播放 · 点按进入完整播放器",
                        Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).alpha(0.82f),
                        color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 88.dp)) {
                Text(selectedCard?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, maxLines = 2)
                if (!selectedCard?.description.isNullOrBlank()) Text(selectedCard?.description.orEmpty(),
                    color = Color.White.copy(alpha = 0.83f), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onShowEpisodes,
                        enabled = selectedCard != null && activeDetail?.card?.hardKey == selectedCard.hardKey &&
                            activeDetail?.episodes?.isNotEmpty() == true,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text("选集", color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = { selectedCard?.let(onPlay) }, enabled = selectedCard != null,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text("进入剧集 ›", color = Color(0xFFBFD0FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { selectedCard?.let(onFavorite) }, enabled = selectedCard != null,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(if (selectedCard != null && isFavorite(selectedCard)) "已收藏" else "收藏", color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = { selectedCard?.let(onFollowUp) }, enabled = selectedCard != null,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(if (selectedCard != null && isFollowing(selectedCard)) "已追更" else "追更", color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = { selectedCard?.let(onNotInterested) }, enabled = selectedCard != null,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text("不感兴趣", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(formatTime(if (playback.durationMs > 0) playback.positionMs else 0L), color = Color.White,
                        style = MaterialTheme.typography.labelSmall)
                    var seekFraction by remember(playback.episodeId) { mutableFloatStateOf(0f) }
                    var dragging by remember(playback.episodeId) { mutableStateOf(false) }
                    Slider(value = if (dragging) seekFraction else if (playback.durationMs > 0)
                        (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { seekFraction = it; dragging = true },
                        onValueChangeFinished = { engine.seekTo((playback.durationMs * seekFraction).toLong()); dragging = false },
                        enabled = playback.durationMs > 0, modifier = Modifier.weight(1f))
                    Text(formatTime(playback.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { engine.previousEpisode() }) { Text("上一集", color = Color.White, fontSize = 13.sp) }
                    TextButton(onClick = { engine.pauseOrResume() }) {
                        Text(if (playback.isPlaying) "暂停" else "播放", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { engine.nextEpisode() }) { Text("下一集", color = Color.White, fontSize = 13.sp) }
                }
                Row(horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onShowQuality, enabled = playback.availableVariants.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) { Text("清晰度", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = onShowSpeed, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(String.format(Locale.US, "%.1fx", playback.speed), color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = onToggleAutoPlay, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(if (playback.autoPlayNext) "连播✓" else "连播×", color = Color.White, fontSize = 12.sp)
                    }
                    TextButton(onClick = onToggleDanmaku, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(if (danmakuEnabled) "弹幕✓" else "弹幕×", color = Color.White, fontSize = 12.sp)
                    }
                }
                if (playback.status == "failed" || error.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(playback.message.ifBlank { error }, Modifier.weight(1f), color = Color(0xFFFFB4AB),
                            style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        TextButton(onClick = onRetry) { Text("重试", color = Color.White) }
                    }
                } else if (playback.status == "loading" || playback.status == "buffering") {
                    Text(playback.message.ifBlank { "正在加载视频…" }, color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.labelSmall)
                }
                if (loadingMore) Text("正在预载更多推荐…", color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun PosterCard(
    card: WorkCard,
    onPlay: (WorkCard) -> Unit,
    onFavorite: ((WorkCard) -> Unit)? = null,
    isFavorite: Boolean = false,
    badge: String = "",
    subtitle: String = "",
    playable: Boolean = true
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(enabled = playable) { onPlay(card) }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(12.dp))
                .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
        ) {
            AsyncImage(
                model = card.coverUrl,
                contentDescription = card.title,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            if (badge.isNotBlank()) {
                Text(
                    badge,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(Color(0xDD263126), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                card.title,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            if (onFavorite != null) {
                Spacer(Modifier.width(3.dp))
                TextButton(
                    onClick = { onFavorite(card) },
                    modifier = Modifier.height(25.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)
                ) {
                    Text(if (isFavorite) "★" else "☆", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        val meta = subtitle.ifBlank { if (card.episodeCount > 0) "全" + card.episodeCount + "集" else "短剧" }
        Text(
            meta.ifBlank { " " },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1
        )
    }
}

@Composable
private fun PlayerScreen(
    card: WorkCard,
    playback: com.beixiaoguo.player.PlaybackSnapshot,
    comments: List<DanmakuComment>,
    danmakuEnabled: Boolean,
    engine: CorePlaybackEngine,
    onClose: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onShowEpisodes: () -> Unit,
    onShowQuality: () -> Unit,
    onShowSpeed: () -> Unit,
    onToggleAutoPlay: () -> Unit,
    onRetry: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Color(0xFF101521))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onClose) { Text("‹ 返回片库", color = Color.White, fontSize = 15.sp) }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(card.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("贝小果播放器", color = Color(0xFFABB7CB), fontSize = 12.sp)
            }
        }
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { TextureView(it).also(engine::attach) },
                modifier = Modifier.fillMaxSize(),
                onRelease = { engine.detach(it) }
            )
            AndroidView(
                factory = { DanmakuOverlayView(it).apply { setComments(comments) } },
                update = {
                    it.setComments(comments)
                    it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
                },
                modifier = Modifier.fillMaxSize()
            )
            if (playback.status == "loading" || playback.status == "buffering") {
                Text(playback.message.ifBlank { "正在加载视频…" }, color = Color.White, fontSize = 14.sp)
            } else if (!playback.isPlaying && playback.status != "failed") {
                TextButton(onClick = { engine.pauseOrResume() }) {
                    Text("▶ 继续播放", color = Color.White, fontSize = 16.sp)
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(card.title, color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                playback.episodeTitle.ifBlank { "第" + (playback.episodeIndex + 1) + "集" } +
                    if (playback.durationMs > 0L) "  ·  " + formatTime(playback.durationMs) else "",
                color = Color(0xFFB9C4D6),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(playback.positionMs), color = Color.White, fontSize = 13.sp)
                var seekFraction by remember(playback.episodeId) { mutableFloatStateOf(0f) }
                var dragging by remember(playback.episodeId) { mutableStateOf(false) }
                Slider(
                    value = if (dragging) seekFraction else if (playback.durationMs > 0L)
                        (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f) else 0f,
                    onValueChange = { seekFraction = it; dragging = true },
                    onValueChangeFinished = {
                        engine.seekTo((playback.durationMs * seekFraction).toLong())
                        dragging = false
                    },
                    enabled = playback.durationMs > 0L,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(formatTime(playback.durationMs), color = Color.White, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { engine.previousEpisode() }, modifier = Modifier.weight(1f)) { Text("上一集") }
                Button(onClick = { engine.pauseOrResume() }, modifier = Modifier.weight(1.2f)) {
                    Text(if (playback.isPlaying) "暂停" else "播放")
                }
                OutlinedButton(onClick = { engine.nextEpisode() }, modifier = Modifier.weight(1f)) { Text("下一集") }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onShowEpisodes, modifier = Modifier.weight(1f)) { Text("选集") }
                OutlinedButton(
                    onClick = onShowQuality,
                    enabled = playback.availableVariants.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) { Text(playback.variantTitle.ifBlank { "清晰度" }) }
                OutlinedButton(onClick = onShowSpeed, modifier = Modifier.weight(1f)) {
                    Text(String.format(Locale.US, "%.1fx", playback.speed))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onToggleAutoPlay, modifier = Modifier.weight(1f)) {
                    Text(if (playback.autoPlayNext) "连播：开" else "连播：关", color = Color.White, fontSize = 14.sp)
                }
                TextButton(onClick = onToggleDanmaku, modifier = Modifier.weight(1f)) {
                    Text(if (danmakuEnabled) "弹幕：开" else "弹幕：关", color = Color.White, fontSize = 14.sp)
                }
            }
            if (playback.status == "failed" || playback.message.isNotBlank()) {
                Text(
                    playback.message,
                    color = if (playback.status == "failed") Color(0xFFFFA8A8) else Color(0xFFB9C4D6),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (playback.status == "failed") {
                    TextButton(onClick = onRetry) { Text("重试", color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun SearchPage(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var suggestionMessage by remember { mutableStateOf("") }
    var hot by remember { mutableStateOf<List<String>>(emptyList()) }
    var history by remember { mutableStateOf(library.searchHistory()) }
    var results by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var searchCursor by remember { mutableStateOf("") }
    var searchHasMore by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("搜索剧名、题材或关键词；结果会边加载边显示") }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searchMoreError by remember { mutableStateOf("") }
    var hotLoading by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }

    suspend fun executeSearch(term: String, append: Boolean = false) {
        val q = term.trim()
        if (q.isEmpty()) { message = "请先输入剧名或关键词"; return }
        if (append && (loadingMore || searching || !searchHasMore || searchCursor.isBlank())) return
        if (!append) {
            searchGeneration++
            submittedQuery = q
            results = emptyList()
            searchCursor = ""
            searchHasMore = false
            loadingMore = false
            searchMoreError = ""
            searching = true
            message = "正在搜索短剧…"
            gridState.scrollToItem(0)
        } else {
            loadingMore = true
            searchMoreError = ""
        }
        val generation = searchGeneration
        var cursor = if (append) searchCursor else ""
        try {
            var merged = if (append) results else emptyList()
            var nextCursor = cursor
            var hasMore = false
            var pagesFetched = 0
            var pageItems = 0
            // Show the first usable page immediately. If a provider returns an empty
            // envelope with a continuation cursor, walk at most three more pages to
            // find the actual result list instead of getting stuck on an empty screen.
            while (pagesFetched < 4) {
                val page = repository.searchPage(q, cursor, 30)
                pageItems += page.items.size
                val previousCount = merged.size
                merged = (merged + page.items).distinctBy { it.hardKey }
                val addedUniqueItems = merged.size > previousCount
                nextCursor = page.cursor
                hasMore = page.hasMore && nextCursor.isNotBlank() && nextCursor != cursor
                pagesFetched++
                // The append path must also step over empty or duplicate-only pages.
                // Stop as soon as the current request actually adds new cards, or once
                // the cursor ends / this bounded four-page recovery window is exhausted.
                if (addedUniqueItems || !hasMore || pagesFetched >= 4) break
                cursor = nextCursor
            }

            if (generation == searchGeneration) {
                results = merged
                searchCursor = nextCursor
                searchHasMore = hasMore
                searchMoreError = ""
                message = when {
                    results.isNotEmpty() -> ""
                    hasMore -> "当前分页暂时没有短剧，可继续请求下一页"
                    else -> "没有找到短剧，换个关键词，或点选下方热搜试试"
                }
                history = library.searchHistory()
                PlaybackDiagnostics.record(
                    "UI_SEARCH_PAGE_RENDERED; queryChars=" + q.length +
                        "; append=" + append + "; pagesFetched=" + pagesFetched +
                        "; pageItems=" + pageItems + "; totalItems=" + merged.size +
                        "; hasMore=" + hasMore + "; cursorLength=" + nextCursor.length
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (generation == searchGeneration) {
                val detail = error.message ?: error.javaClass.simpleName
                if (append && results.isNotEmpty()) searchMoreError = "加载更多失败：" + detail
                else { message = "搜索失败：" + detail; if (!append) results = emptyList() }
                history = library.searchHistory()
                PlaybackDiagnostics.record("UI_SEARCH_FAILED; queryChars=" + q.length +
                    "; append=" + append + "; message=" + detail)
            }
        } finally {
            if (generation == searchGeneration) { searching = false; loadingMore = false }
        }
    }

    LaunchedEffect(Unit) {
        hotLoading = true
        hot = repository.hotSearch()
        history = library.searchHistory()
        hotLoading = false
    }
    LaunchedEffect(query) {
        val prefix = query.trim()
        suggestions = emptyList()
        suggestionMessage = ""
        if (prefix.isBlank()) return@LaunchedEffect
        delay(300)
        try {
            val values = repository.suggestions(prefix.take(128))
            if (query.trim() == prefix) suggestions = values
        } catch (error: Throwable) {
            if (query.trim() == prefix) suggestionMessage = "联想暂时不可用，仍可直接搜索"
        }
    }
    LaunchedEffect(gridState, results.size, searchHasMore, loadingMore, searching, submittedQuery, searchMoreError) {
        if (results.isEmpty() || !searchHasMore || loadingMore || searching || searchMoreError.isNotBlank()) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (lastVisible >= results.size - 4 && !loadingMore && !searching && searchHasMore) {
                    executeSearch(submittedQuery, append = true)
                }
            }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFFDFDF8)).padding(horizontal = 14.dp)) {
        Text("搜索短剧", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("剧名或关键词", fontSize = 14.sp) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { scope.launch { executeSearch(query) } })
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { scope.launch { executeSearch(query) } }, enabled = query.isNotBlank() && !searching) {
                Text(if (searching) "搜索中" else "搜索", fontSize = 14.sp)
            }
        }
        if (suggestions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(suggestions.take(8)) { term ->
                    TextButton(onClick = { query = term; scope.launch { executeSearch(term) } }) {
                        Text(term, maxLines = 1, fontSize = 13.sp)
                    }
                }
            }
        } else if (suggestionMessage.isNotBlank()) {
            Text(suggestionMessage, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }

        if (results.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("搜索结果 · " + results.size, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (searchHasMore) Text("继续上滑加载", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            if (searchMoreError.isNotBlank()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(searchMoreError, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 12.sp, maxLines = 2)
                    TextButton(onClick = { scope.launch { executeSearch(submittedQuery, append = true) } },
                        enabled = !loadingMore && searchHasMore,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) { Text("重试", fontSize = 12.sp) }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(results, key = { it.hardKey }) { card ->
                    PosterCard(card, onPlay, onFavorite, card.hardKey in favoriteKeys)
                }
                if (searchHasMore || loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton(
                            onClick = { scope.launch { executeSearch(submittedQuery, append = true) } },
                            enabled = searchHasMore && !loadingMore && !searching,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        ) { Text(if (loadingMore) "正在加载更多…" else "加载更多结果") }
                    }
                }
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                Text(message, Modifier.padding(vertical = 10.dp),
                    color = if (message.startsWith("搜索失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp)
                if (submittedQuery.isNotBlank() && (searchHasMore || message.startsWith("搜索失败"))) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                executeSearch(submittedQuery, append = searchHasMore)
                            }
                        },
                        enabled = !loadingMore && !searching,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Text(if (loadingMore) "正在加载更多…" else if (message.startsWith("搜索失败")) "重试搜索" else "继续加载下一页")
                    }
                }
                if (query.isBlank()) {
                    if (history.isNotEmpty()) {
                        Text("最近搜索", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(history.take(8)) { term ->
                                TextButton(onClick = { query = term; scope.launch { executeSearch(term) } }) {
                                    Text(term, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    Text("大家在搜", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    when {
                        hot.isNotEmpty() -> hot.take(20).forEach { term ->
                            TextButton(onClick = { query = term; scope.launch { executeSearch(term) } },
                                modifier = Modifier.fillMaxWidth()) { Text(term, fontSize = 14.sp) }
                        }
                        hotLoading -> Text("正在加载热搜…", fontSize = 14.sp)
                        else -> Text("暂时没有热搜词，直接输入剧名也可以搜索", fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RankPage(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var groups by remember { mutableStateOf<List<RankGroup>>(emptyList()) }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<RankedWork>>(emptyList()) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        loading = true
        runCatching { repository.rankGroups() }
            .onSuccess {
                groups = it
                if (selectedId.isBlank() || it.none { group -> group.id == selectedId }) selectedId = it.firstOrNull()?.id.orEmpty()
            }
            .onFailure { error = it.message ?: "榜单加载失败" }
        loading = false
    }
    LaunchedEffect(selectedId) {
        if (selectedId.isBlank()) return@LaunchedEffect
        loading = true
        error = ""
        runCatching { repository.rankRows(selectedId, 0) }
            .onSuccess { page ->
                rows = page.items
                nextOffset = page.nextOffset
                hasMore = page.hasMore
                gridState.scrollToItem(0)
            }
            .onFailure { error = it.message ?: "榜单内容加载失败" }
        loading = false
    }

    fun loadMore() {
        if (loading || !hasMore || selectedId.isBlank()) return
        scope.launch {
            loading = true
            runCatching { repository.rankRows(selectedId, nextOffset) }
                .onSuccess { page ->
                    rows = (rows + page.items).distinctBy { it.card.hardKey }
                    nextOffset = page.nextOffset
                    hasMore = page.hasMore
                }
                .onFailure { error = it.message ?: "加载更多失败" }
            loading = false
        }
    }
    LaunchedEffect(gridState, rows.size, hasMore, loading) {
        if (rows.isEmpty() || !hasMore || loading) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible -> if (lastVisible >= rows.size - 5) loadMore() }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFFDFDF8)).padding(horizontal = 14.dp)) {
        Text("短剧榜单", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp))
        if (groups.any { it.isFallback }) {
            Text("使用 Core 提供的常见榜单入口", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        if (groups.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(groups, key = { it.id }) { group ->
                    if (selectedId == group.id) Button(onClick = { selectedId = group.id }) { Text(group.name, fontSize = 12.sp) }
                    else OutlinedButton(onClick = { selectedId = group.id }) { Text(group.name, fontSize = 12.sp) }
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        if (rows.isEmpty() && loading) {
            Text("正在加载榜单…", fontSize = 15.sp, modifier = Modifier.padding(12.dp))
        } else if (rows.isEmpty()) {
            Text("暂无榜单内容", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(rows, key = { it.card.hardKey }) { item ->
                    PosterCard(
                        card = item.card,
                        onPlay = onPlay,
                        onFavorite = onFavorite,
                        isFavorite = item.card.hardKey in favoriteKeys,
                        badge = "NO." + item.rank,
                        subtitle = item.score.ifBlank { if (item.card.episodeCount > 0) "全" + item.card.episodeCount + "集" else "榜单短剧" }
                    )
                }
                if (hasMore || loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    OutlinedButton(onClick = ::loadMore, enabled = !loading && hasMore,
                        modifier = Modifier.fillMaxWidth()) { Text(if (loading) "加载中…" else "加载更多") }
                }
            }
        }
    }
}

@Composable
private fun NewReleasesPage(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var entries by remember { mutableStateOf<List<ReleaseEntry>>(emptyList()) }
    var dates by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedDate by rememberSaveable { mutableStateOf("") }
    var cursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun loadPage(date: String, reset: Boolean) {
        if (loading) return
        scope.launch {
            loading = true
            error = ""
            val nextCursor = if (reset) "" else cursor
            runCatching { repository.newReleasePage(date, nextCursor) }
                .onSuccess { page ->
                    entries = if (reset) page.items else (entries + page.items).distinctBy { it.card.hardKey }
                    if (dates.isEmpty()) dates = page.dates
                    selectedDate = page.date.ifBlank { selectedDate }
                    cursor = page.cursor
                    hasMore = page.hasMore
                    if (reset) gridState.scrollToItem(0)
                }
                .onFailure { error = it.message ?: "新剧日历加载失败" }
            loading = false
        }
    }
    LaunchedEffect(Unit) { loadPage("", true) }
    LaunchedEffect(gridState, entries.size, hasMore, loading) {
        if (entries.isEmpty() || !hasMore || loading) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible -> if (lastVisible >= entries.size - 5) loadPage(selectedDate, false) }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFFDFDF8)).padding(horizontal = 14.dp)) {
        Text("新剧日历", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp))
        if (dates.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                items(dates.take(14), key = { it }) { date ->
                    if (date == selectedDate) Button(onClick = { selectedDate = date; loadPage(date, true) }) { Text(date, fontSize = 12.sp) }
                    else OutlinedButton(onClick = { selectedDate = date; loadPage(date, true) }) { Text(date, fontSize = 12.sp) }
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        if (entries.isEmpty() && loading) Text("正在加载新剧…", fontSize = 15.sp)
        else if (entries.isEmpty()) Text("该日期暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        if (entries.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(entries, key = { it.card.hardKey }) { entry ->
                    val status = when {
                        entry.online -> entry.note.ifBlank { "已上线" }
                        entry.publishAt.isNotBlank() -> "预计 " + entry.publishAt
                        else -> entry.note.ifBlank { "待上线" }
                    }
                    PosterCard(
                        card = entry.card,
                        onPlay = onPlay,
                        onFavorite = onFavorite,
                        isFavorite = entry.card.hardKey in favoriteKeys,
                        badge = if (entry.online) "已上线" else "待上线",
                        subtitle = status.ifBlank { entry.heat },
                        playable = entry.online
                    )
                }
                if (hasMore || loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    OutlinedButton(onClick = { loadPage(selectedDate, false) }, enabled = !loading && hasMore,
                        modifier = Modifier.fillMaxWidth()) { Text(if (loading) "加载中…" else "加载更多") }
                }
            }
        }
    }
}

@Composable
private fun SavedPage(
    library: LocalLibraryStore,
    revision: Int,
    engine: CorePlaybackEngine,
    onPlay: (WorkCard) -> Unit,
    onRefresh: () -> Unit,
    onLicense: () -> Unit
) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    val rows = remember(section, revision) {
        when (section) { 0 -> library.favorites(); 1 -> library.followUps(); 2 -> library.history(); else -> emptyList() }
    }
    val gridState = rememberLazyGridState()
    Column(Modifier.fillMaxSize().background(Color(0xFFFDFDF8)).padding(horizontal = 14.dp)) {
        Text("我的片库", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("收藏", "追更", "历史", "设置").forEachIndexed { index, label ->
                if (section == index) Button(onClick = { section = index }) { Text(label, fontSize = 13.sp) }
                else OutlinedButton(onClick = { section = index }) { Text(label, fontSize = 13.sp) }
            }
        }
        if (section == 3) {
            SettingsPage(engine = engine, library = library, onRefresh = onRefresh, onLicense = onLicense)
        } else if (rows.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(top = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("这里还没有内容", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(rows, key = { it.hardKey }) { card ->
                    PosterCard(card, onPlay, onFavorite = { library.toggleFavorite(card); onRefresh() }, isFavorite = true)
                }
            }
        }
    }
}


@Composable
private fun SettingsPage(
    engine: CorePlaybackEngine,
    library: LocalLibraryStore,
    onRefresh: () -> Unit,
    onLicense: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decoderReport by remember { mutableStateOf("") }
    var exportBusy by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf("") }
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf("") }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            backupStatus = "正在导出本地片单与进度…"
            scope.launch {
                val result = runCatching { LocalLibraryBackupIO.exportToUri(context, uri, library) }
                backupBusy = false
                backupStatus = result.fold(
                    { "备份已保存。JSON 包含收藏、追更、历史、搜索历史和播放进度。" },
                    { "备份失败：" + (it.message ?: it.javaClass.simpleName) }
                )
            }
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            backupStatus = "正在验证并合并备份…"
            scope.launch {
                val result = runCatching { LocalLibraryBackupIO.importFromUri(context, uri, library) }
                backupBusy = false
                result.onSuccess { summary ->
                    backupStatus = "导入完成（合并模式，不会清除现有数据）：新增收藏 ${summary.favoritesAdded}、追更 ${summary.followUpsAdded}、历史 ${summary.historyAdded}、搜索词 ${summary.searchTermsAdded}；更新进度 ${summary.progressUpdated} 条。"
                    onRefresh()
                }.onFailure {
                    backupStatus = "导入失败：" + (it.message ?: it.javaClass.simpleName)
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("我的 · 诊断", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Core: beixiaoguo-core-rust v1.0.0 · ABI 1")
        Text("新贝小果采用 Rust Core 单一运行时，媒体播放由 Media3 负责解码与渲染。")
        Spacer(Modifier.height(12.dp))
        Text("本地数据备份", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("可在设备之间迁移收藏、追更、观看历史、搜索历史和续播进度。导入采用合并模式，不会主动删除设备现有数据。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                enabled = !backupBusy,
                onClick = { backupExportLauncher.launch("beixiaoguo-library-${System.currentTimeMillis()}.json") },
                modifier = Modifier.weight(1f)
            ) { Text(if (backupBusy) "处理中…" else "导出备份") }
            Button(
                enabled = !backupBusy,
                onClick = { backupImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                modifier = Modifier.weight(1f)
            ) { Text("导入备份") }
        }
        if (backupStatus.isNotBlank()) {
            Text(backupStatus, color = if (backupStatus.startsWith("备份失败") || backupStatus.startsWith("导入失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { decoderReport = DecoderCapabilities.report() }, modifier = Modifier.fillMaxWidth()) {
            Text("检测本机视频解码器")
        }
        OutlinedButton(
            enabled = !exportBusy,
            onClick = {
                exportBusy = true
                exportStatus = "正在收集完整日志并写入 Downloads…"
                scope.launch {
                    val result = runCatching {
                        capturePlaybackSnapshotThenExport(
                            snapshotDispatcher = Dispatchers.Main.immediate,
                            captureSnapshot = engine::diagnosticsSnapshot
                        ) { playbackSnapshot ->
                            // exportToDownloads performs file I/O on Dispatchers.IO itself.
                            PlaybackDiagnostics.exportToDownloads(context, playbackSnapshot)
                        }
                    }
                    exportBusy = false
                    exportStatus = result.fold(
                        { if (it.publicDownloads) "已导出到公共下载目录：" + it.displayLocation
                            else "公共 Downloads 不可用，已回退保存到应用目录：" + it.displayLocation },
                        { "导出失败：" + (it.message ?: it.javaClass.simpleName) }
                    )
                    result.exceptionOrNull()?.let { PlaybackDiagnostics.recordThrowable("DIAGNOSTIC_EXPORT_FAILED", it) }
                    PlaybackDiagnostics.record("DIAGNOSTIC_EXPORT_RESULT; " + exportStatus)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (exportBusy) "正在导出完整 DEBUG TXT…" else "导出完整 DEBUG TXT（全部会话 / HTTP / Core / 播放器）")
        }
        if (exportStatus.isNotBlank()) {
            Text(exportStatus, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "TXT 会尽可能收集完整会话日志、Core 请求/响应、首页解析、榜单、详情、播放选流、代理、Media3 状态、轨道/编码器信息和异常堆栈。日志保存在应用私有目录，导出文件优先写入 Downloads/Beixiaoguo。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "隐私提醒：为排查问题，文件会保留原始媒体 URL、部分签名查询参数、作品/集数 ID、标题和 Core JSON；已识别的 Cookie、Authorization、Token、密钥字段会脱敏。请勿公开上传，只私下提供给项目维护者。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(8.dp))
        if (decoderReport.isNotBlank()) Text(decoderReport, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onLicense, modifier = Modifier.fillMaxWidth()) {
            Text("第三方许可证与声明")
        }
    }
}

private fun formatTime(value: Long): String {
    val seconds = (value.coerceAtLeast(0L) / 1000L)
    return "%02d:%02d".format(seconds / 60, seconds % 60)
}
