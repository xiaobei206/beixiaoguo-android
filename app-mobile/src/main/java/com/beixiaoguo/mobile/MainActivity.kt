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
import com.beixiaoguo.coreadapter.CoreClientProvider
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.DanmakuComment
import com.beixiaoguo.domain.FollowUpNotice
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import org.json.JSONArray
import org.json.JSONObject
import com.beixiaoguo.mobile.update.AppUpdater
import com.beixiaoguo.mobile.update.UpdateInfo
import com.beixiaoguo.mobile.update.UpdateUiState
import com.beixiaoguo.mobile.update.UpdateDialog
import com.beixiaoguo.mobile.update.UpdateInstallReceiver
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.runtime.rememberUpdatedState
import com.beixiaoguo.mobile.ui.AboutDialog
import com.beixiaoguo.mobile.ui.AppRoute
import com.beixiaoguo.mobile.ui.AppRouter
import com.beixiaoguo.mobile.ui.AppTab
import com.beixiaoguo.mobile.ui.BeixiaoguoTheme
import com.beixiaoguo.mobile.ui.FeedScreen
import com.beixiaoguo.mobile.ui.CastHandoffDialog
import com.beixiaoguo.mobile.ui.DiagnosticsInboxDialog
import com.beixiaoguo.mobile.ui.DiagnosticsCenterDialog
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
import com.beixiaoguo.player.HomeFeedPrewarmTarget
import com.beixiaoguo.player.PlaybackHostMode
import com.beixiaoguo.player.PlaybackLabStore
import com.beixiaoguo.player.SleepTimer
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
import kotlinx.coroutines.withTimeoutOrNull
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

private object UpdateCheckGate {
    @Volatile var started: Boolean = false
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
    var playbackSettingsLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        engine.setSpeed(library.floatSetting("playback_speed", 1f))
        engine.setAutoPlayNext(library.booleanSetting("auto_play_next", true))
        playbackSettingsLoaded = true
    }
    LaunchedEffect(playbackSettingsLoaded, playback.speed) {
        if (playbackSettingsLoaded) library.setFloatSetting("playback_speed", playback.speed)
    }
    LaunchedEffect(playbackSettingsLoaded, playback.autoPlayNext) {
        if (playbackSettingsLoaded) library.setBooleanSetting("auto_play_next", playback.autoPlayNext)
    }
    val router = remember { AppRouter() }
    val scope = rememberCoroutineScope()

    // Feed state (Hongguo-style vertical stream).
    var feed by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    val homeColdStartCache = remember(context.applicationContext) { HomeColdStartCache(context.applicationContext) }
    var feedLoading by remember { mutableStateOf(true) }
    var feedCursor by remember { mutableStateOf("") }
    var feedHasMore by remember { mutableStateOf(false) }
    var feedLoadingMore by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf("") }
    var feedPlaybackTrigger by remember { mutableIntStateOf(0) }
    var lastFeedFirstFrameKey by remember { mutableStateOf("") }
    var feedChannel by rememberSaveable { mutableStateOf("推荐") }
    val activeFeedChannel = normalizeHomeFeedChannel(feedChannel)
    LaunchedEffect(activeFeedChannel) {
        if (feedChannel != activeFeedChannel) feedChannel = activeFeedChannel
    }
    var feedRefreshEpoch by rememberSaveable { mutableIntStateOf(0) }
    var replaceFeedOnNextRefresh by remember { mutableStateOf(false) }
    var lastRefreshChannel by remember { mutableStateOf("") }
    val feedHistoryPrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences("home_feed_randomizer", Context.MODE_PRIVATE)
    }
    var recentFeedKeys by remember(feedHistoryPrefs) {
        mutableStateOf(
            feedHistoryPrefs.getString("recent_feed_keys", "").orEmpty()
                .lineSequence().filter { it.isNotBlank() }.take(100).toList()
        )
    }
    var preloadedFeedDetails by remember { mutableStateOf<Map<String, WorkDetail>>(emptyMap()) }
    val feedPrefetchJobs = remember { linkedMapOf<String, Job>() }
    val coldDetailJobs = remember { linkedMapOf<String, Job>() }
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
    var updateUiState by remember { mutableStateOf<UpdateUiState?>(null) }
    var updateCheckJob by remember { mutableStateOf<Job?>(null) }
    var updateInstallJob by remember { mutableStateOf<Job?>(null) }
    val currentUpdateUiState by rememberUpdatedState(updateUiState)
    var showResetResult by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    var resetMessage by remember { mutableStateOf("") }
    var showDiagnosticsInbox by rememberSaveable { mutableStateOf(false) }
    var showDiagnosticsCenter by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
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

    suspend fun refreshFeed(
        channel: String = activeFeedChannel,
        preserveCurrentIndex: Int = 0,
        replace: Boolean = false,
    ) {
        feedLoading = true
        feedError = ""
        feedCursor = ""
        feedHasMore = false
        PlaybackDiagnostics.record("FEED_REFRESH_START channel=" + channel)
        try {
            val collected = linkedMapOf<String, WorkCard>()
            var cursor = ""
            var hasMore = false
            var attempts = 0
            // Do not block first paint while filling the prewarm target. Publish the first
            // non-empty page immediately; only retry once when the first page has no cards.
            do {
                val previousCursor = cursor
                val page = repository.discoverPage(channel, cursor)
                page.items.forEach { card -> collected.putIfAbsent(card.hardKey, card) }

                if (collected.isNotEmpty()) {
                    val incoming = HomeFeedOrdering.shuffle(collected.values.toList(), recentFeedKeys.toSet())
                    feed = HomeFeedRefreshPolicy.mergeAfterCurrent(
                        current = feed,
                        incoming = incoming,
                        currentIndex = preserveCurrentIndex,
                        replace = replace && attempts == 0,
                    )
                    PlaybackDiagnostics.record("FEED_REFRESH_PAGE_PUBLISHED channel=" + channel +
                        "; attempt=" + (attempts + 1) + "; cards=" + feed.size)
                }

                cursor = page.cursor
                hasMore = page.hasMore && cursor.isNotBlank() && cursor != previousCursor
                feedCursor = cursor
                feedHasMore = hasMore
                attempts++
            } while (HomeFeedRefreshPolicy.shouldFetchAnotherPage(collected.size, hasMore, attempts))

            if (feed.isEmpty()) feedError = "推荐接口暂未返回可展示作品"
            PlaybackDiagnostics.record("FEED_REFRESH_DONE channel=" + channel + "; attempts=" + attempts +
                "; cards=" + feed.size + "; hasMore=" + feedHasMore)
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
        if (feedLoadingMore || !feedHasMore || feedCursor.isBlank()) return
        val prev = feedCursor
        feedLoadingMore = true
        try {
            val page = repository.discoverPage(activeFeedChannel, prev)
            val currentKeys = feed.map { it.hardKey }.toSet()
            val nextCards = HomeFeedOrdering.shuffle(
                page.items.filterNot { it.hardKey in currentKeys },
                recentFeedKeys.toSet() + currentKeys,
            )
            feed = (feed + nextCards).distinctBy { it.hardKey }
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
        engine.setHostMode(PlaybackHostMode.FORMAL_PLAYER)
        formalPlayerDetail = detail
        activeDetail = detail
        playerPresented = true
        if (playback.workId != detail.card.id || playback.episodeIndex != episodeIndex || playback.status == "idle" || playback.status == "failed") {
            engine.play(detail, episodeIndex, positionMs)
        } else if (playback.status == "paused") {
            engine.player.play()
        }
    }

    fun hydrateColdStartDetail(card: WorkCard, detail: WorkDetail) {
        if (detail.diagnosticSummary != HOME_COLD_START_HINT || coldDetailJobs[card.hardKey]?.isActive == true) return
        val job = scope.launch {
            try {
                val full = repository.detail(card)
                val capacity = maxOf(
                    32,
                    playbackLabState.activeConfig.resourceDepth + playbackLabState.activeConfig.homeFeedMetaDepth + 12,
                )
                preloadedFeedDetails = (preloadedFeedDetails + (card.hardKey to full))
                    .entries.toList().takeLast(capacity).associate { it.toPair() }
                if (activeDetail?.card?.hardKey == card.hardKey) {
                    activeDetail = full
                    engine.hydrateActiveDetail(full)
                }
                if (formalPlayerDetail?.card?.hardKey == card.hardKey) formalPlayerDetail = full
                PlaybackDiagnostics.record("HOME_COLD_START_DETAIL_HYDRATED workId=" + card.id + "; episodes=" + full.episodes.size)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                PlaybackDiagnostics.recordThrowable("HOME_COLD_START_DETAIL_FAILED workId=" + card.id, error)
            } finally {
                coldDetailJobs.remove(card.hardKey)
            }
        }
        coldDetailJobs[card.hardKey] = job
    }

    fun launchFormalPlayerForCard(card: WorkCard) {
        scope.launch {
            runCatching { preloadedFeedDetails[card.hardKey]?.takeIf { it.episodes.isNotEmpty() } ?: repository.detail(card) }
                .onSuccess { detail ->
                    if (detail.episodes.isEmpty()) {
                        feedError = "作品没有可播放剧集"
                        return@onSuccess
                    }
                    val resume = library.progress(card)
                    val targetEpisode = HomeFeedRefreshPolicy.targetEpisodeIndex(detail, resume?.episodeIndex)
                    if (targetEpisode < 0) {
                        feedError = "该作品没有可播放剧集"
                        return@onSuccess
                    }
                    val duration = detail.episodes.getOrNull(targetEpisode)?.durationMs ?: 0L
                    val rawPosition = resume?.takeIf { it.episodeIndex == targetEpisode }?.positionMs ?: 0L
                    launchFormalPlayer(
                        detail,
                        targetEpisode,
                        HomeFeedRefreshPolicy.resumePositionMs(duration, rawPosition),
                    )
                    hydrateColdStartDetail(card, detail)
                }
                .onFailure { feedError = it.message ?: "详情加载失败" }
        }
    }


    fun checkForUpdates(manual: Boolean = true) {
        if (updateCheckJob?.isActive == true) {
            if (manual) Toast.makeText(context, "正在检查更新…", Toast.LENGTH_SHORT).show()
            return
        }
        if (manual) {
            updateBusy = true
            showUpdateResult = true
        }
        updateCheckJob = scope.launch {
            try {
                val info = AppUpdater.check(context)
                if (info != null) {
                    updateUiState = UpdateUiState.Available(info)
                    PlaybackDiagnostics.record("UPDATE_AVAILABLE version=" + info.versionName + "; versionCode=" + info.versionCode)
                } else if (manual) {
                    Toast.makeText(context, "当前已经是最新版本", Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                PlaybackDiagnostics.recordThrowable("UPDATE_CHECK_FAILED", error)
                if (manual) Toast.makeText(context, "检查更新失败：" + (error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
            } finally {
                updateBusy = false
                showUpdateResult = false
            }
        }
    }

    fun startUpdate(info: UpdateInfo) {
        if (!AppUpdater.canInstallPackages(context)) {
            updateUiState = UpdateUiState.AwaitingPermission(info)
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure {
                updateUiState = UpdateUiState.Failed(info, "无法打开未知来源安装授权：" + (it.message ?: it.javaClass.simpleName))
            }
            return
        }
        if (updateInstallJob?.isActive == true) return
        updateUiState = UpdateUiState.Downloading(info, 0)
        updateInstallJob = scope.launch {
            try {
                val apk = AppUpdater.download(context, info) { progress ->
                    Handler(Looper.getMainLooper()).post {
                        if (currentUpdateUiState is UpdateUiState.Downloading) {
                            updateUiState = UpdateUiState.Downloading(info, progress)
                        }
                    }
                }
                updateUiState = UpdateUiState.Installing(info)
                val sessionId = withContext(Dispatchers.IO) { AppUpdater.install(context, apk) }
                updateUiState = UpdateUiState.Installing(info, sessionId)
                PlaybackDiagnostics.record("UPDATE_INSTALL session_submitted sessionId=" + sessionId + "; version=" + info.versionName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                PlaybackDiagnostics.recordThrowable("UPDATE_INSTALL_FAILED version=" + info.versionName, error)
                updateUiState = UpdateUiState.Failed(info, error.message ?: error.javaClass.simpleName)
            }
        }
    }

    fun openSystemInstaller(info: UpdateInfo) {
        val current = updateUiState
        val oldSession = when (current) {
            is UpdateUiState.Installing -> current.sessionId
            is UpdateUiState.AwaitingConfirmation -> current.sessionId
            is UpdateUiState.Failed -> current.sessionId
            else -> null
        }
        scope.launch {
            try {
                if (oldSession != null) AppUpdater.abandonInstallSession(context, oldSession)
                val apk = AppUpdater.findVerifiedCachedApk(context, info)
                    ?: error("找不到已校验的 APK；请重试下载后再安装")
                val uri = FileProvider.getUriForFile(context, context.packageName + ".updateprovider", apk)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (error: Throwable) {
                updateUiState = UpdateUiState.Failed(info, error.message ?: error.javaClass.simpleName, oldSession)
            }
        }
    }

    fun openBrowserDownload(info: UpdateInfo) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.browserDownloadUrl(info)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            updateUiState = UpdateUiState.Failed(info, "无法打开浏览器下载：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    DisposableEffect(lifecycleOwner) {
        val filter = IntentFilter(AppUpdater.ACTION_INSTALL_STATE_CHANGED)
        val broadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val status = intent.getIntExtra(AppUpdater.EXTRA_INSTALL_STATUS, PackageInstaller.STATUS_FAILURE)
                val sessionId = intent.getIntExtra(AppUpdater.EXTRA_INSTALL_SESSION_ID, -1)
                val message = intent.getStringExtra(AppUpdater.EXTRA_INSTALL_MESSAGE).orEmpty()
                val info = when (val current = currentUpdateUiState) {
                    is UpdateUiState.Available -> current.info
                    is UpdateUiState.Downloading -> current.info
                    is UpdateUiState.AwaitingPermission -> current.info
                    is UpdateUiState.Installing -> current.info
                    is UpdateUiState.AwaitingConfirmation -> current.info
                    is UpdateUiState.Failed -> current.info
                    null -> null
                } ?: return
                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> updateUiState = UpdateUiState.AwaitingConfirmation(info, sessionId)
                    PackageInstaller.STATUS_SUCCESS -> {
                        updateUiState = null
                        Toast.makeText(context, "贝小果更新已提交完成", Toast.LENGTH_LONG).show()
                    }
                    else -> updateUiState = UpdateUiState.Failed(info, AppUpdater.installFailureMessage(status, message), sessionId)
                }
            }
        }
        ContextCompat.registerReceiver(context, broadcastReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                when (val current = currentUpdateUiState) {
                    is UpdateUiState.AwaitingPermission -> if (AppUpdater.canInstallPackages(context)) startUpdate(current.info)
                    is UpdateUiState.Installing -> {
                        val id = current.sessionId
                        if (id != null) {
                            val installed = AppUpdater.readInstallStatus(context, id)
                            if (installed != null) {
                                when (installed.status) {
                                    PackageInstaller.STATUS_PENDING_USER_ACTION -> updateUiState = UpdateUiState.AwaitingConfirmation(current.info, id)
                                    PackageInstaller.STATUS_SUCCESS -> updateUiState = null
                                    else -> updateUiState = UpdateUiState.Failed(current.info, AppUpdater.installFailureMessage(installed.status, installed.message), id)
                                }
                            }
                        }
                    }
                    is UpdateUiState.AwaitingConfirmation -> {
                        val installed = AppUpdater.readInstallStatus(context, current.sessionId)
                        if (installed != null && installed.status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
                            if (installed.status == PackageInstaller.STATUS_SUCCESS) updateUiState = null
                            else updateUiState = UpdateUiState.Failed(current.info, AppUpdater.installFailureMessage(installed.status, installed.message), current.sessionId)
                        }
                    }
                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(broadcastReceiver) }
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
            engine.clearMediaRamCache()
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
                onPlay = { request, completion ->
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
                            val playback = withTimeoutOrNull(32_000L) {
                                engine.state.first { snapshot ->
                                    snapshot.workId == detail.card.id && snapshot.episodeIndex == episodeIndex &&
                                        (snapshot.status == "playing" || snapshot.status == "failed")
                                }
                            }
                            if (playback == null) {
                                completion(false, "播放启动超时，未收到真实播放确认")
                                handoffNotice = "接力播放启动超时"
                                return@launch
                            }
                            if (playback.status != "playing" || !playback.isPlaying) {
                                val message = playback.message.ifBlank { "当前设备无法开始播放该剧集" }
                                completion(false, message)
                                handoffNotice = "接力播放失败：" + message
                                return@launch
                            }
                            val successMessage = "已开始播放：" + detail.card.title + " · 第 " + (episodeIndex + 1) + " 集"
                            completion(true, successMessage)
                            Toast.makeText(context, successMessage, Toast.LENGTH_LONG).show()
                        } catch (cancelled: CancellationException) {
                            completion(false, "接力任务已取消")
                            throw cancelled
                        } catch (error: Throwable) {
                            val message = error.message ?: error.javaClass.simpleName
                            completion(false, message)
                            handoffNotice = "接力接收失败：" + message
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
        if (!UpdateCheckGate.started) {
            UpdateCheckGate.started = true
            delay(1_000L)
            checkForUpdates(manual = false)
        }
    }

    LaunchedEffect(Unit) {
        delay(6_000L)
        followUpNotices = runCatching { repository.scanFollowUps() }.getOrDefault(emptyList())
    }

    val pagerState = rememberPagerState(pageCount = { feed.size })
    val feedVisible = !playerPresented && !playerVisibility.currentState && router.tab == AppTab.FEED && router.top == null
    val selectedFeedCard = feed.getOrNull(pagerState.settledPage)
    val homeFeedMetaDepth = playbackLabState.activeConfig.homeFeedMetaDepth
    val currentFeedCardReady = selectedFeedCard != null &&
        playback.workId == selectedFeedCard.id &&
        (playback.firstFrameMs > 0L || playback.status == "failed")

    LaunchedEffect(activeFeedChannel, feedRefreshEpoch) {
        val explicitFreshBatch = replaceFeedOnNextRefresh
        replaceFeedOnNextRefresh = false
        val channelChanged = lastRefreshChannel != activeFeedChannel
        lastRefreshChannel = activeFeedChannel
        engine.stopForFeedSwitch()

        if (explicitFreshBatch) {
            feed = emptyList()
            preloadedFeedDetails = emptyMap()
            coldDetailJobs.values.forEach { it.cancel() }
            coldDetailJobs.clear()
        } else if (channelChanged || feed.isEmpty()) {
            val snapshot = homeColdStartCache.restoreSnapshot(
                activeFeedChannel,
                playbackLabState.activeConfig.homeColdStartCacheModeId,
            )
            if (snapshot.cards.isNotEmpty()) {
                feed = snapshot.cards
                preloadedFeedDetails = snapshot.details
                feedError = ""
                feedCursor = ""
                feedHasMore = false
            } else if (channelChanged || feed.isEmpty()) {
                feed = emptyList()
                preloadedFeedDetails = emptyMap()
            }
        }

        refreshFeed(
            channel = activeFeedChannel,
            preserveCurrentIndex = if (channelChanged || explicitFreshBatch) 0 else pagerState.settledPage,
            replace = explicitFreshBatch || feed.isEmpty(),
        )
    }

    LaunchedEffect(activeFeedChannel) {
        feedPrefetchJobs.values.forEach { it.cancel() }
        feedPrefetchJobs.clear()
        coldDetailJobs.values.forEach { it.cancel() }
        coldDetailJobs.clear()
    }

    LaunchedEffect(feedVisible, pagerState.settledPage, feed.size, feedHasMore, feedLoading, homeFeedMetaDepth) {
        val threshold = (feed.size - maxOf(3, homeFeedMetaDepth + 2)).coerceAtLeast(0)
        if (feedVisible && !feedLoading && feed.isNotEmpty() &&
            pagerState.settledPage >= threshold && feedHasMore && !feedLoadingMore
        ) {
            loadMoreFeed()
        }
    }

    LaunchedEffect(
        feedVisible,
        activeFeedChannel,
        pagerState.settledPage,
        feed.size,
        homeFeedMetaDepth,
        playbackLabState.activeConfig.homeFeedPrewarmEnabled,
        playbackLabState.activeConfig.homeFeedBackCacheWorks,
        currentFeedCardReady,
    ) {
        val currentIndex = pagerState.settledPage.coerceAtLeast(0)
        val lookahead = homeFeedMetaDepth.coerceIn(0, 30)
        if (feedVisible) {
            engine.setHostMode(PlaybackHostMode.HOME_FEED)
            val backWorks = playbackLabState.activeConfig.homeFeedBackCacheWorks
            val windowStart = if (backWorks == 0) 0 else (currentIndex - backWorks).coerceAtLeast(0)
            val windowEnd = (currentIndex + lookahead + 1).coerceAtMost(feed.size)
            val keepWorkIds = if (feed.isEmpty()) emptySet() else
                feed.subList(windowStart.coerceAtMost(feed.size), windowEnd).map { it.id }.toSet()
            engine.setFeedWindow(keepWorkIds, unlimitedBack = backWorks == 0)
        } else {
            engine.setHostMode(PlaybackHostMode.FORMAL_PLAYER)
        }

        val keepKeys = if (!feedVisible) emptySet() else (
            listOfNotNull(feed.getOrNull(currentIndex)?.hardKey) +
                feed.drop(currentIndex + 1).take(lookahead).map { it.hardKey }
        ).toSet()
        feedPrefetchJobs.entries.toList().filter { it.key !in keepKeys }.forEach { (key, job) ->
            job.cancel()
            feedPrefetchJobs.remove(key)
        }
        if (!feedVisible || !playbackLabState.activeConfig.homeFeedPrewarmEnabled ||
            lookahead <= 0 || !currentFeedCardReady
        ) {
            return@LaunchedEffect
        }

        feed.drop(currentIndex + 1).take(lookahead).forEach { card ->
            val cachedDetail = preloadedFeedDetails[card.hardKey]
            val hasFullDetail = cachedDetail != null &&
                cachedDetail.episodes.isNotEmpty() &&
                cachedDetail.diagnosticSummary != HOME_COLD_START_HINT
            val alreadyWarmed = hasFullDetail && run {
                val targetIdx = HomeFeedRefreshPolicy.targetEpisodeIndex(
                    cachedDetail!!,
                    library.progress(card)?.episodeIndex,
                )
                val epId = cachedDetail.episodes.getOrNull(targetIdx)?.id.orEmpty()
                targetIdx < 0 || engine.hasPrewarmedVariants(card.id, epId)
            }
            if (alreadyWarmed || feedPrefetchJobs.containsKey(card.hardKey)) return@forEach
            val job = scope.launch {
                try {
                    feedPrefetchSemaphore.withPermit {
                        val existing = preloadedFeedDetails[card.hardKey]
                        val detail = if (existing != null && existing.episodes.isNotEmpty() &&
                            existing.diagnosticSummary != HOME_COLD_START_HINT
                        ) existing else repository.detail(card)
                        if (detail.episodes.isEmpty()) {
                            PlaybackDiagnostics.record("HOME_FEED_PREWARM_SKIP_EMPTY_DETAIL workId=" + card.id)
                            return@withPermit
                        }
                        hydrateColdStartDetail(card, detail)
                        val targetEpisode = HomeFeedRefreshPolicy.targetEpisodeIndex(
                            detail,
                            library.progress(card)?.episodeIndex,
                        )
                        if (targetEpisode < 0) return@withPermit
                        val capacity = maxOf(
                            32,
                            playbackLabState.activeConfig.resourceDepth + homeFeedMetaDepth + 12,
                        )
                        preloadedFeedDetails = (preloadedFeedDetails + (card.hardKey to detail))
                            .entries.toList().takeLast(capacity).associate { it.toPair() }
                        val episodeId = detail.episodes.getOrNull(targetEpisode)?.id.orEmpty()
                        if (!engine.hasPrewarmedVariants(card.id, episodeId)) {
                            engine.prewarmFeedEpisode(detail, targetEpisode)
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

    LaunchedEffect(
        feedVisible,
        pagerState.settledPage,
        feed,
        preloadedFeedDetails,
        playbackLabState.activeConfig.homeFeedPrewarmEnabled,
        playbackLabState.activeConfig.homeFeedBodyDepth,
        playbackLabState.activeConfig.homeFeedTransitionModeId,
        playbackLabState.activeConfig.ramCacheEnabled,
        currentFeedCardReady,
    ) {
        val bodyDepth = playbackLabState.activeConfig.homeFeedBodyDepth.coerceIn(0, 20)
        if (!feedVisible || !playbackLabState.activeConfig.homeFeedPrewarmEnabled ||
            !playbackLabState.activeConfig.ramCacheEnabled || !currentFeedCardReady || bodyDepth <= 0
        ) {
            engine.setHomeFeedPrewarmTargets(emptyList())
            return@LaunchedEffect
        }
        val currentIndex = pagerState.settledPage.coerceAtLeast(0)
        val targets = feed.drop(currentIndex + 1).take(bodyDepth).mapNotNull { card ->
            val detail = preloadedFeedDetails[card.hardKey]?.takeIf { it.episodes.isNotEmpty() }
                ?: return@mapNotNull null
            val targetEpisode = HomeFeedRefreshPolicy.targetEpisodeIndex(
                detail,
                library.progress(card)?.episodeIndex,
            )
            if (targetEpisode < 0) null else HomeFeedPrewarmTarget(detail, targetEpisode)
        }
        engine.setHomeFeedPrewarmTargets(targets)
    }

    // Start the next card only after the swipe settles. This keeps the outgoing video's
    // surface attached to the moving page and avoids firing duplicate loads during a drag.
    LaunchedEffect(feedVisible, selectedFeedCard?.hardKey, feedPlaybackTrigger) {
        if (playerPresented) return@LaunchedEffect
        if (!feedVisible) {
            engine.pauseAndCancelLoading()
            return@LaunchedEffect
        }
        val card = selectedFeedCard ?: run {
            engine.pauseAndCancelLoading()
            return@LaunchedEffect
        }
        PlaybackDiagnostics.record("FEED_PAGE_SETTLED page=" + pagerState.settledPage +
            "; workId=" + card.id + "; hasCover=" + card.coverUrl.isNotBlank())
        recordFeedSeen(listOf(card))
        val live = engine.state.value
        if (live.workId != card.id || live.status == "idle" || live.status == "failed") {
            if (live.workId != card.id) engine.stopForFeedSwitch()
            feedError = ""
            try {
                val detail = preloadedFeedDetails[card.hardKey]?.takeIf { it.episodes.isNotEmpty() }
                    ?: repository.detail(card)
                if (detail.episodes.isEmpty()) error("作品没有可播放剧集")
                currentCoroutineContext().ensureActive()
                if (!feedVisible || feed.getOrNull(pagerState.settledPage)?.hardKey != card.hardKey) return@LaunchedEffect
                val progress = library.progress(card)
                val targetEpisode = HomeFeedRefreshPolicy.targetEpisodeIndex(detail, progress?.episodeIndex)
                if (targetEpisode < 0) error("该作品没有可播放剧集")
                val duration = detail.episodes.getOrNull(targetEpisode)?.durationMs ?: 0L
                val rawPosition = progress?.takeIf { it.episodeIndex == targetEpisode }?.positionMs ?: 0L
                val safePosition = HomeFeedRefreshPolicy.resumePositionMs(duration, rawPosition)
                activeDetail = detail
                lastFeedFirstFrameKey = ""
                PlaybackDiagnostics.record("FEED_PLAY_DISPATCH workId=" + card.id +
                    "; episodeIndex=" + targetEpisode + "; hasCover=" + card.coverUrl.isNotBlank() +
                    "; preloaded=" + preloadedFeedDetails.containsKey(card.hardKey))
                engine.setHostMode(PlaybackHostMode.HOME_FEED)
                val currentIndex = pagerState.settledPage.coerceAtLeast(0)
                val backWorks = playbackLabState.activeConfig.homeFeedBackCacheWorks
                val lookahead = homeFeedMetaDepth.coerceIn(0, 30)
                val windowStart = if (backWorks == 0) 0 else (currentIndex - backWorks).coerceAtLeast(0)
                val windowEnd = (currentIndex + lookahead + 1).coerceAtMost(feed.size)
                val keepWorkIds = if (feed.isEmpty()) emptySet() else
                    feed.subList(windowStart.coerceAtMost(feed.size), windowEnd).map { it.id }.toSet()
                engine.setFeedWindow(keepWorkIds, unlimitedBack = backWorks == 0)
                engine.play(detail, targetEpisode, safePosition)
                hydrateColdStartDetail(card, detail)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                feedError = error.message ?: "播放详情读取失败"
            }
        } else if (live.status == "paused" || live.status == "ready") {
            engine.resume()
        }
        delay(5_000)
        if (engine.player.isPlaying && engine.state.value.workId == card.id) {
            library.markFeedSeen(card)
        }
    }

    LaunchedEffect(feedVisible, playerPresented, selectedFeedCard?.hardKey, playback.workId, playback.episodeId, playback.firstFrameMs) {
        val card = selectedFeedCard ?: return@LaunchedEffect
        if (!feedVisible || playerPresented || playback.workId != card.id || playback.firstFrameMs <= 0L) return@LaunchedEffect
        val key = card.hardKey + "|" + playback.episodeId
        if (lastFeedFirstFrameKey != key) {
            lastFeedFirstFrameKey = key
            PlaybackDiagnostics.record("FEED_FIRST_FRAME workId=" + card.id +
                "; episodeId=" + playback.episodeId + "; firstFrameMs=" + playback.firstFrameMs)
        }
    }

    fun selectFeedChannel(channel: String) {
        val normalized = normalizeHomeFeedChannel(channel)
        if (normalized != activeFeedChannel) feedChannel = normalized
    }

    fun refreshFreshBatch() {
        PlaybackDiagnostics.record("FEED_REFRESH channel=" + activeFeedChannel + "; cards=" + feed.size)
        recordFeedSeen(feed)
        replaceFeedOnNextRefresh = true
        feedRefreshEpoch += 1
    }

    // Paginated danmaku loader for the currently playing episode.
    LaunchedEffect(playback.workId, playback.episodeId, playerPresented) {
        danmakuComments = emptyList()
        val detail = activeDetail ?: return@LaunchedEffect
        val episode = detail.episodes.firstOrNull { it.id == playback.episodeId } ?: return@LaunchedEffect
        if (!playerPresented) {
            val settled = engine.state.first { st ->
                st.workId != detail.card.id || st.episodeId != episode.id ||
                    st.firstFrameMs > 0L || st.status == "failed"
            }
            if (settled.workId != detail.card.id || settled.episodeId != episode.id ||
                settled.firstFrameMs <= 0L) return@LaunchedEffect
            delay(800L)
        }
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

    LaunchedEffect(
        feed,
        activeFeedChannel,
        pagerState.settledPage,
        preloadedFeedDetails,
        libraryRevision,
        playbackLabState.activeConfig.homeColdStartCacheModeId,
        playbackLabState.activeConfig.homeColdStartStarterLimitMiB,
    ) {
        val unviewed = feed.filter { library.progress(it) == null }.mapTo(LinkedHashSet()) { it.hardKey }
        homeColdStartCache.stageSnapshot(
            channel = activeFeedChannel,
            cards = feed,
            currentIndex = pagerState.settledPage,
            unviewedKeys = unviewed,
            details = preloadedFeedDetails,
            mode = playbackLabState.activeConfig.homeColdStartCacheModeId,
            starterLimitMiB = playbackLabState.activeConfig.homeColdStartStarterLimitMiB,
            resumeEpisodeIndices = feed.associate { card ->
                card.hardKey to (library.progress(card)?.episodeIndex ?: 0)
            },
        )
    }

    DisposableEffect(engine, homeColdStartCache) {
        engine.setColdStartStarterLoader { workId, episodeId, episodeIndex ->
            homeColdStartCache.findStarter(workId, episodeId, episodeIndex)?.let { it.variantTitle to it.file }
        }
        onDispose { engine.setColdStartStarterLoader(null) }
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

    DisposableEffect(lifecycleOwner, engine, homeColdStartCache) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                scope.launch(Dispatchers.IO) {
                    homeColdStartCache.persistIfDirty { workId, episodeId, episodeIndex, maxBytes, destination ->
                        engine.exportColdStartStarter(workId, episodeId, episodeIndex, maxBytes, destination)
                    }
                }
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
                            feedChannel = activeFeedChannel,
                            feedRefreshEpoch = feedRefreshEpoch,
                            onSelectFeedChannel = ::selectFeedChannel,
                            onRefreshFeed = ::refreshFreshBatch,
                            library = library,
                            libraryRevision = libraryRevision,
                            onRetryRefresh = { scope.launch { refreshFeed(activeFeedChannel, pagerState.settledPage, replace = feed.isEmpty()) } },
                             onRetryPlayback = { card ->
                                 preloadedFeedDetails = preloadedFeedDetails - card.hardKey
                                 feedError = ""
                                 feedPlaybackTrigger++
                             },
                            onOpenDiagnostics = { showDiagnosticsCenter = true },
                            onOpenSeries = { router.openSeries(it) },
                            onOpenFullscreenPlayer = ::launchFormalPlayerForCard,
                            onToggleFavorite = { library.toggleFavorite(it); libraryRevision++ },
                            onToggleFollowUp = { library.toggleFollowUp(it); libraryRevision++ },
                            onNotInterested = { card ->
                                library.markNotInterested(card)
                                feed = feed.filterNot { it.hardKey == card.hardKey }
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
                            onCheckUpdates = { checkForUpdates(manual = true) },
                            onRequestResetAnonymousDevice = { showResetConfirm = true },
                            onOpenDiagnosticsCenter = { showDiagnosticsCenter = true },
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
                    suppressControlsOnAutoNext = playbackLabState.activeConfig.suppressControlsOnAutoNext,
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
                            PlayerToolAction.SLEEP_TIMER_OFF -> engine.setSleepTimer(SleepTimer.Off)
                            PlayerToolAction.SLEEP_TIMER_END_OF_EPISODE -> engine.setSleepTimer(SleepTimer.EndOfEpisode)
                            PlayerToolAction.SLEEP_TIMER_15 -> engine.setSleepTimer(SleepTimer.Minutes(15))
                            PlayerToolAction.SLEEP_TIMER_30 -> engine.setSleepTimer(SleepTimer.Minutes(30))
                            PlayerToolAction.SLEEP_TIMER_60 -> engine.setSleepTimer(SleepTimer.Minutes(60))
                            PlayerToolAction.SLEEP_TIMER_90 -> engine.setSleepTimer(SleepTimer.Minutes(90))
                            PlayerToolAction.PLAYBACK_LAB -> showPlaybackLab = true
                            PlayerToolAction.CAST_HANDOFF -> {
                                if (activeDetail != null) showCastDialog = true
                                else handoffNotice = "当前没有可接力的播放内容。"
                            }
                            PlayerToolAction.IN_PLAYER_SEARCH -> showPlayerSearch = true
                            PlayerToolAction.DIAGNOSTICS_CENTER -> showDiagnosticsCenter = true
                            PlayerToolAction.RESET_ANONYMOUS_DEVICE -> showResetConfirm = true
                            PlayerToolAction.CHECK_UPDATES -> checkForUpdates(manual = true)
                        }
                    },
                    onClose = {
                        playerPresented = false
                        engine.setHostMode(PlaybackHostMode.HOME_FEED)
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
        PlaybackLabDialog(
            store = playbackLabStore,
            engine = engine,
            homeColdStartCache = homeColdStartCache,
            onDismiss = { showPlaybackLab = false },
        )
    }

    if (showCastDialog && activeDetail != null) {
        CastHandoffDialog(
            context = context,
            detail = activeDetail!!,
            playback = playback,
            onPauseLocal = { engine.pause() },
            onResumeLocal = { engine.resume() },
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


    if (showUpdateResult && updateBusy) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("立即更新") },
            text = { Text("正在检查可用的稳定版本…") },
            confirmButton = { TextButton(onClick = {}, enabled = false) { Text("请稍候") } },
            dismissButton = { TextButton(onClick = { }) { Text("检查中") } },
        )
    }
    updateUiState?.let { state ->
        UpdateDialog(
            state = state,
            onUpdate = ::startUpdate,
            onRetry = { info ->
                val old = when (val current = updateUiState) {
                    is UpdateUiState.Failed -> current.sessionId
                    is UpdateUiState.AwaitingConfirmation -> current.sessionId
                    is UpdateUiState.Installing -> current.sessionId
                    else -> null
                }
                if (old != null) AppUpdater.abandonInstallSession(context, old)
                startUpdate(info)
            },
            onCancel = {
                updateInstallJob?.cancel()
                val old = when (val current = updateUiState) {
                    is UpdateUiState.Installing -> current.sessionId
                    is UpdateUiState.AwaitingConfirmation -> current.sessionId
                    is UpdateUiState.Failed -> current.sessionId
                    else -> null
                }
                if (old != null) AppUpdater.abandonInstallSession(context, old)
                updateUiState = null
            },
            onContinueInstall = { sessionId ->
                val info = when (val current = updateUiState) {
                    is UpdateUiState.AwaitingConfirmation -> current.info
                    else -> null
                }
                val confirmation = AppUpdater.loadInstallConfirmation(context, sessionId)
                if (confirmation == null || info == null) {
                    if (info != null) updateUiState = UpdateUiState.Failed(info, "系统安装确认已过期，请改用系统安装器兜底", sessionId)
                } else {
                    runCatching {
                        confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirmation)
                    }.onFailure {
                        updateUiState = UpdateUiState.AwaitingConfirmation(info, sessionId, it.message ?: it.javaClass.simpleName)
                    }
                }
            },
            onOpenSystemInstaller = ::openSystemInstaller,
            onOpenBrowserDownload = ::openBrowserDownload,
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("更换匿名设备？") },
            text = { Text("将重新生成匿名设备身份。此操作不会删除本机收藏、追更、观看历史或播放进度；正在播放的剧集会在重置成功后尝试恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    resetAnonymousDevice()
                }) { Text("确认更换") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("取消") } },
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

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }

    if (showDiagnosticsInbox) {
        DiagnosticsInboxDialog(onDismiss = { showDiagnosticsInbox = false })
    }

    if (showDiagnosticsCenter) {
        DiagnosticsCenterDialog(
            client = client,
            repository = repository,
            engine = engine,
            captureUiSnapshot = {
                buildString {
                    appendLine("Tab=" + router.tab.name + "; TopRoute=" + (router.top?.javaClass?.simpleName ?: "none"))
                    appendLine("PlayerPresented=" + playerPresented + "; FeedVisible=" + feedVisible)
                    appendLine("FeedChannel=" + activeFeedChannel + "; Cards=" + feed.size + "; Loading=" + feedLoading +
                        "; SettledPage=" + pagerState.settledPage)
                    appendLine("FeedError=" + feedError.take(200))
                    val card = feed.getOrNull(pagerState.settledPage)
                    if (card != null) {
                        val scheme = card.coverUrl.substringBefore("://", if (card.coverUrl.isBlank()) "empty" else "other")
                        val host = runCatching { java.net.URL(card.coverUrl).host }.getOrDefault("")
                        val ext = card.coverUrl.substringBefore('?').substringAfterLast('.', "").take(8)
                        appendLine("SelectedCard id=" + card.id + "; title=" + card.title.take(40) +
                            "; eps=" + card.episodeCount + "; coverScheme=" + scheme +
                            "; coverHost=" + host + "; coverExt=" + ext)
                    } else appendLine("SelectedCard=none")
                    appendLine("PreloadedFeedDetails=" + preloadedFeedDetails.size +
                        "; ActivePrefetchJobs=" + feedPrefetchJobs.size)
                }
            },
            onDismiss = { showDiagnosticsCenter = false },
        )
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
