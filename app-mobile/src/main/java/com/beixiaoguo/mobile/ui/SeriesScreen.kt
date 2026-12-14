@file:OptIn(ExperimentalMaterial3Api::class)

package com.beixiaoguo.mobile.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.Episode
import com.beixiaoguo.domain.LocalLibraryStore
import com.beixiaoguo.domain.WorkCard
import com.beixiaoguo.domain.WorkDetail
import kotlinx.coroutines.launch

private const val EPISODES_PER_PART = 100

private fun seasonDisplayLabel(index: Int): String = when (index + 1) {
    1 -> "第一季"
    2 -> "第二季"
    3 -> "第三季"
    4 -> "第四季"
    5 -> "第五季"
    6 -> "第六季"
    7 -> "第七季"
    8 -> "第八季"
    9 -> "第九季"
    10 -> "第十季"
    else -> "第${index + 1}季"
}

@Composable
fun SeriesScreen(
    card: WorkCard,
    repository: CoreCatalogRepository,
    library: LocalLibraryStore,
    libraryRevision: Int,
    onBack: () -> Unit,
    onPlayEpisode: (WorkDetail, Int, Long) -> Unit,
    onToggleFavorite: (WorkCard) -> Unit,
    onToggleFollowUp: (WorkCard) -> Unit,
    onOpenSeason: (WorkCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var detail by remember(card.hardKey) { mutableStateOf<WorkDetail?>(null) }
    var loading by remember(card.hardKey) { mutableStateOf(true) }
    var error by remember(card.hardKey) { mutableStateOf("") }
    var seasons by remember(card.hardKey) { mutableStateOf<List<WorkCard>>(emptyList()) }
    var part by rememberSaveable(card.hardKey) { mutableIntStateOf(0) }

    fun load() {
        scope.launch {
            loading = true
            error = ""
            runCatching { repository.detail(card) }
                .onSuccess { detail = it }
                .onFailure { error = it.message ?: "剧集详情加载失败" }
            loading = false
        }
    }

    LaunchedEffect(card.hardKey) { load() }
    LaunchedEffect(card.hardKey) { seasons = repository.seriesSeasons(card) }

    val loaded = detail
    if (loaded == null) {
        Scaffold(topBar = { BackTopBar(card.title, onBack) }) { padding ->
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loading) CenterSpinner() else ErrorView(error.ifBlank { "加载失败" }, ::load)
            }
        }
        return
    }

    val wide = isWideScreen()
    val scroll = rememberScrollState()
    val threshold = with(LocalDensity.current) { (if (wide) 260 else 170).dp.toPx() }
    val titleInBar by remember(threshold) { derivedStateOf { scroll.value > threshold } }
    val progress = remember(loaded.card.hardKey, libraryRevision) { library.progress(loaded.card) }
    val watched = remember(loaded.card.hardKey, libraryRevision) { library.watchedEpisodeIndices(loaded.card) }
    val isFav = remember(loaded.card.hardKey, libraryRevision) { library.isFavorite(loaded.card) }
    val isFollowing = remember(loaded.card.hardKey, libraryRevision) { library.isFollowing(loaded.card) }

    val resumeIdx = (progress?.episodeIndex ?: 0).coerceIn(0, (loaded.episodes.size - 1).coerceAtLeast(0))
    val resumePos = ((progress?.positionMs ?: 0L) - 3_000L).coerceAtLeast(0L)
    val playLabel = if (progress != null) "继续看第 ${resumeIdx + 1} 集" else "播放第 1 集"

    val total = loaded.episodes.size
    val parts = remember(total) {
        if (total <= EPISODES_PER_PART) emptyList()
        else (0 until total step EPISODES_PER_PART).map { lo -> "${lo + 1}–${minOf(total, lo + EPISODES_PER_PART)}" }
    }
    val safePart = part.coerceIn(0, (parts.size - 1).coerceAtLeast(0))
    val visibleEpisodes = remember(loaded.episodes, safePart) {
        if (total == 0) emptyList()
        else loaded.episodes.subList(safePart * EPISODES_PER_PART, minOf(total, (safePart + 1) * EPISODES_PER_PART))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            // Hero with blurred cover backdrop.
            Box(Modifier.fillMaxWidth()) {
                val bg = MaterialTheme.colorScheme.background
                Box(Modifier.matchParentSize().background(bg)) {
                    if (loaded.card.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = loaded.card.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(0.55f)
                                .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(24.dp) else Modifier),
                        )
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.1f to bg.copy(alpha = 0.15f), 0.97f to bg)))
                }
                Column {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Spacer(Modifier.height(64.dp))
                    Row(
                        Modifier
                            .padding(horizontal = if (wide) 44.dp else 16.dp)
                            .padding(top = if (wide) 12.dp else 4.dp, bottom = if (wide) 30.dp else 18.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(if (wide) 32.dp else 16.dp),
                    ) {
                        PosterFrame(
                            loaded.card.coverUrl,
                            Modifier.width(if (wide) 200.dp else 118.dp).shadow(8.dp, MaterialTheme.shapes.medium, clip = false),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 6.dp)) {
                            Text(
                                loaded.card.title,
                                style = if (wide) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "全 ${loaded.card.episodeCount.coerceAtLeast(loaded.episodes.size)} 集",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (wide) {
                                Box(Modifier.widthIn(max = 640.dp)) { ExpandableSynopsis(loaded.synopsis) }
                                Spacer(Modifier.height(8.dp))
                                SeriesActionButtons(
                                    hasEpisodes = loaded.episodes.isNotEmpty(),
                                    playLabel = playLabel,
                                    isFav = isFav,
                                    isFollowing = isFollowing,
                                    wide = true,
                                    onPlay = { onPlayEpisode(loaded, resumeIdx, resumePos) },
                                    onFav = { onToggleFavorite(loaded.card) },
                                    onFollow = { onToggleFollowUp(loaded.card) },
                                )
                            }
                        }
                    }
                }
            }

            if (!wide) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ExpandableSynopsis(loaded.synopsis)
                    SeriesActionButtons(
                        hasEpisodes = loaded.episodes.isNotEmpty(),
                        playLabel = playLabel,
                        isFav = isFav,
                        isFollowing = isFollowing,
                        wide = false,
                        onPlay = { onPlayEpisode(loaded, resumeIdx, resumePos) },
                        onFav = { onToggleFavorite(loaded.card) },
                        onFollow = { onToggleFollowUp(loaded.card) },
                    )
                }
            }

            val side = if (wide) 44.dp else 16.dp
            Column(
                Modifier.padding(horizontal = side).padding(top = 10.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (seasons.size > 1) {
                    Text("其他季", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        seasons.forEachIndexed { seasonIndex, season ->
                            val selectedSeason = season.id == loaded.card.id
                            val label = seasonDisplayLabel(seasonIndex)
                            if (selectedSeason) Button(onClick = {}, enabled = false) { Text(label) }
                            else OutlinedButton(onClick = { onOpenSeason(season) }, enabled = season.episodeCount != 0) { Text(label) }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("选集", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text("共 $total 集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    EpisodePartPicker(parts, safePart, wide) { part = it }
                }
                if (visibleEpisodes.isEmpty()) {
                    Text("暂时没有可看的剧集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    CompactEpisodeGrid(
                        episodes = visibleEpisodes,
                        currentIndex = progress?.episodeIndex ?: -1,
                        watchedIndices = watched,
                        minWidth = if (wide) 56.dp else 50.dp,
                    ) { ep -> onPlayEpisode(loaded, ep.index, 0L) }
                }
            }
        }

        TopAppBar(
            title = {
                AnimatedVisibility(titleInBar, enter = fadeIn(), exit = fadeOut()) {
                    Text(loaded.card.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回") }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (titleInBar) MaterialTheme.colorScheme.background else Color.Transparent,
            ),
        )
    }
}

@Composable
private fun ExpandableSynopsis(synopsis: String) {
    if (synopsis.isBlank()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        synopsis,
        style = MaterialTheme.typography.bodyMedium,
        lineHeight = 22.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
        maxLines = if (expanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .animateContentSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = !expanded },
    )
}

@Composable
private fun SeriesActionButtons(
    hasEpisodes: Boolean,
    playLabel: String,
    isFav: Boolean,
    isFollowing: Boolean,
    wide: Boolean,
    onPlay: () -> Unit,
    onFav: () -> Unit,
    onFollow: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasEpisodes) {
                Button(onClick = onPlay, modifier = (if (wide) Modifier else Modifier.weight(1f)).height(48.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(playLabel, fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(onClick = onFav, modifier = Modifier.height(48.dp)) {
                Icon(if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isFav) "已收藏" else "收藏", fontWeight = FontWeight.SemiBold)
            }
        }
        OutlinedButton(onClick = onFollow, modifier = (if (wide) Modifier else Modifier.fillMaxWidth()).height(48.dp)) {
            Icon(if (isFollowing) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(if (isFollowing) "已追更 · 上新后提醒" else "追更（上新后提醒）", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun EpisodePartPicker(parts: List<String>, selected: Int, wide: Boolean, onSelect: (Int) -> Unit) {
    if (parts.size <= 1) return
    val current = selected.coerceIn(0, parts.lastIndex)
    if (parts.size <= (if (wide) 6 else 3)) {
        SingleChoiceSegmentedButtonRow {
            parts.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = current == i,
                    onClick = { onSelect(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, parts.size),
                    icon = {},
                ) { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
            }
        }
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(parts[current])
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            parts.forEachIndexed { i, label ->
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = { if (i == current) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = { onSelect(i); open = false },
                )
            }
        }
    }
}

@Composable
fun CompactEpisodeGrid(
    episodes: List<Episode>,
    currentIndex: Int,
    watchedIndices: Set<Int>,
    minWidth: Dp,
    onSelect: (Episode) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 8.dp
        val columns = ((maxWidth + spacing) / (minWidth + spacing)).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            for (row in episodes.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    for (ep in row) {
                        EpisodeTile(
                            episode = ep,
                            current = ep.index == currentIndex,
                            watched = ep.index in watchedIndices,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(ep) },
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun EpisodeTile(
    episode: Episode,
    current: Boolean,
    watched: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val playable = episode.playable || !episode.playabilityKnown
    val fg = when {
        current -> c.onPrimary
        watched -> c.onSurfaceVariant
        else -> c.onSurface
    }
    Box(
        modifier
            .alpha(if (playable) 1f else 0.45f)
            .height(40.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (current) c.primary else c.onSurface.copy(alpha = 0.07f))
            .clickable(enabled = playable, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (playable) {
            Text("${episode.index + 1}", color = fg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        } else {
            Icon(Icons.Filled.Lock, contentDescription = "暂不可播", tint = fg, modifier = Modifier.size(14.dp))
        }
        if (watched) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "已看过",
                tint = if (current) c.onPrimary else c.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(10.dp),
            )
        }
    }
}
