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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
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
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { MobileRoot(lifecycleOwner = this@MainActivity) } }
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
    var activeDetail by remember { mutableStateOf<WorkDetail?>(null) }
    var pinnedWork by remember { mutableStateOf<WorkCard?>(null) }
    var pendingPinKey by remember { mutableStateOf<String?>(null) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var showEpisodes by rememberSaveable { mutableStateOf(false) }
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    var showQuality by rememberSaveable { mutableStateOf(false) }
    var showLicense by rememberSaveable { mutableStateOf(false) }
    var licenseText by remember { mutableStateOf("") }
    var speedValue by remember { mutableFloatStateOf(1f) }

    suspend fun refreshFeed() {
        PlaybackDiagnostics.record("HOME_REFRESH_START")
        feedLoading = true
        loadError = ""
        feed = emptyList()
        feedCursor = ""
        feedHasMore = false
        try {
            var cursor = ""
            var hasMore = false
            var attempts = 0
            do {
                val previousCursor = cursor
                val page = repository.discoverPage("推荐", cursor)
                PlaybackDiagnostics.record("HOME_PAGE_PARSED page=" + attempts +
                    "; items=" + page.items.size + "; hasMore=" + page.hasMore +
                    "; cursorLength=" + page.cursor.length +
                    "; ids=" + page.items.take(20).joinToString(",") { it.id })
                feed = (feed + page.items).distinctBy { it.hardKey }
                cursor = page.cursor
                hasMore = page.hasMore && cursor.isNotBlank() && cursor != previousCursor
                attempts++
            } while (feed.isEmpty() && hasMore && attempts < 3)
            feedCursor = cursor
            feedHasMore = hasMore
            if (feed.isEmpty()) loadError = "推荐接口已响应，但暂未解析出可展示作品（已检查 " + attempts + " 页）"
            PlaybackDiagnostics.record("HOME_REFRESH_DONE pages=" + attempts + "; cards=" + feed.size +
                "; hasMore=" + feedHasMore + "; error=" + loadError)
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
            PlaybackDiagnostics.record("HOME_LOAD_MORE_PAGE; items=" + page.items.size +
                "; hasMore=" + page.hasMore + "; cursorLength=" + page.cursor.length)
            feed = (feed + page.items).distinctBy { it.hardKey }
            feedCursor = page.cursor
            feedHasMore = page.hasMore && page.cursor.isNotBlank() && page.cursor != previousCursor
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PlaybackDiagnostics.recordThrowable("HOME_LOAD_MORE_FAILED", error)
            loadError = error.message ?: "推荐流加载更多失败"
            feedHasMore = false
        } finally {
            feedLoadingMore = false
        }
    }

    // Clicked cards are pinned into the single feed state machine; no parallel play path.
    fun playWork(card: WorkCard) {
        PlaybackDiagnostics.record("UI_PLAY_WORK; id=" + card.id + "; title=" + card.title +
            "; source=" + card.sourceId + "; episodeCount=" + card.episodeCount)
        loadError = ""
        pinnedWork = card
        pendingPinKey = card.hardKey
        tab = 0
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
    val pagerCards = remember(feed, pinnedWork) {
        val pin = pinnedWork
        if (pin != null) listOf(pin) + feed.filterNot { it.hardKey == pin.hardKey } else feed
    }
    val pagerState = rememberPagerState(pageCount = { pagerCards.size })
    LaunchedEffect(pendingPinKey, pagerCards.firstOrNull()?.hardKey) {
        val pinKey = pendingPinKey
        if (pinKey != null && pagerCards.isNotEmpty() && pagerCards.firstOrNull()?.hardKey == pinKey) {
            pagerState.scrollToPage(0)
            pendingPinKey = null
        }
    }
    val selectedCard = pagerCards.getOrNull(pagerState.currentPage)

    LaunchedEffect(tab, pagerState.currentPage, pagerCards.size, feedHasMore) {
        if (tab == 0 && pagerCards.isNotEmpty() &&
            pagerState.currentPage >= (pagerCards.size - 4).coerceAtLeast(0) &&
            feedHasMore && !feedLoadingMore
        ) {
            loadMoreFeed()
        }
    }

    LaunchedEffect(tab, selectedCard?.hardKey, pendingPinKey) {
        if (tab != 0) {
            engine.pause()
            return@LaunchedEffect
        }
        if (pendingPinKey != null) return@LaunchedEffect
        val card = selectedCard ?: return@LaunchedEffect
        if (playback.workId != card.id || playback.status == "idle") {
            if (playback.workId != card.id) engine.cancelCurrentAndAwait()
            loadError = ""
            try {
                val detail = repository.detail(card)
                currentCoroutineContext().ensureActive()
                if (tab != 0 || pagerCards.getOrNull(pagerState.currentPage)?.hardKey != card.hardKey) return@LaunchedEffect
                activeDetail = detail
                val resume = library.progress(card)
                engine.play(detail, resume?.episodeIndex ?: 0, resume?.positionMs ?: 0L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                loadError = error.message ?: "播放详情读取失败"
            }
        } else if (playback.status == "paused") {
            engine.player.play()
        }
        delay(5_000)
        if (engine.player.isPlaying && engine.state.value.workId == card.id) {
            library.markFeedSeen(card)
        }
    }

    LaunchedEffect(playback.workId, playback.episodeId) {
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
        if (detail != null && playback.episodeId.isNotBlank() && playback.positionMs > 0) {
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

    BackHandler(enabled = showEpisodes || showSpeed || showQuality || showLicense) {
        when {
            showEpisodes -> showEpisodes = false
            showSpeed -> showSpeed = false
            showQuality -> showQuality = false
            showLicense -> showLicense = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
        if (tab == 0) {
            if (selectedCard != null && !playback.isPlaying) {
                AsyncImage(
                    model = selectedCard.coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().alpha(0.44f),
                    contentScale = ContentScale.Crop
                )
            }
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val videoAspect = if (playback.videoWidth > 0 && playback.videoHeight > 0) {
                    playback.videoWidth.toFloat() / playback.videoHeight.toFloat()
                } else 0f
                val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 0f
                val videoModifier = when {
                    videoAspect <= 0f || containerAspect <= 0f -> Modifier.fillMaxSize()
                    videoAspect > containerAspect -> Modifier.fillMaxWidth().aspectRatio(videoAspect)
                    else -> Modifier.fillMaxHeight().aspectRatio(videoAspect)
                }
                AndroidView(
                    factory = { TextureView(it).also(engine::attach) },
                    modifier = videoModifier,
                    onRelease = { engine.detach(it) }
                )
            }
            AndroidView(
                factory = { DanmakuOverlayView(it).apply { setComments(danmakuComments) } },
                update = {
                    it.setComments(danmakuComments)
                    it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
                },
                modifier = Modifier.fillMaxSize()
            )
            if (pagerCards.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("贝小果", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        when {
                            feedLoading -> "正在连接贝小果核心并加载推荐…"
                            loadError.isNotBlank() -> loadError
                            else -> "暂时没有可展示的短剧"
                        }
                    )
                    if (!feedLoading) {
                        Button(onClick = { scope.launch { refreshFeed() } }) { Text("重新加载") }
                    }
                }
            } else {
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { page -> pagerCards[page].hardKey }
                ) { page ->
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color(0x33000000), Color.Transparent, Color(0xCC000000)))
                        )
                    ) {
                        Column(Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 22.dp)) {
                            Text("BEIXIAOGUO", color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelMedium)
                            Text("贝小果", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        Text("上下滑动 · 发现下一部", Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).alpha(0.78f),
                            color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 84.dp)
                ) {
                    Text(selectedCard?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (!selectedCard?.description.isNullOrBlank()) {
                        Text(selectedCard?.description.orEmpty(), color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showEpisodes = true }, enabled = activeDetail?.episodes?.isNotEmpty() == true) { Text("选集", color = Color.White) }
                        TextButton(onClick = {
                            selectedCard?.let { library.toggleFavorite(it); libraryRevision++ }
                        }, enabled = selectedCard != null) {
                            Text(if (selectedCard != null && library.isFavorite(selectedCard)) "已收藏" else "收藏", color = Color.White)
                        }
                        TextButton(onClick = {
                            selectedCard?.let { library.toggleFollowUp(it); libraryRevision++ }
                        }, enabled = selectedCard != null) {
                            Text(if (selectedCard != null && library.isFollowing(selectedCard)) "已追更" else "追更", color = Color.White)
                        }
                        TextButton(onClick = {
                            selectedCard?.let { card ->
                                library.markNotInterested(card)
                                feed = feed.filterNot { it.hardKey == card.hardKey }
                                if (pinnedWork?.hardKey == card.hardKey) pinnedWork = null
                                libraryRevision++
                            }
                        }, enabled = selectedCard != null) {
                            Text("不感兴趣", color = Color.White)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(formatTime(if (playback.durationMs > 0) playback.positionMs else 0L), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        var seekFraction by remember(playback.episodeId) { mutableFloatStateOf(0f) }
                        var dragging by remember(playback.episodeId) { mutableStateOf(false) }
                        Slider(
                            value = if (dragging) seekFraction else if (playback.durationMs > 0) (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f) else 0f,
                            onValueChange = { seekFraction = it; dragging = true },
                            onValueChangeFinished = {
                                engine.seekTo((playback.durationMs * seekFraction).toLong())
                                dragging = false
                            },
                            enabled = playback.durationMs > 0,
                            modifier = Modifier.weight(1f)
                        )
                        Text(formatTime(playback.durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { engine.previousEpisode() }) { Text("上一集") }
                        Button(onClick = { engine.pauseOrResume() }) { Text(if (playback.isPlaying) "暂停" else "播放") }
                        OutlinedButton(onClick = { engine.nextEpisode() }) { Text("下一集") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showQuality = true }, enabled = playback.availableVariants.isNotEmpty()) {
                            Text("清晰度", color = Color.White)
                        }
                        TextButton(onClick = { speedValue = playback.speed; showSpeed = true }) {
                            Text(String.format(Locale.US, "%.1fx", playback.speed), color = Color.White)
                        }
                        TextButton(onClick = { engine.setAutoPlayNext(!playback.autoPlayNext) }) {
                            Text(if (playback.autoPlayNext) "连播✓" else "连播×", color = Color.White)
                        }
                        TextButton(onClick = {
                            danmakuEnabled = !danmakuEnabled
                            library.setBooleanSetting("danmaku_enabled", danmakuEnabled)
                        }) {
                            Text(if (danmakuEnabled) "弹幕✓" else "弹幕×", color = Color.White)
                        }
                    }
                    if (playback.status == "failed" || loadError.isNotBlank()) {
                        Text(playback.message.ifBlank { loadError }, color = Color(0xFFFFB4AB), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { activeDetail?.let { engine.play(it, playback.episodeIndex, playback.positionMs) } }) { Text("重试", color = Color.White) }
                    } else if (playback.status == "loading" || playback.status == "buffering") {
                        Text(playback.message, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(bottom = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
                when (tab) {
                    1 -> RankPage(
                        repository = repository,
                        library = library,
                        libraryRevision = libraryRevision,
                        onPlay = ::playWork,
                        onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ }
                    )
                    2 -> NewReleasesPage(repository, onPlay = ::playWork, onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ })
                    3 -> SavedPage(
                        library, libraryRevision, engine = engine, onPlay = ::playWork, onRefresh = { libraryRevision++ },
                        onLicense = {
                            licenseText = runCatching {
                                context.assets.open("licenses/CORE_THIRD_PARTY_LICENSES_AND_NOTICES.md").bufferedReader().use { it.readText() }
                            }.getOrElse { "第三方许可清单尚未下载。运行 scripts/fetch-core-aar.sh 后重新构建即可查看完整声明。 " + it.message }
                            showLicense = true
                        }
                    )
                    else -> SearchPage(repository, library, onPlay = ::playWork, onFavorite = { card -> library.toggleFavorite(card); libraryRevision++ })
                }
            }
        }

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color(0xDD08090C)).padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MobileTab.entries.forEachIndexed { index, item ->
                TextButton(onClick = { tab = index }) {
                    Text(item.label, color = if (tab == index) Color(0xFFB6D4FF) else Color.White.copy(alpha = 0.72f),
                        fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }

    if (showEpisodes && activeDetail != null) {
        AlertDialog(
            onDismissRequest = { showEpisodes = false },
            title = { Text(activeDetail!!.card.title + " · 选集") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(activeDetail!!.episodes.take(200), key = { it.id }) { episode ->
                        TextButton(
                            onClick = {
                                engine.chooseEpisode(episode.index)
                                showEpisodes = false
                            },
                            enabled = episode.playable || !episode.playabilityKnown,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val suffix = when {
                                episode.playabilityKnown && !episode.playable -> "  · 暂不可播"
                                episode.index == playback.episodeIndex -> "  · 正在播放"
                                else -> ""
                            }
                            Text(episode.title + suffix)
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
                        ) {
                            Text(item.second + if (item.second == playback.variantTitle) "  · 当前" else "")
                        }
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
private fun SearchPage(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var suggestionMessage by remember { mutableStateOf("") }
    var hot by remember { mutableStateOf<List<String>>(emptyList()) }
    var history by remember { mutableStateOf(library.searchHistory()) }
    var results by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var searchCursor by remember { mutableStateOf("") }
    var searchHasMore by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("输入剧名、题材或关键词，搜索结果只显示短剧") }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hotLoading by remember { mutableStateOf(false) }
    var searchGeneration by remember { mutableIntStateOf(0) }

    suspend fun executeSearch(term: String, append: Boolean = false) {
        val q = term.trim()
        if (q.isEmpty()) {
            message = "请先输入剧名或关键词"
            return
        }
        if (append && (loadingMore || !searchHasMore || searchCursor.isBlank())) return

        if (!append) {
            searchGeneration++
            submittedQuery = q
            results = emptyList()
            searchCursor = ""
            searchHasMore = false
            loadingMore = false
            searching = true
            message = "正在搜索短剧…"
        } else {
            loadingMore = true
        }
        val generation = searchGeneration
        val initialCursor = if (append) searchCursor else ""
        try {
            var page = repository.searchPage(q, initialCursor, 30)
            var merged = if (append) results + page.items else page.items
            var cursor = page.cursor
            var hasMore = page.hasMore
            var pageCount = 1
            // Empty pages can occur when an upstream page contains only unrelated tabs.
            // Advance a small bounded number of pages so the first visible result is useful.
            while (!append && merged.isEmpty() && hasMore && cursor.isNotBlank() && pageCount < 3) {
                val next = repository.searchPage(q, cursor, 30)
                if (next.cursor == cursor) {
                    hasMore = false
                    cursor = ""
                    break
                }
                merged = merged + next.items
                cursor = next.cursor
                hasMore = next.hasMore
                pageCount++
            }
            if (generation == searchGeneration) {
                results = merged.distinctBy { it.hardKey }
                searchCursor = cursor
                searchHasMore = hasMore && cursor.isNotBlank()
                message = when {
                    results.isNotEmpty() -> ""
                    searchHasMore -> "这一页没有新增结果，可以继续加载下一页"
                    else -> "没有找到短剧，换个关键词，或点选下方热搜试试"
                }
                history = library.searchHistory()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (generation == searchGeneration) {
                message = "搜索失败：" + (error.message ?: error.javaClass.simpleName)
                history = library.searchHistory()
            }
        } finally {
            if (generation == searchGeneration) {
                searching = false
                loadingMore = false
            }
        }
    }

    fun submitSearch(term: String = query) {
        query = term
        scope.launch { executeSearch(term) }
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
        delay(280)
        try {
            val values = repository.suggestions(prefix)
            if (query.trim() == prefix) suggestions = values
        } catch (error: Throwable) {
            if (query.trim() == prefix) suggestionMessage = "联想暂时不可用，仍可直接搜索"
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("搜索", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("剧名或关键词") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() })
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { submitSearch() }, enabled = query.isNotBlank() && !searching) {
                Text(if (searching) "搜索中…" else "搜索")
            }
        }
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestions.take(5).forEach { item ->
                    TextButton(onClick = { submitSearch(item) }) { Text(item, maxLines = 1) }
                }
            }
        } else if (suggestionMessage.isNotBlank()) {
            Text(suggestionMessage, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }

        if (results.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results, key = { it.hardKey }) { card ->
                    WorkRow(card, onPlay, onFavorite)
                    Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                if (loadingMore) item { Text("正在加载下一页…", modifier = Modifier.padding(12.dp)) }
                if (searchHasMore) item {
                    OutlinedButton(
                        onClick = { scope.launch { executeSearch(submittedQuery, append = true) } },
                        enabled = !loadingMore && !searching,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (loadingMore) "加载中…" else "加载更多结果") }
                }
            }
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
            ) {
                Text(message, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (searchHasMore && submittedQuery.isNotBlank()) {
                    OutlinedButton(
                        onClick = { scope.launch { executeSearch(submittedQuery, append = true) } },
                        enabled = !loadingMore && !searching
                    ) { Text(if (loadingMore) "加载中…" else "继续加载") }
                }
                if (query.isBlank()) {
                    if (history.isNotEmpty()) {
                        Text("最近搜索", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            history.take(6).forEach { item ->
                                TextButton(onClick = { submitSearch(item) }) { Text(item, maxLines = 1) }
                            }
                        }
                    }
                    Text("大家在搜", style = MaterialTheme.typography.titleMedium)
                    when {
                        hot.isNotEmpty() -> hot.take(18).forEach { item ->
                            TextButton(onClick = { submitSearch(item) }) { Text(item) }
                        }
                        hotLoading -> Text("正在加载热搜…")
                        else -> Text("暂时没有热搜词，直接输入剧名也可以搜索")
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
            }
            .onFailure { error = it.message ?: "榜单内容加载失败" }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Text("短剧榜单", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (groups.any { it.isFallback }) {
            Text(
                "Core 榜单分组响应触发了解析上限，当前使用内置常见榜单入口；内容仍由 Core 请求。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (groups.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                items(groups, key = { it.id }) { group ->
                    if (selectedId == group.id) Button(onClick = { selectedId = group.id }) { Text(group.name) }
                    else OutlinedButton(onClick = { selectedId = group.id }) { Text(group.name) }
                }
            }
        }
        if (loading && rows.isEmpty()) Text("正在加载榜单…", Modifier.padding(vertical = 12.dp))
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), modifier = Modifier.padding(vertical = 8.dp))
        if (rows.isEmpty() && !loading && error.isBlank()) {
            Text("暂无榜单内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.card.hardKey }) { item ->
                Column {
                    Text(
                        "NO. " + item.rank + if (item.score.isBlank()) "" else "  ·  " + item.score,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    WorkRow(item.card, onPlay, onFavorite, isFavorite = item.card.hardKey in favoriteKeys)
                    if (item.author.isNotBlank()) Text(item.author, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 94.dp, bottom = 5.dp))
                    Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
            if (hasMore) item {
                OutlinedButton(
                    onClick = {
                        if (loading || selectedId.isBlank()) return@OutlinedButton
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
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) { Text(if (loading) "正在加载…" else "加载更多") }
            }
        }
    }
}

@Composable
private fun NewReleasesPage(
    repository: CoreCatalogRepository,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit
) {
    val scope = rememberCoroutineScope()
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
                    if (reset) entries = page.items else entries = (entries + page.items).distinctBy { it.card.hardKey }
                    if (dates.isEmpty()) dates = page.dates
                    if (selectedDate.isBlank()) selectedDate = page.date
                    cursor = page.cursor
                    hasMore = page.hasMore
                }
                .onFailure { error = it.message ?: "新剧日历加载失败" }
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadPage("", true) }
    Column(Modifier.fillMaxSize()) {
        Text("新剧日历", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (dates.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                items(dates.take(14), key = { it }) { date ->
                    if (date == selectedDate) Button(onClick = { selectedDate = date }) { Text(date) }
                    else OutlinedButton(onClick = { selectedDate = date; cursor = ""; loadPage(date, true) }) { Text(date) }
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB))
        if (entries.isEmpty() && !loading) Text("该日期暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.card.hardKey }) { entry ->
                ReleaseRow(entry, onPlay, onFavorite)
                Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            if (hasMore) item {
                OutlinedButton(
                    onClick = { loadPage(selectedDate, false) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) { Text(if (loading) "正在加载…" else "加载更多") }
            }
        }
    }
}

@Composable
private fun ReleaseRow(entry: ReleaseEntry, onPlay: (WorkCard) -> Unit, onFavorite: (WorkCard) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(model = entry.card.coverUrl, contentDescription = entry.card.title,
            modifier = Modifier.size(width = 82.dp, height = 112.dp), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(entry.card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    entry.online -> entry.note.ifBlank { "已上线" }
                    entry.publishAt.isNotBlank() -> "预计 " + entry.publishAt
                    else -> entry.note.ifBlank { "待上线" }
                },
                color = if (entry.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            if (entry.heat.isNotBlank()) Text("热度 " + entry.heat, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (entry.categories.isNotEmpty()) Text(entry.categories.take(3).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPlay(entry.card) }, enabled = entry.online) { Text(if (entry.online) "播放" else "未上线") }
                TextButton(onClick = { onFavorite(entry.card) }) { Text("收藏") }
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
    Column(Modifier.fillMaxSize()) {
        Text("我的", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("收藏", "追更", "历史", "设置").forEachIndexed { index, label ->
                if (section == index) Button(onClick = { section = index }) { Text(label) }
                else OutlinedButton(onClick = { section = index }) { Text(label) }
            }
        }
        if (section == 3) {
            SettingsPage(engine = engine, library = library, onRefresh = onRefresh, onLicense = onLicense)
        } else if (rows.isEmpty()) {
            Text("这里还没有内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.hardKey }) { card ->
                    WorkRow(card, onPlay, onFavorite = { library.toggleFavorite(card); onRefresh() })
                    Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

@Composable
private fun WorkRow(
    card: WorkCard,
    onPlay: (WorkCard) -> Unit,
    onFavorite: (WorkCard) -> Unit,
    isFavorite: Boolean = false
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(model = card.coverUrl, contentDescription = null, modifier = Modifier.size(width = 82.dp, height = 112.dp),
            contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (card.episodeCount > 0) Text(card.episodeCount.toString() + " 集", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.description.isNotBlank()) Text(card.description, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPlay(card) }) { Text("播放") }
                TextButton(onClick = { onFavorite(card) }) { Text(if (isFavorite) "已收藏" else "收藏") }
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
                    backupStatus = "导入失败，现有数据未更改：" + (it.message ?: it.javaClass.simpleName)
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
