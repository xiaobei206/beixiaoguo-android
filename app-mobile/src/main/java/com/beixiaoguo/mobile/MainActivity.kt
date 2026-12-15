package com.beixiaoguo.mobile

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import com.beixiaoguo.coreadapter.CoreClientProvider
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.FollowUpNotice
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.mobile.AppUpdater
import com.beixiaoguo.mobile.ui.AboutDialog
import com.beixiaoguo.mobile.ui.AppRoute
import com.beixiaoguo.mobile.ui.AppRouter
import com.beixiaoguo.mobile.ui.AppTab
import com.beixiaoguo.mobile.ui.BeixiaoguoTheme
import com.beixiaoguo.mobile.ui.FeedScreen
import com.beixiaoguo.mobile.ui.CastHandoffDialog
import com.beixiaoguo.mobile.ui.DiagnosticsInboxDialog
import com.beixiaoguo.mobile.ui.PlaybackLabDialog
import com.beixiaoguo.mobile.ui.PlayerToolAction
import com.beixiaoguo.mobile.ui.SearchInPlayerDialog
import com.beixiaoguo.mobile.cast.PhoneHandoffReceiver
import com.beixiaoguo.mobile.cast.PhoneDiagnosticReceiver
import com.beixiaoguo.mobile.ui.MineScreen
import com.beixiaoguo.mobile.ui.NewReleasesScreen
import com.beixiaoguo.mobile.ui.PlayerScreen
import com.beixiaoguo.mobile.ui.RankScreen
import com.beixiaoguo.mobile.ui.SearchScreen
import com.beixiaoguo.mobile.ui.SeriesScreen
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.PlaybackLabStore
import com.beixiaoguo.player.SleepTimer
import com.beixiaoguo.mobile.LivePlaybackStatsPanel
import com.beixiaoguo.player.PlaybackDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        PlaybackDiagnostics.initialize(applicationContext)
        CoreClientProvider.setDiagnosticSink(PlaybackDiagnostics::record)
        val coreBuildProvenance = runCatching {
            assets.open("CORE_BUILD_PROVENANCE.txt").bufferedReader().use { it.readText().trimEnd() }
        }.getOrElse { "CORE_BUILD_PROVENANCE_MISSING; ${it.javaClass.simpleName}: ${it.message ?: ""}" }
        PlaybackDiagnostics.record("CORE_BUILD_PROVENANCE_BEGIN\n$coreBuildProvenance\nCORE_BUILD_PROVENANCE_END")
        setContent {
            BeixiaoguoTheme {
                MobileAppRoot(lifecycleOwner = this@MainActivity)
            }
        }
    }
}

@Composable
private fun MobileAppRoot(lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    val client = remember { CoreClientProvider.get(context) }
    val library = remember { LocalLibraryStore(context) }
    val repository = remember { CoreCatalogRepository(client, library, PlaybackDiagnostics::record) }
    val engine = remember(repository) {
        CorePlaybackEngine(context, client, resolveNextSeason = { current ->
            val seasons = repository.seriesSeasons(current.card)
            val currentIndex = seasons.indexOfFirst { it.id == current.card.id }
            if (currentIndex < 0 || currentIndex + 1 >= seasons.size) {
                null
            } else {
                var nextDetail: WorkDetail? = null
                for (season in seasons.drop(currentIndex + 1)) {
                    val candidate = try {
                        repository.detail(season)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        null
                    }
                    if (candidate != null && candidate.episodes.any { it.playable }) {
                        nextDetail = candidate
                        break
                    }
                }
                nextDetail
            }
        })
    }
    val playback by engine.state.collectAsState()
    val router = remember { AppRouter() }
    val scope = rememberCoroutineScope()

    // Feed state (Hongguo-style vertical stream). Keep the last successful batch locally,
    // so a temporarily slow Core/network startup does not leave Home as a blank spinner.
    var feedChannel by rememberSaveable { mutableStateOf("推荐") }
    val feedCachePrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("home_feed_cache_v1", Context.MODE_PRIVATE)
    }
    var feed by remember(feedCachePrefs, feedChannel) {
        mutableStateOf<List<WorkCard>>(
            runCatching {
                if (feedCachePrefs.getString("channel", "") != feedChannel) {
                    emptyList()
                } else {
                    val saved = JSONArray(feedCachePrefs.getString("cards", "[]").orEmpty())
                    (0 until saved.length()).mapNotNull { index ->
                        saved.optJSONObject(index)?.let { WorkCard.fromStoredJson(it) }
                    }
                }
            }.getOrDefault(emptyList())
        )
    }
    var feedLoading by remember { mutableStateOf(true) }
    var feedCursor by remember { mutableStateOf("") }
    var feedHasMore by remember { mutableStateOf(false) }
    var feedLoadingMore by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf("") }
    var feedRefreshEpoch by rememberSaveable { mutableIntStateOf(0) }
    var feedRetryEpoch by remember { mutableIntStateOf(0) }
    val feedHistoryPrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("home_feed_randomizer", Context.MODE_PRIVATE)
    }
    var recentFeedKeys by remember(feedHistoryPrefs) {
        mutableStateOf(
            feedHistoryPrefs.getString("recent_feed_keys", "").orEmpty()
                .lineSequence().filter { it.isNotBlank() }.take(100).toList()
        )
    }

    fun persistFeedSnapshot(cards: List<WorkCard>) {
        val encoded = JSONArray()
        cards.take(80).forEach { card -> encoded.put(JSONObject(card.storedJson())) }
        feedCachePrefs.edit()
            .putString("channel", feedChannel)
            .putString("cards", encoded.toString())
            .apply()
    }
    var preloadedFeedDetails by remember { mutableStateOf<Map<String, WorkDetail>>(emptyMap()) }
    val feedPrefetchJobs = remember { linkedMapOf<String, Job>() }
    val feedPrefetchSemaphore = remember { Semaphore(1) }

    // Formal full-screen player state (Kaixinguo-style overlay).
    var formalPlayerDetail by remember { mutableStateOf<WorkDetail?>(null) }
    var playerPresented by remember { mutableStateOf(false) }
    val playerVisibility = remember { MutableTransitionState(false) }
    LaunchedEffect(playerPresented, formalPlayerDetail != null) {
        playerVisibility.targetState = playerPresented && formalPlayerDetail != null
    }

    // Shared active detail (for danmaku & progress tracking).
    var activeDetail by remember { mutableStateOf<WorkDetail?>(null) }
    engine.onAutoSeasonChanged = { nextSeason ->
        if (playerPresented) formalPlayerDetail = nextSeason
        activeDetail = nextSeason
    }
    var danmakuComments by remember { mutableStateOf<List<DanmakuComment>>(emptyList()) }
    var danmakuEnabled by rememberSaveable { mutableStateOf(library.booleanSetting("danmaku_enabled", true)) }
    var followUpNotices by remember { mutableStateOf<List<FollowUpNotice>>(emptyList()) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var showCastDialog by rememberSaveable { mutableStateOf(false) }
    var showPlaybackLab by rememberSaveable { mutableStateOf(false) }
    var showPlayerSearch by rememberSaveable { mutableStateOf(false) }
    var showUpdateResult by rememberSaveable { mutableStateOf(false) }
    var updateBusy by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("") }
    var updateUrl by remember { mutableStateOf("https://github.com/xiaobei206/beixiaoguo-android/releases/latest") }
    var showResetResult by rememberSaveable { mutableStateOf(false) }
    var resetMessage by remember { mutableStateOf("") }
    var showDiagnosticsInbox by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showSleepTimer by rememberSaveable { mutableStateOf(false) }
    var handoffNotice by remember { mutableStateOf("") }
    val handoffPrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("phone_handoff_receiver", Context.MODE_PRIVATE)
    }
    var receivingHandoff by remember { mutableStateOf(handoffPrefs.getBoolean("enabled", false)) }
    val diagnosticPrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("phone_diagnostic_receiver", Context.MODE_PRIVATE)
    }
    var receivingDiagnostics by remember { mutableStateOf(diagnosticPrefs.getBoolean("enabled", false)) }
    val playbackLabStore = remember { PlaybackLabStore(context) }
    val playbackLabState by playbackLabStore.state.collectAsState()

    LaunchedEffect(playbackLabState.activeConfig) {
        engine.configurePlaybackLab(playbackLabState.activeConfig)
    }

    DisposableEffect(context.applicationContext, playbackLabStore) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun updateNetworkMode(network: Network?) {
            val capabilities = if (network == null) null else connectivity.getNetworkCapabilities(network)
            playbackLabStore.setNetworkMode(capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = updateNetworkMode(network)
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                playbackLabStore.setNetworkMode(networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            }
            override fun onLost(network: Network) = updateNetworkMode(connectivity.activeNetwork)
        }
        updateNetworkMode(connectivity.activeNetwork)
        val registered = runCatching {
            connectivity.registerDefaultNetworkCallback(callback)
            true
        }.getOrElse {
            PlaybackDiagnostics.record("PLAYBACK_LAB_NETWORK_CALLBACK_FAILED; " + (it.message ?: it.javaClass.simpleName))
            false
        }
        onDispose { if (registered) runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }

    fun recordFeedSeen(cards: List<WorkCard>) {
        if (cards.isEmpty()) return
        val next = (cards.asReversed().map { it.hardKey } + recentFeedKeys).distinct().take(100)
        if (next == recentFeedKeys) return
        recentFeedKeys = next
        feedHistoryPrefs.edit().putString("recent_feed_keys", next.joinToString("\n")).apply()
    }

    suspend fun refreshFeed(channel: String = feedChannel) {
        feedLoading = true
        feedError = ""
        feedCursor = ""
        feedHasMore = false
        try {
            val collected = linkedMapOf<String, WorkCard>()
            var cursor = ""
            var hasMore = false
            var attempts = 0
            var freshCount = 0
            var publishedFirstPage = false
            val targetFreshCount = maxOf(12, playbackLabState.activeConfig.homeFeedBufferCount * 2 + 4)
            do {
                val previousCursor = cursor
                val page = repository.discoverPage(channel, cursor)
                val newItems = page.items.filter { card ->
                    if (collected.containsKey(card.hardKey)) {
                        false
                    } else {
                        collected[card.hardKey] = card
                        true
                    }
                }

                // Show the first successful page immediately. If a later page request
                // fails, already-loaded cards remain visible rather than becoming a blank feed.
                if (!publishedFirstPage && collected.isNotEmpty()) {
                    feed = HomeFeedOrdering.shuffle(collected.values.toList(), recentFeedKeys.toSet())
                    persistFeedSnapshot(feed)
                    publishedFirstPage = true
                } else if (publishedFirstPage && newItems.isNotEmpty()) {
                    val displayedKeys = feed.map { it.hardKey }.toSet()
                    val append = newItems.filterNot { it.hardKey in displayedKeys }
                    if (append.isNotEmpty()) {
                        feed = feed + HomeFeedOrdering.shuffle(
                            append,
                            recentFeedKeys.toSet() + displayedKeys,
                        )
                        persistFeedSnapshot(feed)
                    }
                }

                cursor = page.cursor
                hasMore = page.hasMore && cursor.isNotBlank() && cursor != previousCursor
                feedCursor = cursor
                feedHasMore = hasMore
                attempts++
                freshCount = collected.keys.count { it !in recentFeedKeys }
            } while (hasMore && attempts < 4 && freshCount < targetFreshCount)

            if (feed.isEmpty()) feedError = "推荐接口暂未返回可展示作品"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            if (feed.isEmpty()) {
                feedError = error.message ?: "推荐目录请求失败"
            } else {
                PlaybackDiagnostics.recordThrowable(
                    "HOME_REFRESH_PARTIAL_FAILED channel=" + channel + "; visibleCards=" + feed.size,
                    error,
                )
            }
        } finally {
            feedLoading = false
        }
    }

    suspend fun loadMoreFeed() {
        if (feedLoading || feedLoadingMore || !feedHasMore || feedCursor.isBlank()) return
        val prev = feedCursor
        feedLoadingMore = true
        try {
            val page = repository.discoverPage(feedChannel, prev)
            val currentKeys = feed.map { it.hardKey }.toSet()
            val nextCards = HomeFeedOrdering.shuffle(
                page.items.filterNot { it.hardKey in currentKeys },
                recentFeedKeys.toSet() + currentKeys,
            )
            feed = (feed + nextCards).distinctBy { it.hardKey }
            persistFeedSnapshot(feed)
            feedCursor = page.cursor
            feedHasMore = page.hasMore && page.cursor.isNotBlank() && page.cursor != prev
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            // A transient page failure must not permanently disable infinite scrolling.
            PlaybackDiagnostics.recordThrowable("HOME_LOAD_MORE_FAILED cursor=" + prev, error)
        } finally {
            feedLoadingMore = false
        }
    }

    fun launchFormalPlayer(detail: WorkDetail, episodeIndex: Int, positionMs: Long) {
        formalPlayerDetail = detail
        activeDetail = detail
        playerPresented = true
        if (playback.workId != detail.card.id || playback.episodeIndex != episodeIndex || playback.status == "idle" || playback.status == "failed") {
            engine.play(detail, episodeIndex, positionMs)
        } else if (playback.status == "paused") {
            engine.player.play()
        }
    }

    fun launchFormalPlayerForCard(card: WorkCard) {
        scope.launch {
            runCatching { preloadedFeedDetails[card.hardKey] ?: repository.detail(card) }
                .onSuccess { detail ->
                    val resume = library.progress(card)
                    launchFormalPlayer(detail, resume?.episodeIndex ?: 0, ((resume?.positionMs ?: 0L) - 3_000L).coerceAtLeast(0L))
                }
                .onFailure { feedError = it.message ?: "详情加载失败" }
        }
    }

    fun checkForUpdates() {
        updateBusy = true
        updateMessage = "正在检查 GitHub Release…"
        updateUrl = "https://github.com/xiaobei206/beixiaoguo-android/releases/latest"
        showUpdateResult = true
        scope.launch {
            try {
                val release = AppUpdater.checkLatest(context)
                updateUrl = release.pageUrl
                val unsigned = release.assets.any { it.contains("unsigned", ignoreCase = true) }
                updateMessage = buildString {
                    append(if (release.isNewer) "发现新版本：" else "当前安装版本未低于最新 Release。")
                    append(release.versionName)
                    if (release.publishedAt.isNotBlank()) append("\n发布时间：").append(release.publishedAt)
                    append("\n标签：").append(release.tagName)
                    if (release.notes.isNotBlank()) append("\n\n更新说明：\n").append(release.notes)
                    if (unsigned) append("\n\n注意：Release 包是 unsigned APK，不能保证覆盖安装；覆盖安装需要相同签名证书。")
                }
            } catch (error: Throwable) {
                updateMessage = "检查更新失败：" + (error.message ?: error.javaClass.simpleName)
            } finally {
                updateBusy = false
            }
        }
    }

    fun resetAnonymousDevice() {
        val detail = activeDetail
        val episodeIndex = playback.episodeIndex
        val positionMs = playback.positionMs
        resetMessage = "正在更换匿名设备身份…"
        showResetResult = true
        scope.launch {
            engine.cancelCurrentAndAwait()
            val result = withContext(Dispatchers.IO) { CoreClientProvider.resetAnonymousDevice(context) }
            if (result.isSuccess) {
                repository.invalidateDeviceReadiness()
                if (detail != null) engine.play(detail, episodeIndex, positionMs)
                resetMessage = "匿名设备已更换并重新激活。本机收藏、追更、历史和播放进度均保留。"
            } else {
                resetMessage = "更换失败：" + (result.exceptionOrNull()?.message ?: "Rust Core 未能完成设备重置")
            }
        }
    }

    // Receiver is opt-in and foreground-only. Create a fresh instance after every stop,
    // because PhoneHandoffReceiver shuts down its executor when stopped.
    DisposableEffect(lifecycleOwner, receivingHandoff) {
        var receiver: PhoneHandoffReceiver? = null
        fun startReceiver() {
            if (!receivingHandoff || receiver != null) return
            val created = PhoneHandoffReceiver(context)
            receiver = created
            created.start(
                onPlay = { request ->
                    scope.launch {
                        try {
                            val payload = request.payload
                            val fallback = activeDetail?.card?.takeIf { it.id == payload.seriesId }
                            val detail = repository.detail(payload.seriesId, fallback)
                            if (detail.episodes.isEmpty()) error("接力目标没有可播放剧集")
                            val episodeIndex = (payload.episode - 1).coerceIn(0, detail.episodes.lastIndex)
                            activeDetail = detail
                            formalPlayerDetail = detail
                            playerPresented = true
                            engine.play(detail, episodeIndex, payload.positionMs.coerceAtLeast(0L))
                            Toast.makeText(
                                context,
                                "已接收接力：" + detail.card.title + " · 第 " + (episodeIndex + 1) + " 集",
                                Toast.LENGTH_LONG,
                            ).show()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            handoffNotice = "接力接收失败：" + (error.message ?: error.javaClass.simpleName)
                        }
                    }
                },
                onFailure = { message -> handoffNotice = "接力接收端异常：" + message },
            )
        }
        fun stopReceiver() {
            receiver?.stop()
            receiver = null
        }
        if (receivingHandoff && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            startReceiver()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startReceiver()
                Lifecycle.Event.ON_STOP -> stopReceiver()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopReceiver()
        }
    }

    // Diagnostics receive is opt-in and advertised only while the application is foregrounded.
    DisposableEffect(lifecycleOwner, receivingDiagnostics) {
        var receiver: PhoneDiagnosticReceiver? = null
        fun startReceiver() {
            if (!receivingDiagnostics || receiver != null) return
            val created = PhoneDiagnosticReceiver(context)
            receiver = created
            created.start { report ->
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "已收到诊断信息：" + report.sourceName, Toast.LENGTH_LONG).show()
                }
            }
        }
        fun stopReceiver() {
            receiver?.stop()
            receiver = null
        }
        if (receivingDiagnostics && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            startReceiver()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> startReceiver()
                Lifecycle.Event.ON_STOP -> stopReceiver()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopReceiver()
        }
    }

    LaunchedEffect(Unit) {
        // Let the first recommendation page and its first video frame win cold-start resources.
        delay(6_000L)
        // Never let optional followed-series scans compete with a still-loading first feed page.
        while (feedLoading) delay(500L)
        followUpNotices = runCatching { repository.scanFollowUps() }.getOrDefault(emptyList())
    }

    val pagerState = rememberPagerState(pageCount = { feed.size })
    val feedVisible = !playerPresented && !playerVisibility.currentState && router.tab == AppTab.FEED && router.top == null
    val selectedFeedCard = feed.getOrNull(pagerState.settledPage)
    val homeFeedBufferCount = playbackLabState.activeConfig.homeFeedBufferCount

    LaunchedEffect(feedChannel, feedRefreshEpoch) {
        runCatching { pagerState.scrollToPage(0) }
        refreshFeed(feedChannel)
    }

    var lastFeedChannel by remember { mutableStateOf(feedChannel) }
    LaunchedEffect(feedChannel) {
        if (lastFeedChannel != feedChannel) {
            preloadedFeedDetails = emptyMap()
            feedPrefetchJobs.values.forEach { it.cancel() }
            feedPrefetchJobs.clear()
            feed = emptyList()
            engine.pause()
        }
        lastFeedChannel = feedChannel
    }

    // Load before the end of the visible batch, but never race the initial refresh cursor.
    LaunchedEffect(feedVisible, feedLoading, pagerState.settledPage, feed.size, feedHasMore, homeFeedBufferCount) {
        val threshold = (feed.size - maxOf(3, homeFeedBufferCount + 2)).coerceAtLeast(0)
        if (feedVisible && !feedLoading && feed.isNotEmpty() && pagerState.settledPage >= threshold &&
            feedHasMore && !feedLoadingMore) {
            loadMoreFeed()
        }
    }

    // Never let feed lookahead resolve streams before the selected card has rendered its first frame.
    // Detail requests are serialized; only the two nearest upcoming cards get stream pre-resolution.
    LaunchedEffect(
        feedVisible, feedLoading, feedChannel, pagerState.settledPage, feed.size, homeFeedBufferCount,
        playback.workId, playback.firstFrameMs, playback.status,
    ) {
        val currentIndex = pagerState.settledPage.coerceAtLeast(0)
        val lookahead = homeFeedBufferCount.coerceIn(0, 8)
        val currentCard = feed.getOrNull(currentIndex)
        val currentPlaybackReady = !feedLoading && currentCard != null && playback.workId == currentCard.id &&
            playback.firstFrameMs > 0L && playback.status != "failed"
        val keepKeys = (listOfNotNull(currentCard?.hardKey) +
            feed.drop(currentIndex + 1).take(lookahead).map { it.hardKey }).toSet()
        feedPrefetchJobs.entries.toList().filter { it.key !in keepKeys }.forEach { (key, job) ->
            job.cancel()
            feedPrefetchJobs.remove(key)
        }
        if (!feedVisible || lookahead <= 0 || !currentPlaybackReady) {
            feedPrefetchJobs.values.forEach { it.cancel() }
            feedPrefetchJobs.clear()
            return@LaunchedEffect
        }

        // Wait for a stable visible frame before issuing optional lookahead traffic.
        delay(800L)
        if (!feedVisible || feedLoading || feed.getOrNull(pagerState.settledPage)?.hardKey != currentCard?.hardKey ||
            playback.workId != currentCard?.id || playback.firstFrameMs <= 0L || playback.status == "failed") {
            return@LaunchedEffect
        }
        val upcoming = feed.drop(currentIndex + 1).take(lookahead)
        upcoming.forEachIndexed { offset, card ->
            if (preloadedFeedDetails.containsKey(card.hardKey) || feedPrefetchJobs.containsKey(card.hardKey)) return@forEachIndexed
            val shouldPrewarmStream = offset < 2
            val job = scope.launch {
                try {
                    feedPrefetchSemaphore.withPermit {
                        val detail = preloadedFeedDetails[card.hardKey] ?: repository.detail(card)
                        preloadedFeedDetails = (preloadedFeedDetails + (card.hardKey to detail))
                            .entries.toList().takeLast(32).associate { entry -> entry.toPair() }
                        if (shouldPrewarmStream) {
                            val firstEpisode = detail.episodes.indexOfFirst { it.playable }.let { if (it >= 0) it else 0 }
                            engine.prewarmFeedEpisode(detail, firstEpisode)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    PlaybackDiagnostics.recordThrowable("HOME_FEED_PREWARM_FAILED workId=" + card.id, error)
                } finally {
                    val thisJob = coroutineContext[Job]
                    if (feedPrefetchJobs[card.hardKey] === thisJob) feedPrefetchJobs.remove(card.hardKey)
                }
            }
            feedPrefetchJobs[card.hardKey] = job
        }
    }

    // Start the next card only after the swipe settles. This keeps the outgoing video's
    // surface attached to the moving page and avoids firing duplicate loads during a drag.
    LaunchedEffect(feedVisible, selectedFeedCard?.hardKey, feedRetryEpoch) {
        if (playerPresented) return@LaunchedEffect
        if (!feedVisible) {
            engine.pause()
            return@LaunchedEffect
        }
        val card = selectedFeedCard ?: run {
            engine.pause()
            return@LaunchedEffect
        }
        recordFeedSeen(listOf(card))
        if (playback.workId != card.id || playback.status == "idle" || playback.status == "failed") {
            // A cold-start player has no previous work to cancel. Avoid a needless Core cancel round-trip.
            if (playback.workId.isNotBlank() && playback.workId != card.id) engine.cancelCurrentAndAwait()
            try {
                val detail = preloadedFeedDetails[card.hardKey] ?: repository.detail(card)
                currentCoroutineContext().ensureActive()
                if (!feedVisible || feed.getOrNull(pagerState.settledPage)?.hardKey != card.hardKey) return@LaunchedEffect
                activeDetail = detail
                val resume = library.progress(card)
                engine.play(detail, resume?.episodeIndex ?: 0, resume?.positionMs ?: 0L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                feedError = error.message ?: "播放详情读取失败"
            }
        } else if (playback.status == "paused") {
            engine.player.play()
        }
        delay(5_000)
        if (engine.player.isPlaying && engine.state.value.workId == card.id) {
            library.markFeedSeen(card)
        }
    }

    fun selectFeedChannel(channel: String) {
        if (channel != feedChannel) feedChannel = channel
    }

    fun refreshFreshBatch() {
        recordFeedSeen(feed)
        feedRefreshEpoch += 1
    }

    // Paginated danmaku loader for the currently playing episode.
    LaunchedEffect(playback.workId, playback.episodeId) {
        danmakuComments = emptyList()
        val detail = activeDetail ?: return@LaunchedEffect
        val episode = detail.episodes.firstOrNull { it.id == playback.episodeId } ?: return@LaunchedEffect
        var cursor = ""
        var pagesLoaded = 0
        while (pagesLoaded < 50) {
            val page = runCatching { repository.danmakuPage(detail.card, episode, cursor) }.getOrNull() ?: break
            danmakuComments = (danmakuComments + page.items).distinctBy { it.id }.sortedBy { it.offsetMs }.take(2_000)
            if (!page.hasMore || page.cursor.isBlank() || page.endMs <= 0L) break
            cursor = page.cursor
            pagesLoaded++
            val threshold = (page.endMs - 5_000L).coerceAtLeast(page.startMs)
            val reached = engine.state.first { st ->
                st.episodeId != episode.id || st.positionMs >= threshold || st.status == "failed" || st.status == "ended"
            }
            if (reached.episodeId != episode.id || reached.status == "failed" || reached.status == "ended") break
        }
    }

    // Persist playback progress & mark watched episodes.
    LaunchedEffect(playback.workId, playback.episodeId, playback.positionMs / 5_000L) {
        val detail = activeDetail ?: return@LaunchedEffect
        if (playback.episodeId.isNotBlank() && playback.positionMs > 0L) {
            library.recordProgress(detail.card, playback.episodeId, playback.episodeIndex, playback.positionMs)
            if (playback.durationMs > 0L && playback.positionMs >= (playback.durationMs * 0.9f).toLong()) {
                library.markEpisodeWatched(detail.card, playback.episodeIndex)
            }
        }
    }

    DisposableEffect(lifecycleOwner, engine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                engine.pause()
                val detail = activeDetail
                val snap = engine.state.value
                if (detail != null && snap.episodeId.isNotBlank() && snap.positionMs > 0L) {
                    library.recordProgress(detail.card, snap.episodeId, snap.episodeIndex, snap.positionMs)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            engine.release()
        }
    }

    BackHandler(enabled = !playerPresented && router.canGoBack) { router.back() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val darkBottomBar = router.tab == AppTab.FEED && router.top == null
        Scaffold(
            bottomBar = {
                NavigationBar(
                    containerColor = if (darkBottomBar) Color(0xFF0B0B0D) else MaterialTheme.colorScheme.background,
                    contentColor = if (darkBottomBar) Color.White else MaterialTheme.colorScheme.onSurface,
                ) {
                    AppTab.entries.forEach { item ->
                        val selected = router.tab == item
                        NavigationBarItem(
                            selected = selected,
                            onClick = { router.reselect(item) },
                            icon = { Icon(tabIcon(item, selected), contentDescription = item.label) },
                            label = { Text(item.label) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(bottom = innerPadding.calculateBottomPadding())) {
                when (val route = router.top) {
                    is AppRoute.Series -> SeriesScreen(
                        card = route.card,
                        repository = repository,
                        library = library,
                        libraryRevision = libraryRevision,
                        onBack = { router.back() },
                        onPlayEpisode = ::launchFormalPlayer,
                        onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                        onToggleFollowUp = { library.toggleFollowUp(it); libraryRevision++ },
                        onOpenSeason = { router.openSeries(it) },
                    )
                    null -> when (router.tab) {
                        AppTab.FEED -> FeedScreen(
                            cards = feed,
                            pagerState = pagerState,
                            loading = feedLoading,
                            error = feedError,
                            engine = engine,
                            playback = playback,
                            danmakuComments = danmakuComments,
                            danmakuEnabled = danmakuEnabled,
                            playerAttachedToFeed = feedVisible,
                            feedChannel = feedChannel,
                            onSelectFeedChannel = ::selectFeedChannel,
                            onRefreshFeed = ::refreshFreshBatch,
                            library = library,
                            libraryRevision = libraryRevision,
                            onRetryRefresh = { scope.launch { refreshFeed(feedChannel) } },
                            onRetryCurrentCard = { feedRetryEpoch += 1 },
                            onOpenSeries = { router.openSeries(it) },
                            onOpenFullscreenPlayer = ::launchFormalPlayerForCard,
                            onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                            onToggleFollowUp = { library.toggleFollowUp(it); libraryRevision++ },
                            onNotInterested = { card ->
                                library.markNotInterested(card)
                                feed = feed.filterNot { it.hardKey == card.hardKey }
                                persistFeedSnapshot(feed)
                                libraryRevision++
                            },
                        )
                        AppTab.RANK -> RankScreen(
                            repository = repository,
                            library = library,
                            libraryRevision = libraryRevision,
                            onOpenSeries = { router.openSeries(it) },
                            onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                        )
                        AppTab.NEW -> NewReleasesScreen(
                            repository = repository,
                            library = library,
                            libraryRevision = libraryRevision,
                            onOpenSeries = { router.openSeries(it) },
                            onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                        )
                        AppTab.SEARCH -> SearchScreen(
                            router = router,
                            repository = repository,
                            library = library,
                            libraryRevision = libraryRevision,
                            onOpenSeries = { router.openSeries(it) },
                            onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                        )
                        AppTab.MINE -> MineScreen(
                            library = library,
                            libraryRevision = libraryRevision,
                            engine = engine,
                            onOpenSeries = { router.openSeries(it) },
                            onPlayDirect = ::launchFormalPlayerForCard,
                            onRefreshLibrary = { libraryRevision++ },
                            onOpenPlaybackLab = { showPlaybackLab = true },
                            onCheckUpdates = ::checkForUpdates,
                            onRequestResetAnonymousDevice = ::resetAnonymousDevice,
                            onOpenAbout = { showAbout = true },
                            receivingHandoff = receivingHandoff,
                            onToggleReceivingHandoff = { enabled ->
                                receivingHandoff = enabled
                                handoffPrefs.edit().putBoolean("enabled", enabled).apply()
                            },
                            receivingDiagnostics = receivingDiagnostics,
                            onToggleReceivingDiagnostics = { enabled ->
                                receivingDiagnostics = enabled
                                diagnosticPrefs.edit().putBoolean("enabled", enabled).apply()
                            },
                            onOpenDiagnosticsInbox = { showDiagnosticsInbox = true },
                        )
                    }
                }
            }
        }

        // Formal full-screen player overlay (identical transition & layout to Kaixinguo).
        AnimatedVisibility(
            visibleState = playerVisibility,
            enter = slideInVertically(tween(260)) { it },
            exit = slideOutVertically(tween(220)) { it },
        ) {
            formalPlayerDetail?.let { detail ->
                PlayerScreen(
                    detail = detail,
                    engine = engine,
                    playback = playback,
                    danmakuComments = danmakuComments,
                    danmakuEnabled = danmakuEnabled,
                    receivingDiagnostics = receivingDiagnostics,
                    onToggleReceivingDiagnostics = { enabled ->
                        receivingDiagnostics = enabled
                        diagnosticPrefs.edit().putBoolean("enabled", enabled).apply()
                    },
                    library = library,
                    libraryRevision = libraryRevision,
                    onToggleDanmaku = {
                        danmakuEnabled = !danmakuEnabled
                        library.setBooleanSetting("danmaku_enabled", danmakuEnabled)
                    },
                    onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                    onOpenSeriesDetail = { router.openSeries(it) },
                    onOpenTool = { action ->
                        when (action) {
                            PlayerToolAction.SLEEP_TIMER -> showSleepTimer = true
                            PlayerToolAction.PLAYBACK_LAB -> showPlaybackLab = true
                            PlayerToolAction.CAST_HANDOFF -> {
                                if (activeDetail != null) showCastDialog = true
                                else handoffNotice = "当前没有可接力的播放内容。"
                            }
                            PlayerToolAction.IN_PLAYER_SEARCH -> showPlayerSearch = true
                            PlayerToolAction.UPDATE -> checkForUpdates()
                            PlayerToolAction.RESET_ANONYMOUS_DEVICE -> resetAnonymousDevice()
                            PlayerToolAction.DIAGNOSTIC_INBOX -> showDiagnosticsInbox = true
                            PlayerToolAction.ABOUT -> showAbout = true
                            PlayerToolAction.STATS -> showStats = true
                        }
                    },
                    onClose = {
                        playerPresented = false
                        engine.pause()
                        libraryRevision++
                    },
                )
            }
        }
    }

    if (followUpNotices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { followUpNotices = emptyList() },
            title = { Text("追更有新进展") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    followUpNotices.take(5).forEach { notice ->
                        Text("${notice.card.title}：更新至 ${notice.currentEpisodeCount} 集（此前 ${notice.previousEpisodeCount} 集）")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val card = followUpNotices.firstOrNull()?.card
                    followUpNotices = emptyList()
                    if (card != null) router.openSeries(card)
                }) { Text("查看作品") }
            },
            dismissButton = { TextButton(onClick = { followUpNotices = emptyList() }) { Text("知道了") } },
        )
    }

    if (showPlaybackLab) {
        PlaybackLabDialog(store = playbackLabStore, engine = engine, onDismiss = { showPlaybackLab = false })
    }

    if (showCastDialog && activeDetail != null) {
        CastHandoffDialog(
            context = context,
            detail = activeDetail!!,
            playback = playback,
            onDismiss = { showCastDialog = false }
        )
    }

    if (showPlayerSearch) {
        SearchInPlayerDialog(
            repository = repository,
            onSelect = { card ->
                showPlayerSearch = false
                scope.launch {
                    try {
                        val detail = repository.detail(card)
                        if (detail.episodes.isEmpty()) error("目标作品没有可播放剧集")
                        val resume = library.progress(card)
                        launchFormalPlayer(detail, resume?.episodeIndex ?: 0, resume?.positionMs ?: 0L)
                    } catch (error: Throwable) {
                        handoffNotice = "搜索后切换播放失败：" + (error.message ?: error.javaClass.simpleName)
                    }
                }
            },
            onDismiss = { showPlayerSearch = false }
        )
    }

    if (showUpdateResult) {
        AlertDialog(
            onDismissRequest = { if (!updateBusy) showUpdateResult = false },
            title = { Text("立即更新") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(if (updateBusy) "正在检查…" else updateMessage)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl))) }
                    if (!updateBusy) showUpdateResult = false
                }) { Text("打开 GitHub Release") }
            },
            dismissButton = { TextButton(onClick = { if (!updateBusy) showUpdateResult = false }) { Text("关闭") } }
        )
    }

    if (showResetResult) {
        AlertDialog(
            onDismissRequest = { showResetResult = false },
            title = { Text("更换匿名设备") },
            text = { Text(resetMessage) },
            confirmButton = { TextButton(onClick = { showResetResult = false }) { Text("确定") } }
        )
    }

    if (showSleepTimer) {
        val choices: List<Pair<SleepTimer, String>> = listOf(
            SleepTimer.Off to "不开启",
            SleepTimer.EndOfEpisode to "播完本集自动停止"
        ) + listOf(15, 30, 60, 90).map { SleepTimer.Minutes(it) to (it.toString() + " 分钟后停止") }
        AlertDialog(
            onDismissRequest = { showSleepTimer = false },
            title = { Text("定时关闭") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    val currentTimerLabel = when (val timer = playback.sleepTimer) {
                        SleepTimer.Off -> "未开启"
                        SleepTimer.EndOfEpisode -> "播完本集"
                        is SleepTimer.Minutes -> timer.minutes.toString() + " 分钟"
                    }
                    Text("当前：" + currentTimerLabel)
                    choices.forEach { (timer, label) ->
                        TextButton(onClick = { engine.setSleepTimer(timer); showSleepTimer = false }) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepTimer = false }) { Text("关闭") } }
        )
    }

    if (showStats) {
        AlertDialog(
            onDismissRequest = { showStats = false },
            title = { Text("Stats for nerds") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    LivePlaybackStatsPanel(engine, playback)
                }
            },
            confirmButton = { TextButton(onClick = { showStats = false }) { Text("关闭") } }
        )
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }

    if (showDiagnosticsInbox) {
        DiagnosticsInboxDialog(onDismiss = { showDiagnosticsInbox = false })
    }

    if (handoffNotice.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { handoffNotice = "" },
            title = { Text("设备与播放通知") },
            text = { Text(handoffNotice) },
            confirmButton = { TextButton(onClick = { handoffNotice = "" }) { Text("确定") } }
        )
    }
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
    AppTab.FEED -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    AppTab.RANK -> if (selected) Icons.Filled.Leaderboard else Icons.Outlined.Leaderboard
    AppTab.NEW -> if (selected) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth
    AppTab.SEARCH -> if (selected) Icons.Filled.Search else Icons.Outlined.Search
    AppTab.MINE -> if (selected) Icons.Filled.Star else Icons.Outlined.StarOutline
}
