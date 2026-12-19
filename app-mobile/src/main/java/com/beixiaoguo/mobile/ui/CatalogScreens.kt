@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.beixiaoguo.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.HotBoard
import com.beixiaoguo.domain.LocalLibraryBackupIO
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.RankContentTab
import com.beixiaoguo.domain.RankedWork
import com.beixiaoguo.domain.ReleaseEntry
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.mobile.capturePlaybackSnapshotThenExport
import com.beixiaoguo.mobile.cast.TvHandoffResultRecord
import com.beixiaoguo.player.CorePlaybackEngine
import com.beixiaoguo.player.DecoderCapabilities
import com.beixiaoguo.player.PlaybackDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RankScreen(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onOpenSeries: (WorkCard) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var contentTabs by remember { mutableStateOf<List<RankContentTab>>(emptyList()) }
    var selectedContentId by rememberSaveable { mutableStateOf("") }
    var selectedGroupId by rememberSaveable { mutableStateOf("") }
    var rankReloadKey by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<RankedWork>>(emptyList()) }
    var nextOffset by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun loadTabs() {
        scope.launch {
            loading = true
            error = ""
            runCatching { repository.rankContentTabs() }
                .onSuccess { tabs ->
                    contentTabs = tabs
                    val pickedContent = tabs.firstOrNull { it.id == selectedContentId }
                        ?: tabs.firstOrNull { it.selected }
                        ?: tabs.firstOrNull()
                    if (pickedContent != null) {
                        selectedContentId = pickedContent.id
                        val pickedBoard = pickedContent.boards.firstOrNull { it.groupId == selectedGroupId }
                            ?: pickedContent.boards.firstOrNull { it.selected }
                            ?: pickedContent.boards.firstOrNull()
                        selectedGroupId = pickedBoard?.groupId.orEmpty()
                    }
                }
                .onFailure { error = it.message ?: "榜单加载失败" }
            loading = false
        }
    }

    LaunchedEffect(Unit) { if (contentTabs.isEmpty()) loadTabs() }

    LaunchedEffect(selectedGroupId, rankReloadKey) {
        if (selectedGroupId.isBlank()) return@LaunchedEffect
        loading = true
        error = ""
        rows = emptyList()
        nextOffset = 0
        hasMore = false
        loadMoreFailed = false
        runCatching { repository.rankRows(selectedGroupId, 0) }
            .onSuccess { page ->
                rows = page.items
                nextOffset = page.nextOffset
                hasMore = page.hasMore
            }
            .onFailure { error = it.message ?: "榜单内容加载失败" }
        loading = false
    }

    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, selectedGroupId, hasMore, nextOffset, loadMoreFailed) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.collect { (last, total) ->
            if (!loading && !loadingMore && !loadMoreFailed && hasMore && rows.isNotEmpty() && last >= total - 8) {
                loadingMore = true
                runCatching { repository.rankRows(selectedGroupId, nextOffset) }
                    .onSuccess { page ->
                        rows = (rows + page.items).distinctBy { it.card.hardKey }
                        nextOffset = page.nextOffset
                        hasMore = page.hasMore
                        error = ""
                        loadMoreFailed = false
                    }
                    .onFailure {
                        error = it.message ?: "榜单续页失败，请稍后重试"
                        loadMoreFailed = true
                    }
                loadingMore = false
            }
        }
    }

    val activeContent = contentTabs.firstOrNull { it.id == selectedContentId } ?: contentTabs.firstOrNull()
    val boards = activeContent?.boards.orEmpty()

    PageScaffold("排行榜") {
        PosterGrid(gridState) {
            if (contentTabs.isNotEmpty()) {
                fullLine("rank-controls") {
                    Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (contentTabs.size > 1) {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                contentTabs.forEachIndexed { idx, tab ->
                                    SegmentedButton(
                                        selected = tab.id == activeContent?.id,
                                        onClick = {
                                            selectedContentId = tab.id
                                            selectedGroupId = tab.boards.firstOrNull { it.selected }?.groupId
                                                ?: tab.boards.firstOrNull()?.groupId.orEmpty()
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, contentTabs.size),
                                        icon = {},
                                    ) { Text(tab.name, maxLines = 1) }
                                }
                            }
                        }
                        if (boards.isNotEmpty()) {
                            FilterChipRow(
                                selectedIndex = boards.indexOfFirst { it.groupId == selectedGroupId }.coerceAtLeast(0),
                                horizontalPadding = 0.dp,
                            ) {
                                items(boards, key = { it.groupId }) { b ->
                                    FilterChipPill(b.name, selected = b.groupId == selectedGroupId) {
                                        selectedGroupId = b.groupId
                                    }
                                }
                            }
                        }
                    }
                }
            }
            when {
                loading && rows.isEmpty() -> fullLine("loading") {
                    Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                error.isNotBlank() && rows.isEmpty() -> fullLine("err") {
                    ErrorView(error) { if (contentTabs.isEmpty()) loadTabs() else rankReloadKey++ }
                }
                rows.isEmpty() -> fullLine("empty") { EmptyView(Icons.Outlined.Theaters, "这个榜单暂时是空的") }
                else -> {
                    items(rows, key = { it.card.hardKey }) { item ->
                        DramaGridCard(
                            card = item.card,
                            subtitle = item.score.ifBlank { if (item.card.episodeCount > 0) "${item.card.episodeCount} 集" else "" },
                            rank = item.rank,
                            isFavorite = item.card.hardKey in favoriteKeys,
                            onClick = { onOpenSeries(item.card) },
                            onToggleFavorite = { onToggleFavorite(item.card) },
                        )
                    }
                    if (loadMoreFailed) {
                        fullLine("more-error") {
                            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(error.ifBlank { "榜单续页失败" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { error = ""; loadMoreFailed = false }) { Text("重试续页") }
                            }
                        }
                    }
                    if (loadingMore) {
                        fullLine("more") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(26.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NewReleasesScreen(
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onOpenSeries: (WorkCard) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var entries by remember { mutableStateOf<List<ReleaseEntry>>(emptyList()) }
    var dates by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedDate by rememberSaveable { mutableStateOf("") }
    var cursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadMoreFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun load(date: String, reset: Boolean) {
        if (loading) return
        scope.launch {
            loading = true
            error = ""
            if (reset) loadMoreFailed = false
            runCatching { repository.newReleasePage(date, if (reset) "" else cursor) }
                .onSuccess { page ->
                    entries = if (reset) page.items else (entries + page.items).distinctBy { it.card.hardKey }
                    if (dates.isEmpty() && page.dates.isNotEmpty()) dates = page.dates
                    if (selectedDate.isBlank()) selectedDate = page.date
                    cursor = page.cursor
                    hasMore = page.hasMore && page.cursor.isNotBlank()
                    loadMoreFailed = false
                }
                .onFailure {
                    error = it.message ?: "新剧日历加载失败"
                    if (!reset) loadMoreFailed = true
                }
            loading = false
        }
    }

    LaunchedEffect(Unit) { if (entries.isEmpty()) load(selectedDate, true) }

    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, hasMore, selectedDate, cursor, loadMoreFailed) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.collect { (last, total) ->
            if (!loading && !loadMoreFailed && hasMore && entries.isNotEmpty() && last >= total - 8) {
                load(selectedDate, false)
            }
        }
    }

    PageScaffold("新剧上线") {
        PosterGrid(gridState) {
            if (dates.isNotEmpty()) {
                fullLine("dates") {
                    FilterChipRow(
                        selectedIndex = dates.indexOf(selectedDate).coerceAtLeast(0),
                        horizontalPadding = 0.dp,
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        items(dates.take(15), key = { it }) { d ->
                            FilterChipPill(formatReleaseDayLabel(d), selected = d == selectedDate) {
                                selectedDate = d
                                cursor = ""
                                entries = emptyList()
                                loadMoreFailed = false
                                load(d, true)
                            }
                        }
                    }
                }
            }
            when {
                loading && entries.isEmpty() -> fullLine("loading") {
                    Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                error.isNotBlank() && entries.isEmpty() -> fullLine("err") {
                    ErrorView(error) { load(selectedDate, true) }
                }
                entries.isEmpty() -> fullLine("empty") { EmptyView(Icons.Outlined.Theaters, "这一天没有新剧") }
                else -> {
                    items(entries, key = { it.card.hardKey }) { entry ->
                        val sub = when {
                            !entry.online && entry.note.isNotBlank() -> entry.note
                            !entry.online && entry.publishAt.isNotBlank() -> entry.publishAt
                            entry.heat.isNotBlank() -> entry.heat
                            entry.card.episodeCount > 0 -> "${entry.card.episodeCount} 集"
                            else -> if (entry.online) "已上线" else "待上线"
                        }
                        DramaGridCard(
                            card = entry.card,
                            subtitle = sub,
                            isFavorite = entry.card.hardKey in favoriteKeys,
                            onClick = { onOpenSeries(entry.card) },
                            onToggleFavorite = { onToggleFavorite(entry.card) },
                        )
                    }
                    if (loadMoreFailed) {
                        fullLine("more-error") {
                            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(error.ifBlank { "新剧续页失败" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { error = ""; loadMoreFailed = false }) { Text("重试续页") }
                            }
                        }
                    }
                    if (loading && entries.isNotEmpty()) {
                        fullLine("more") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(26.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    router: AppRouter,
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onOpenSeries: (WorkCard) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val favoriteKeys = remember(libraryRevision) { library.favorites().map { it.hardKey }.toSet() }
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var hotBoards by remember { mutableStateOf<List<HotBoard>>(emptyList()) }
    var hotKeywords by remember { mutableStateOf<List<String>>(emptyList()) }
    var hotLoading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var searchCursor by remember { mutableStateOf("") }
    var searchHasMore by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf("") }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var searchHistoryRevision by remember { mutableIntStateOf(0) }
    val searchHistoryWords = remember(libraryRevision, searchHistoryRevision) { library.searchHistory() }

    fun executeSearch(term: String, reset: Boolean = true) {
        val q = term.trim()
        if (q.isEmpty()) return
        if (!reset && searching) return

        if (reset) {
            searchJob?.cancel()
            searchGeneration += 1
            router.submitSearch(q)
            suggestions = emptyList()
            focusManager.clearFocus()
            results = emptyList()
            searchCursor = ""
            searchHasMore = false
        }

        val requestGeneration = searchGeneration
        val cursor = if (reset) "" else searchCursor
        searching = true
        searchJob = scope.launch {
            searchError = ""
            try {
                val page = repository.searchPage(q, cursor, 20)
                if (requestGeneration != searchGeneration) return@launch
                var pageItems = page.items
                var pageCursor = page.cursor
                var pageHasMore = page.hasMore
                if (reset && pageItems.isEmpty()) {
                    val collected = pageItems.toMutableList()
                    var attempts = 0
                    while (collected.isEmpty() && pageHasMore && pageCursor.isNotBlank() && attempts < 2) {
                        if (requestGeneration != searchGeneration) return@launch
                        val previousCursor = pageCursor
                        val next = repository.searchPage(q, previousCursor, 20)
                        collected.addAll(next.items)
                        pageCursor = next.cursor
                        pageHasMore = next.hasMore && pageCursor.isNotBlank() && pageCursor != previousCursor
                        attempts++
                    }
                    pageItems = collected.distinctBy { it.hardKey }
                }

                results = if (reset) pageItems else (results + pageItems).distinctBy { it.hardKey }
                searchCursor = pageCursor
                searchHasMore = pageHasMore

                if (pageItems.any { it.coverUrl.isBlank() }) {
                    val hydrated = repository.hydrateMissingCovers(pageItems)
                    if (requestGeneration == searchGeneration && hydrated.isNotEmpty()) {
                        results = results.map { hydrated[it.hardKey] ?: it }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (requestGeneration == searchGeneration) {
                    searchError = error.message ?: "搜索请求失败"
                }
            } finally {
                if (requestGeneration == searchGeneration) searching = false
            }
        }
    }

    LaunchedEffect(Unit) {
        hotLoading = true
        hotBoards = runCatching { repository.hotSearchBoards() }.getOrDefault(emptyList())
        if (hotBoards.isEmpty()) {
            hotKeywords = runCatching { repository.hotSearch() }.getOrDefault(emptyList())
        }
        hotLoading = false
        if (router.searchQuery.isNotBlank() && results.isEmpty()) {
            executeSearch(router.searchQuery, reset = true)
        }
    }

    LaunchedEffect(router.searchText) {
        val text = router.searchText
        if (text.isEmpty()) {
            searchJob?.cancel()
            searchGeneration += 1
            searching = false
            router.searchQuery = ""
            results = emptyList()
            searchError = ""
            suggestions = emptyList()
            return@LaunchedEffect
        }
        if (text == router.searchQuery) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(280)
        val nextSuggestions = runCatching { repository.suggestions(text) }.getOrDefault(emptyList())
        if (router.searchText == text && router.searchQuery != text) suggestions = nextSuggestions
    }

    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, searchHasMore, router.searchQuery, searchCursor) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.collect { (last, total) ->
            if (!searching && searchHasMore && results.isNotEmpty() && last >= total - 8) {
                executeSearch(router.searchQuery, reset = false)
            }
        }
    }

    Scaffold(
        topBar = {
            Row(
                Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapsuleSearchField(
                    value = router.searchText,
                    onValueChange = { router.searchText = it },
                    onSubmit = { executeSearch(router.searchText, reset = true) },
                    modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                )
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                suggestions.isNotEmpty() && router.searchText.isNotBlank() && router.searchText != router.searchQuery -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(suggestions, key = { it }) { item ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { executeSearch(item, reset = true) }
                                    .height(48.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(item, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                router.searchQuery.isEmpty() -> {
                    when {
                        hotLoading && hotBoards.isEmpty() && hotKeywords.isEmpty() -> CenterSpinner()
                        hotBoards.isNotEmpty() -> PosterGrid {
                            if (searchHistoryWords.isNotEmpty()) {
                                fullLine("search-history-header") {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { library.clearSearchHistory(); searchHistoryRevision++ }) { Text("清空") }
                                    }
                                }
                                fullLine("search-history-chips") {
                                    FilterChipRow(selectedIndex = 0, horizontalPadding = 0.dp) {
                                        items(searchHistoryWords.take(12), key = { it }) { word ->
                                            FilterChipPill(word, selected = false) { executeSearch(word, reset = true) }
                                        }
                                    }
                                }
                            }
                            hotBoards.forEachIndexed { bIdx, board ->
                                fullLine("hb-$bIdx") {
                                    Text(
                                        board.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 10.dp),
                                    )
                                }
                                itemsIndexed(board.items, key = { i, item -> "hb-$bIdx-$i-${item.card.hardKey}" }) { _, item ->
                                    DramaGridCard(
                                        card = item.card,
                                        subtitle = item.score.ifBlank { if (item.card.episodeCount > 0) "${item.card.episodeCount} 集" else "" },
                                        rank = item.rank,
                                        isFavorite = item.card.hardKey in favoriteKeys,
                                        onClick = { onOpenSeries(item.card) },
                                        onToggleFavorite = { onToggleFavorite(item.card) },
                                    )
                                }
                            }
                        }
                        else -> {
                            val historyWords = searchHistoryWords
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (historyWords.isNotEmpty()) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("搜索历史", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { library.clearSearchHistory(); searchHistoryRevision++ }) { Text("清空") }
                                    }
                                    FilterChipRow(selectedIndex = 0, horizontalPadding = 0.dp) {
                                        items(historyWords.take(12), key = { it }) { word ->
                                            FilterChipPill(word, selected = false) { executeSearch(word, reset = true) }
                                        }
                                    }
                                }
                                if (hotKeywords.isNotEmpty()) {
                                    Text("大家在搜", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        hotKeywords.take(20).forEachIndexed { idx, word ->
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable { executeSearch(word, reset = true) }
                                                    .padding(vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                RankBadge(idx + 1)
                                                Spacer(Modifier.width(12.dp))
                                                Text(word, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                } else {
                                    EmptyView(Icons.Outlined.Theaters, "输入剧名或关键词开始搜索")
                                }
                            }
                        }
                    }
                }
                searching && results.isEmpty() -> CenterSpinner()
                searchError.isNotBlank() && results.isEmpty() -> ErrorView(searchError) { executeSearch(router.searchQuery, reset = true) }
                results.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        EmptyView(Icons.Outlined.Theaters, "没有找到“${router.searchQuery}”相关的短剧", "换个关键词试试，或点击下方重新请求。")
                        OutlinedButton(onClick = { executeSearch(router.searchQuery, reset = true) }) { Text("重新搜索") }
                    }
                }
                else -> {
                    PosterGrid(gridState) {
                        items(results, key = { it.hardKey }) { card ->
                            DramaGridCard(
                                card = card,
                                isFavorite = card.hardKey in favoriteKeys,
                                onClick = { onOpenSeries(card) },
                                onToggleFavorite = { onToggleFavorite(card) },
                            )
                        }
                        if (searching) {
                            fullLine("more") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(26.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MineScreen(
    library: LocalLibraryStore,
    libraryRevision: Int,
    engine: CorePlaybackEngine,
    onOpenSeries: (WorkCard) -> Unit,
    onPlayDirect: (WorkCard) -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenPlaybackLab: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onRequestResetAnonymousDevice: () -> Unit = {},
    onOpenDiagnosticsCenter: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    receivingHandoff: Boolean = false,
    onToggleReceivingHandoff: (Boolean) -> Unit = {},
    receivingDiagnostics: Boolean = false,
    onToggleReceivingDiagnostics: (Boolean) -> Unit = {},
    onOpenDiagnosticsInbox: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val watched = remember(libraryRevision) { library.history().take(30) }
    val followUps = remember(libraryRevision) { library.followUps() }
    val saved = remember(libraryRevision) { library.favorites() }
    val favoriteKeys = remember(saved) { saved.map { it.hardKey }.toSet() }
    val lastTvHandoff by remember(context) { TvHandoffResultRecord.observe(context) }.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showDecoderDialog by remember { mutableStateOf(false) }
    var decoderReport by remember { mutableStateOf("") }
    var exportStatus by remember { mutableStateOf("") }
    var exportBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf("") }
    var backupBusy by remember { mutableStateOf(false) }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            backupStatus = "正在导出本地片单与进度…"
            scope.launch {
                val result = runCatching { LocalLibraryBackupIO.exportToUri(context, uri, library) }
                backupBusy = false
                backupStatus = result.fold({ "备份已保存。" }, { "备份导出失败：" + (it.message ?: it.javaClass.simpleName) })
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
                    backupStatus = "备份合并完成：收藏 +" + summary.favoritesAdded + "、追更 +" + summary.followUpsAdded +
                        "、历史 +" + summary.historyAdded + "、搜索词 +" + summary.searchTermsAdded +
                        "、进度更新 " + summary.progressUpdated + " 条。"
                    onRefreshLibrary()
                }.onFailure {
                    backupStatus = "备份导入失败：" + (it.message ?: it.javaClass.simpleName)
                }
            }
        }
    }

    PageScaffold(
        title = "我的",
        actions = {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("诊断中心（一键体检 / 精简导出）") },
                        onClick = { menuExpanded = false; onOpenDiagnosticsCenter() },
                    )
                    DropdownMenuItem(
                        text = { Text("播放实验室") },
                        onClick = { menuExpanded = false; onOpenPlaybackLab() },
                    )
                    DropdownMenuItem(
                        text = { Text("立即更新") },
                        onClick = { menuExpanded = false; onCheckUpdates() },
                    )
                    DropdownMenuItem(
                        text = { Text("更换匿名设备") },
                        onClick = { menuExpanded = false; onRequestResetAnonymousDevice() },
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("接力播放接收", modifier = Modifier.weight(1f))
                                Switch(checked = receivingHandoff, onCheckedChange = null)
                            }
                        },
                        onClick = { menuExpanded = false; onToggleReceivingHandoff(!receivingHandoff) },
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("诊断接收", modifier = Modifier.weight(1f))
                                Switch(checked = receivingDiagnostics, onCheckedChange = null)
                            }
                        },
                        onClick = { menuExpanded = false; onToggleReceivingDiagnostics(!receivingDiagnostics) },
                    )
                    DropdownMenuItem(
                        text = { Text("诊断收件箱") },
                        onClick = { menuExpanded = false; onOpenDiagnosticsInbox() },
                    )
                    DropdownMenuItem(
                        text = { Text("关于贝小果") },
                        onClick = { menuExpanded = false; onOpenAbout() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (backupBusy) "正在备份…" else "导出本地片单与进度") },
                        enabled = !backupBusy,
                        onClick = { menuExpanded = false; backupExportLauncher.launch("beixiaoguo-library-backup.json") },
                    )
                    DropdownMenuItem(
                        text = { Text(if (backupBusy) "正在备份…" else "导入本地片单与进度") },
                        enabled = !backupBusy,
                        onClick = { menuExpanded = false; backupImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("检测本机视频解码器") },
                        onClick = {
                            menuExpanded = false
                            decoderReport = DecoderCapabilities.report()
                            showDecoderDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (exportBusy) "正在导出 DEBUG TXT…" else "导出完整 DEBUG TXT") },
                        enabled = !exportBusy,
                        onClick = {
                            menuExpanded = false
                            exportBusy = true
                            exportStatus = "正在收集日志并写入 Downloads…"
                            scope.launch {
                                val result = runCatching {
                                    capturePlaybackSnapshotThenExport(
                                        snapshotDispatcher = Dispatchers.Main.immediate,
                                        captureSnapshot = engine::diagnosticsSnapshot,
                                    ) { snapshot ->
                                        PlaybackDiagnostics.exportToDownloads(context, snapshot)
                                    }
                                }
                                exportBusy = false
                                exportStatus = result.fold(
                                    { if (it.publicDownloads) "已导出：${it.displayLocation}" else "已保存到应用目录：${it.displayLocation}" },
                                    { "导出失败：${it.message ?: it.javaClass.simpleName}" },
                                )
                            }
                        },
                    )
                }
            }
        },
    ) {
        PosterGrid {
            if (backupStatus.isNotBlank()) {
                fullLine("library-backup-status") {
                    Text(backupStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            if (exportStatus.isNotBlank()) {
                fullLine("export-status") {
                    Text(
                        exportStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            lastTvHandoff?.let { result ->
                fullLine("tv-handoff-status") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("最近一次设备接力", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                result.success -> "接力成功 · 目标设备已确认"
                                result.outcomeUnknown -> "接力状态未知 · 尚未收到确认"
                                else -> "接力未成功"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (result.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("${result.deviceName} · 第 ${result.episode} 集 · ${result.seriesId}", style = MaterialTheme.typography.bodySmall)
                        if (result.message.isNotBlank()) Text(result.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (watched.isNotEmpty()) {
                fullLine("watched-title") {
                    Text("最近观看", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
                fullLine("watched-row") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        items(watched, key = { it.hardKey }) { card ->
                            val prog = remember(card.hardKey, libraryRevision) { library.progress(card) }
                            HistoryWatchCard(
                                card = card,
                                episodeLabel = prog?.let { "看到第 ${it.episodeIndex + 1} 集" } ?: "最近观看",
                                onClick = { onOpenSeries(card) },
                                onContinue = { onPlayDirect(card) },
                                onRemove = { library.removeHistory(card); onRefreshLibrary() },
                            )
                        }
                    }
                }
            }
            fullLine("follow-title") {
                Text("追更预约（${followUps.size}）", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            }
            if (followUps.isEmpty()) {
                fullLine("follow-empty") {
                    Text(
                        "在剧集详情页或推荐页点「追更」即可关注剧集更新。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(followUps, key = { "fu-${it.hardKey}" }) { card ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        DramaGridCard(
                            card = card,
                            subtitle = if (card.episodeCount > 0) "共 ${card.episodeCount} 集 · 追更中" else "追更中",
                            isFavorite = card.hardKey in favoriteKeys,
                            onClick = { onOpenSeries(card) },
                            onToggleFavorite = { library.toggleFavorite(card); onRefreshLibrary() },
                        )
                        TextButton(
                            onClick = { library.toggleFollowUp(card); onRefreshLibrary() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("取消追更", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            fullLine("fav-title") {
                Text("收藏", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            }
            if (saved.isEmpty()) {
                fullLine("fav-empty") {
                    EmptyView(Icons.Outlined.StarOutline, "还没有收藏", "在剧集页点「收藏」，或长按海报就能存下来。")
                }
            } else {
                items(saved, key = { "fav-${it.hardKey}" }) { card ->
                    DramaGridCard(
                        card = card,
                        isFavorite = true,
                        onClick = { onOpenSeries(card) },
                        onToggleFavorite = { library.toggleFavorite(card); onRefreshLibrary() },
                    )
                }
            }
        }
    }

    if (showDecoderDialog) {
        AlertDialog(
            onDismissRequest = { showDecoderDialog = false },
            title = { Text("本机视频解码器 · Core Rust") },
            text = { Text(decoderReport, Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { showDecoderDialog = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun HistoryWatchCard(
    card: WorkCard,
    episodeLabel: String,
    onClick: () -> Unit,
    onContinue: () -> Unit,
    onRemove: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier
                .width(96.dp)
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    },
                ),
        ) {
            PosterFrame(card.coverUrl) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, end = 8.dp, bottom = 7.dp)
                        .fillMaxWidth(0.45f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(card.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(episodeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("继续播放") },
                leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                onClick = { menu = false; onContinue() },
            )
            DropdownMenuItem(
                text = { Text("从最近观看中移除", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; onRemove() },
            )
        }
    }
}
