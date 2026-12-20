package com.beixiaoguo.tv

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.beixiaoguo.coreadapter.CoreClientProvider
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.FollowUpNotice
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.LocalLibraryBackupIO
import com.beixiaoguo.domain.RankedWork
import com.beixiaoguo.domain.ReleaseEntry
import com.beixiaoguo.domain.RankGroup
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DanmakuOverlayView
import com.beixiaoguo.player.DecoderCapabilities
import com.beixiaoguo.player.DiagnosticExportMode
import com.beixiaoguo.player.DiagnosticLanDiscovery
import com.beixiaoguo.player.DiagnosticLanSender
import com.beixiaoguo.player.DiagnosticPeer
import com.beixiaoguo.player.DiagnosticSelfCheck
import com.beixiaoguo.player.PlaybackDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackDiagnostics.initialize(applicationContext)
        CoreClientProvider.setDiagnosticSink(PlaybackDiagnostics::record)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { TvRoot(lifecycleOwner = this@TvActivity) } }
    }
}

@Composable
private fun TvRoot(lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    val core = remember { CoreClientProvider.get(context) }
    val library = remember { LocalLibraryStore(context) }
    val repository = remember { CoreCatalogRepository(core, library, PlaybackDiagnostics::record) }
    val engine = remember { CorePlaybackEngine(context, core) }
    val playback by engine.state.collectAsState()
    val scope = rememberCoroutineScope()
    var works by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var rankedRows by remember { mutableStateOf<List<RankedWork>>(emptyList()) }
    var releaseEntries by remember { mutableStateOf<List<ReleaseEntry>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var danmakuComments by remember { mutableStateOf<List<DanmakuComment>>(emptyList()) }
    var danmakuEnabled by rememberSaveable { mutableStateOf(library.booleanSetting("danmaku_enabled", true)) }
    var followUpNotices by remember { mutableStateOf<List<FollowUpNotice>>(emptyList()) }
    var selectedDetail by remember { mutableStateOf<WorkDetail?>(null) }
    val playerFocusRequester = remember { FocusRequester() }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showPlayerControls by remember { mutableStateOf(true) }
    var lastControlsInteractionMs by remember { mutableLongStateOf(0L) }
    var showDecoderDialog by rememberSaveable { mutableStateOf(false) }
    var decoderReportText by remember { mutableStateOf("") }
    var tvDiagBusy by remember { mutableStateOf(false) }
    var tvDiagStatus by remember { mutableStateOf("") }
    var tvDiagPeers by remember { mutableStateOf<List<DiagnosticPeer>>(emptyList()) }
    val tvDiagDiscovery = remember(context) { DiagnosticLanDiscovery(context) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    var showEpisodes by rememberSaveable { mutableStateOf(false) }
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    var showQuality by rememberSaveable { mutableStateOf(false) }
    var speedValue by remember { mutableFloatStateOf(1f) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedSearchQuery by rememberSaveable { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var searchCursor by remember { mutableStateOf("") }
    var searchHasMore by remember { mutableStateOf(false) }
    var searchMessage by remember { mutableStateOf("输入剧名或关键词搜索短剧") }
    var searchLoading by remember { mutableStateOf(false) }
    var searchLoadingMore by remember { mutableStateOf(false) }
    var searchHistory by remember { mutableStateOf(library.searchHistory()) }
    var hotSearchTerms by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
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
                    { "备份已保存。" },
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
                    backupStatus = "合并完成：收藏 +${summary.favoritesAdded}、追更 +${summary.followUpsAdded}、历史 +${summary.historyAdded}、搜索词 +${summary.searchTermsAdded}、进度更新 ${summary.progressUpdated} 条。"
                    revision++
                }.onFailure {
                    backupStatus = "导入失败：" + (it.message ?: it.javaClass.simpleName)
                }
            }
        }
    }

    fun touchControls() {
        showPlayerControls = true
        lastControlsInteractionMs = SystemClock.elapsedRealtime()
    }


    suspend fun executeSearch(term: String, append: Boolean = false) {
        val q = term.trim()
        if (q.isEmpty()) {
            searchMessage = "请先输入剧名或关键词"
            return
        }
        if (append && (searchLoadingMore || !searchHasMore || searchCursor.isBlank())) return
        if (!append) {
            searchGeneration++
            submittedSearchQuery = q
            searchResults = emptyList()
            searchCursor = ""
            searchHasMore = false
            searchLoadingMore = false
            searchLoading = true
            searchMessage = "正在搜索短剧…"
        } else {
            searchLoadingMore = true
        }
        val generation = searchGeneration
        try {
            var page = repository.searchPage(q, if (append) searchCursor else "", 30)
            var merged = if (append) searchResults + page.items else page.items
            var cursor = page.cursor
            var hasMore = page.hasMore
            var pageCount = 1
            while (!append && merged.isEmpty() && hasMore && cursor.isNotBlank() && pageCount < 3) {
                val next = repository.searchPage(q, cursor, 30)
                if (next.cursor == cursor) {
                    cursor = ""
                    hasMore = false
                    break
                }
                merged = merged + next.items
                cursor = next.cursor
                hasMore = next.hasMore
                pageCount++
            }
            if (generation == searchGeneration) {
                searchResults = merged.distinctBy { it.hardKey }
                searchCursor = cursor
                searchHasMore = hasMore && cursor.isNotBlank()
                searchMessage = when {
                    searchResults.isNotEmpty() -> ""
                    searchHasMore -> "这一页没有新增结果，可以继续加载下一页"
                    else -> "没有找到短剧，换个关键词，或试试下面的热搜"
                }
                searchHistory = library.searchHistory()
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            if (generation == searchGeneration) {
                searchMessage = "搜索失败：" + (failure.message ?: failure.javaClass.simpleName)
                searchHistory = library.searchHistory()
            }
        } finally {
            if (generation == searchGeneration) {
                searchLoading = false
                searchLoadingMore = false
            }
        }
    }

    fun submitSearch(term: String = query) {
        query = term
        scope.launch { executeSearch(term) }
    }

    suspend fun refresh() {
        error = ""
        runCatching { repository.discover("推荐") }
            .onSuccess { works = it }
            .onFailure { error = it.message ?: "目录加载失败" }
    }

    fun playWork(card: WorkCard) {
        scope.launch {
            runCatching { repository.detail(card) }
                .onSuccess { detail ->
                    selectedDetail = detail
                    showPlayer = true
                    touchControls()
                    showSearch = false
                    showSaved = false
                    val progress = library.progress(card)
                    val firstPlayable = detail.episodes.indexOfFirst { it.playable || !it.playabilityKnown }
                    val targetEpisode = progress?.episodeIndex?.takeIf { index ->
                        detail.episodes.getOrNull(index)?.let { it.playable || !it.playabilityKnown } == true
                    } ?: firstPlayable
                    if (targetEpisode < 0) {
                        error = "该作品没有可播放分集"
                        return@onSuccess
                    }
                    val duration = detail.episodes.getOrNull(targetEpisode)?.durationMs ?: 0L
                    val rawPosition = progress?.takeIf { it.episodeIndex == targetEpisode }?.positionMs ?: 0L
                    val safePosition = if (rawPosition <= 3_000L ||
                        (duration > 6_000L && rawPosition >= duration - 3_000L)
                    ) 0L else (rawPosition - 3_000L).coerceAtLeast(0L)
                    engine.play(detail, targetEpisode, safePosition)
                }
                .onFailure { error = it.message ?: "作品详情加载失败" }
        }
    }

    LaunchedEffect(showSearch) {
        if (showSearch) {
            searchHistory = library.searchHistory()
            hotSearchTerms = repository.hotSearch()
        }
    }

    LaunchedEffect(showSearch, query) {
        val prefix = query.trim()
        searchSuggestions = emptyList()
        if (!showSearch || prefix.isBlank()) return@LaunchedEffect
        delay(280)
        try {
            val values = repository.suggestions(prefix)
            if (showSearch && query.trim() == prefix) searchSuggestions = values
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // CoreCatalogRepository records the diagnostic; direct search remains usable.
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        followUpNotices = runCatching { repository.scanFollowUps() }.getOrDefault(emptyList())
        runCatching {
            val groups = repository.rankGroups()
            groups.firstOrNull()?.let { repository.rankRows(it.id, 0).items }
        }.onSuccess { rankedRows = it.orEmpty().take(24) }
            .onFailure { PlaybackDiagnostics.record("TV rank preview unavailable: " + it.javaClass.simpleName) }
        runCatching { repository.newReleasePage() }
            .onSuccess { releaseEntries = it.items.filter { item -> item.online }.take(24) }
            .onFailure { PlaybackDiagnostics.record("TV new-release preview unavailable: " + it.javaClass.simpleName) }
    }
    LaunchedEffect(playback.workId, playback.episodeId) {
        danmakuComments = emptyList()
        val detail = selectedDetail ?: return@LaunchedEffect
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
        val detail = selectedDetail
        if (detail != null && playback.episodeId.isNotBlank() && playback.positionMs > 0L)
            library.recordProgress(detail.card, playback.episodeId, playback.episodeIndex, playback.positionMs)
    }
    LaunchedEffect(showPlayer) {
        if (showPlayer) {
            touchControls()
            runCatching { playerFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showPlayer, showPlayerControls, lastControlsInteractionMs, showEpisodes, showQuality, showSpeed, playback.status) {
        val stablePlaybackState = playback.status == "playing" || playback.status == "paused" || playback.status == "ready"
        if (showPlayer && showPlayerControls && !showEpisodes && !showQuality && !showSpeed && stablePlaybackState) {
            delay(5_000)
            showPlayerControls = false
        }
    }

    DisposableEffect(lifecycleOwner, engine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                engine.pause()
                val detail = selectedDetail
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

    BackHandler(enabled = showDecoderDialog || showEpisodes || showSpeed || showQuality || showPlayer || showSearch || showSaved) {
        when {
            showDecoderDialog -> showDecoderDialog = false
            showEpisodes -> showEpisodes = false
            showSpeed -> showSpeed = false
            showQuality -> showQuality = false
            showPlayer && showPlayerControls && playback.status == "playing" -> showPlayerControls = false
            showPlayer -> { showPlayer = false; engine.pause(); revision++ }
            showSearch -> showSearch = false
            showSaved -> showSaved = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF08090C))) {
        if (showPlayer) {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(playerFocusRequester)
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type == KeyEventType.KeyDown) {
                            if (!showPlayerControls) {
                                touchControls()
                                true
                            } else {
                                lastControlsInteractionMs = SystemClock.elapsedRealtime()
                                false
                            }
                        } else false
                    }
                    .focusable()
            ) {
                AndroidView(
                    factory = { ctx -> PlayerView(ctx).apply {
                        player = engine.player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setKeepContentOnPlayerReset(true)
                    } },
                    modifier = Modifier.fillMaxSize(),
                    update = { if (it.player !== engine.player) it.player = engine.player },
                    onRelease = { it.player = null }
                )
                AndroidView(
                    factory = { DanmakuOverlayView(it).apply { setComments(danmakuComments) } },
                    update = {
                        it.setComments(danmakuComments)
                        it.updatePlayback(playback.positionMs, playback.isPlaying, danmakuEnabled, playback.speed)
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (showPlayerControls || playback.status == "failed" ||
                    playback.status == "loading" || playback.status == "buffering"
                ) {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color(0x88000000), Color.Transparent, Color(0xCC000000)))
                        )
                    )
                    Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 42.dp, vertical = 26.dp)) {
                        Text(
                            selectedDetail?.card?.title ?: playback.workTitle,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            playback.episodeTitle.ifBlank { "正在准备播放" } + "  ·  " + playback.status,
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .padding(horizontal = 42.dp, vertical = 26.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(time(playback.positionMs), color = Color.White)
                            var seekFraction by remember(playback.episodeId) { mutableFloatStateOf(0f) }
                            var dragging by remember(playback.episodeId) { mutableStateOf(false) }
                            Slider(
                                value = if (dragging) seekFraction else if (playback.durationMs > 0L)
                                    (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f) else 0f,
                                onValueChange = { fraction ->
                                    seekFraction = fraction
                                    dragging = true
                                    touchControls()
                                },
                                onValueChangeFinished = {
                                    if (playback.durationMs > 0L) engine.seekTo((playback.durationMs * seekFraction).toLong())
                                    dragging = false
                                },
                                enabled = playback.durationMs > 0L,
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                            )
                            Text(time(playback.durationMs), color = Color.White)
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item { OutlinedButton(onClick = { touchControls(); engine.previousEpisode() }) { Text("上一集") } }
                            item { OutlinedButton(onClick = { touchControls(); engine.seekTo((playback.positionMs - 15_000L).coerceAtLeast(0L)) }) { Text("-15s") } }
                            item { Button(onClick = { touchControls(); engine.pauseOrResume() }) { Text(if (playback.isPlaying) "暂停" else "继续播放") } }
                            item { OutlinedButton(onClick = { touchControls(); engine.seekTo((playback.positionMs + 15_000L).coerceAtMost(playback.durationMs.coerceAtLeast(playback.positionMs))) }) { Text("+15s") } }
                            item { OutlinedButton(onClick = { touchControls(); engine.nextEpisode() }) { Text("下一集") } }
                            item {
                                OutlinedButton(
                                    onClick = { touchControls(); showEpisodes = true },
                                    enabled = selectedDetail?.episodes?.isNotEmpty() == true
                                ) { Text("选集") }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { touchControls(); showQuality = true },
                                    enabled = playback.availableVariants.isNotEmpty()
                                ) { Text("清晰度") }
                            }
                            item {
                                OutlinedButton(onClick = { touchControls(); speedValue = playback.speed; showSpeed = true }) {
                                    Text(String.format(Locale.US, "%.1fx", playback.speed))
                                }
                            }
                            item {
                                OutlinedButton(onClick = { touchControls(); engine.setAutoPlayNext(!playback.autoPlayNext) }) {
                                    Text(if (playback.autoPlayNext) "连播：开" else "连播：关")
                                }
                            }
                            item {
                                OutlinedButton(onClick = {
                                    touchControls()
                                    danmakuEnabled = !danmakuEnabled
                                    library.setBooleanSetting("danmaku_enabled", danmakuEnabled)
                                }) {
                                    Text(if (danmakuEnabled) "弹幕：开" else "弹幕：关")
                                }
                            }
                            item {
                                OutlinedButton(onClick = {
                                    selectedDetail?.card?.let { card ->
                                        library.markNotInterested(card)
                                        works = works.filterNot { it.hardKey == card.hardKey }
                                        engine.cancelCurrent()
                                        showPlayer = false
                                        revision++
                                    }
                                }) { Text("不感兴趣") }
                            }
                            item {
                                OutlinedButton(onClick = {
                                    showPlayer = false
                                    engine.pause()
                                    revision++
                                }) { Text("返回首页") }
                            }
                        }
                        if (playback.status == "failed") {
                            Text(playback.message, color = Color(0xFFFFB4AB))
                            TextButton(onClick = {
                                touchControls()
                                selectedDetail?.let { engine.play(it, playback.episodeIndex, playback.positionMs) }
                            }) { Text("重试") }
                        }
                        if (playback.firstFrameMs > 0L) {
                            Text(
                                "首帧 " + playback.firstFrameMs + " ms · " + playback.videoWidth + "×" +
                                    playback.videoHeight + " · " + playback.decoderName,
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        } else if (showSearch) {
            Column(Modifier.fillMaxSize().padding(38.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("搜索短剧", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { showSearch = false }) { Text("返回") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("剧名/关键词") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submitSearch() })
                    )
                    Button(
                        onClick = { submitSearch() },
                        enabled = query.isNotBlank() && !searchLoading,
                        modifier = Modifier.padding(start = 12.dp)
                    ) { Text(if (searchLoading) "搜索中…" else "搜索") }
                }
                if (searchSuggestions.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        items(searchSuggestions.take(8)) { term ->
                            OutlinedButton(onClick = { submitSearch(term) }) { Text(term) }
                        }
                    }
                }
                if (searchMessage.isNotBlank()) Text(searchMessage, color = if (searchMessage.startsWith("搜索失败")) Color(0xFFFFB4AB) else MaterialTheme.colorScheme.onSurfaceVariant)
                if (searchResults.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 20.dp)) {
                        items(searchResults, key = { it.hardKey }) { card -> TvWorkTile(card, onClick = { playWork(card) }) }
                    }
                    if (searchLoadingMore) Text("正在加载下一页…")
                    if (searchHasMore) {
                        OutlinedButton(
                            onClick = { scope.launch { executeSearch(submittedSearchQuery, append = true) } },
                            enabled = !searchLoadingMore && !searchLoading
                        ) { Text(if (searchLoadingMore) "加载中…" else "加载更多结果") }
                    }
                } else {
                    if (searchHasMore) {
                        OutlinedButton(
                            onClick = { scope.launch { executeSearch(submittedSearchQuery, append = true) } },
                            enabled = !searchLoadingMore && !searchLoading
                        ) { Text(if (searchLoadingMore) "加载中…" else "继续加载") }
                    }
                    if (searchHistory.isNotEmpty()) {
                        Text("最近搜索", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(searchHistory.take(12)) { term ->
                                OutlinedButton(onClick = { submitSearch(term) }) { Text(term) }
                            }
                        }
                    }
                    if (hotSearchTerms.isNotEmpty()) {
                        Text("大家在搜", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(hotSearchTerms.take(18)) { term ->
                                OutlinedButton(onClick = { submitSearch(term) }) { Text(term) }
                            }
                        }
                    }
                }
            }
        } else if (showSaved) {
            val savedRows = remember(revision) {
                (library.favorites() + library.followUps() + library.history()).distinctBy { it.hardKey }
            }
            Column(Modifier.fillMaxSize().padding(38.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("收藏 / 追更 / 继续观看", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { showSaved = false }) { Text("返回") }
                }
                Text("本地数据备份", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = { backupExportLauncher.launch("beixiaoguo-library-${System.currentTimeMillis()}.json") }
                    ) { Text(if (backupBusy) "处理中…" else "导出备份") }
                    OutlinedButton(
                        enabled = !backupBusy,
                        onClick = { backupImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                    ) { Text("导入备份") }
                }
                if (backupStatus.isNotBlank()) {
                    Text(backupStatus, color = if (backupStatus.startsWith("备份失败") || backupStatus.startsWith("导入失败")) Color(0xFFFFB4AB) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 20.dp)) {
                    items(savedRows, key = { it.hardKey }) { card ->
                        TvWorkTile(card, onClick = { playWork(card) })
                    }
                }
                if (library.favorites().isEmpty() && library.followUps().isEmpty() && library.history().isEmpty())
                    Text("还没有收藏或观看记录", modifier = Modifier.padding(top = 18.dp))
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 38.dp, end = 38.dp, top = 28.dp, bottom = 36.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("贝小果 TV", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        Text("手机与电视使用同一 Rust Core；电视界面为遥控器独立设计。",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { showSearch = true }) { Text("搜索") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { showSaved = true; revision++ }) { Text("我的片单") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { scope.launch { refresh() } }) { Text("刷新") }
                }
                Spacer(Modifier.height(24.dp))
                val history = library.history()
                if (history.isNotEmpty()) {
                    Text("继续观看", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp, bottom = 20.dp)) {
                        items(history.take(12), key = { it.hardKey }) { card -> TvWorkTile(card, onClick = { playWork(card) }) }
                    }
                }
                Text("为你精选", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), modifier = Modifier.padding(vertical = 12.dp))
                if (works.isEmpty()) {
                    Text("暂时没有可显示的内容", modifier = Modifier.padding(vertical = 16.dp))
                    Button(onClick = { scope.launch { refresh() } }) { Text("重新加载") }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp)) {
                        items(works, key = { it.hardKey }) { card -> TvWorkTile(card, onClick = { playWork(card) }) }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("短剧榜单", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (rankedRows.isEmpty()) {
                    Text("榜单暂不可用", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp)) {
                        items(rankedRows, key = { it.card.hardKey }) { ranked ->
                            Column(horizontalAlignment = Alignment.Start) {
                                Text("NO. " + ranked.rank, color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                TvWorkTile(ranked.card, onClick = { playWork(ranked.card) })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("新剧日历", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (releaseEntries.isEmpty()) {
                    Text("暂无已上线新剧", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp)) {
                        items(releaseEntries, key = { it.card.hardKey }) { entry ->
                            TvWorkTile(entry.card, onClick = { playWork(entry.card) })
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("追更中", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 10.dp)) {
                    items(library.followUps(), key = { it.hardKey }) { card -> TvWorkTile(card, onClick = { playWork(card) }) }
                }
                Spacer(Modifier.height(16.dp))
                Text("遥控器：方向键移动焦点，确定选择，返回退出播放。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = {
                        PlaybackDiagnostics.record("TV user opened decoder report")
                        decoderReportText = PlaybackDiagnostics.buildReport(context, DiagnosticExportMode.COMPACT, engine.diagnosticsSnapshot())
                        showDecoderDialog = true
                    },
                    modifier = Modifier.padding(top = 8.dp)
                ) { Text("TV 诊断中心（体检 / 发送到手机）") }
            }
        }
    }

    DisposableEffect(showDecoderDialog) {
        if (showDecoderDialog) tvDiagDiscovery.start { tvDiagPeers = it } else tvDiagDiscovery.stop()
        onDispose { tvDiagDiscovery.stop() }
    }

    if (showDecoderDialog) {
        AlertDialog(
            onDismissRequest = { showDecoderDialog = false },
            title = { Text("TV 诊断中心（精简模式）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !tvDiagBusy, onClick = {
                            tvDiagBusy = true
                            tvDiagStatus = "正在执行 6 项只读体检…"
                            scope.launch {
                                val result = runCatching {
                                    DiagnosticSelfCheck.run(context, core, repository) { tvDiagStatus = it }
                                }
                                tvDiagBusy = false
                                tvDiagStatus = result.fold(
                                    { "体检完成：" + it.summary },
                                    { "体检异常：" + it.javaClass.simpleName + ": " + it.message.orEmpty().take(100) },
                                )
                                decoderReportText = PlaybackDiagnostics.buildReport(
                                    context, DiagnosticExportMode.COMPACT, engine.diagnosticsSnapshot()
                                )
                            }
                        }) { Text(if (tvDiagBusy) "体检中…" else "一键全面体检") }
                    }
                    tvDiagPeers.forEach { peer ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(peer.label, style = MaterialTheme.typography.bodySmall)
                                Text(peer.host + ":" + peer.port, style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(enabled = !tvDiagBusy, onClick = {
                                tvDiagBusy = true
                                val report = PlaybackDiagnostics.buildReport(
                                    context, DiagnosticExportMode.COMPACT, engine.diagnosticsSnapshot()
                                )
                                scope.launch {
                                    val result = runCatching {
                                        DiagnosticLanSender.send(peer, "贝小果 TV", BuildConfig.VERSION_NAME, report)
                                    }
                                    tvDiagBusy = false
                                    tvDiagStatus = result.fold(
                                        { if (it.first) "已发送到 " + peer.label + "：" + it.second else "接收端拒绝：" + it.second },
                                        { "发送失败：" + it.javaClass.simpleName + ": " + it.message.orEmpty().take(100) },
                                    )
                                }
                            }) { Text("发送到手机") }
                        }
                    }
                    if (tvDiagPeers.isEmpty()) {
                        Text("打开手机「我的 → 接收诊断」，同一局域网设备会出现在这里。", style = MaterialTheme.typography.bodySmall)
                    }
                    if (tvDiagStatus.isNotBlank()) {
                        Text(tvDiagStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        decoderReportText,
                        Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showDecoderDialog = false }) { Text("关闭") } }
        )
    }

    if (showEpisodes && selectedDetail != null) {
        AlertDialog(
            onDismissRequest = { showEpisodes = false },
            title = { Text(selectedDetail!!.card.title + " · 选集") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(selectedDetail!!.episodes.take(200), key = { it.id }) { episode ->
                        TextButton(
                            onClick = { engine.chooseEpisode(episode.index); showEpisodes = false },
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

    if (followUpNotices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { followUpNotices = emptyList() },
            title = { Text("追更有新进展") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    followUpNotices.take(5).forEach { notice ->
                        Text(notice.card.title + "：更新至 " + notice.currentEpisodeCount +
                            " 集（此前 " + notice.previousEpisodeCount + " 集）")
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

    if (showSpeed) {
        AlertDialog(
            onDismissRequest = { showSpeed = false },
            title = { Text("播放速度 " + String.format(Locale.US, "%.1fx", speedValue)) },
            text = {
                Column {
                    Slider(value = speedValue, onValueChange = { speedValue = (it * 10).roundToInt() / 10f },
                        valueRange = 0.5f..5f, steps = 44)
                    Text("0.5× 至 5.0×，每档 0.1×")
                }
            },
            confirmButton = { Button(onClick = { engine.setSpeed(speedValue); showSpeed = false }) { Text("应用") } },
            dismissButton = { TextButton(onClick = { showSpeed = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun TvWorkTile(card: WorkCard, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.width(192.dp).height(292.dp)
            .onFocusChanged { focused = it.hasFocus }
            .clickable(onClick = onClick)
            .then(if (focused) Modifier.border(3.dp, Color(0xFFB6D4FF), RoundedCornerShape(14.dp)) else Modifier),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF17191F)),
        elevation = CardDefaults.cardElevation(defaultElevation = if (focused) 10.dp else 3.dp)
    ) {
        Column {
            AsyncImage(model = card.coverUrl, contentDescription = card.title,
                modifier = Modifier.fillMaxWidth().height(214.dp), contentScale = ContentScale.Crop)
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(card.title, maxLines = 2, fontWeight = FontWeight.SemiBold)
                Text(if (card.episodeCount > 0) card.episodeCount.toString() + " 集" else "短剧",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun time(value: Long): String {
    val seconds = value.coerceAtLeast(0L) / 1000L
    return "%02d:%02d".format(seconds / 60, seconds % 60)
}
