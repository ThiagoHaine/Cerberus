package app.gamenative.ui.screen.catalogue

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import app.gamenative.R
import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.CatalogueGame
import app.gamenative.explore.DiscoveryLane
import app.gamenative.explore.ExploreCatalog
import app.gamenative.explore.ExploreFilters
import app.gamenative.explore.ExploreQueryPlanner
import app.gamenative.explore.ExploreServices
import app.gamenative.explore.ExploreSession
import app.gamenative.explore.ExploreStrategy
import app.gamenative.explore.SourceFilterMode
import app.gamenative.explore.SteamTag
import app.gamenative.explore.libraryFacts
import app.gamenative.library.LibraryGame
import app.gamenative.sources.DownloadSource
import app.gamenative.ui.screen.cerberus.CerberusEmptyState
import app.gamenative.ui.screen.cerberus.CerberusErrorState
import app.gamenative.ui.screen.cerberus.CerberusFilterChip
import app.gamenative.ui.screen.cerberus.CerberusNoticeBanner
import app.gamenative.ui.screen.cerberus.CerberusPosterCard
import app.gamenative.ui.screen.cerberus.CerberusSearchField
import app.gamenative.ui.screen.cerberus.CerberusSecondaryButton
import app.gamenative.ui.screen.cerberus.CerberusSectionHeader
import app.gamenative.ui.screen.cerberus.CerberusTokens
import app.gamenative.ui.screen.cerberus.cerberusFocusRing
import app.gamenative.ui.screen.cerberus.cerberusSourceAvailable
import app.gamenative.ui.screen.cerberus.steamCoverExtras
import app.gamenative.ui.screen.cerberus.steamHeaderArtwork
import app.gamenative.ui.screen.cerberus.steamPortraitCoverUrl
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExplorePane(
    visible: Boolean,
    libraryGames: List<LibraryGame>,
    onOpenGame: (CatalogueGame) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val services = remember { ExploreServices.get(context) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable(stateSaver = filtersSaver) { mutableStateOf(ExploreFilters()) }
    var request by remember { mutableIntStateOf(0) }
    var debounce by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var games by remember { mutableStateOf<List<CatalogueGame>>(emptyList()) }
    var sections by remember { mutableStateOf<List<app.gamenative.explore.DiscoverySection>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var total by remember { mutableStateOf<Int?>(null) }
    var sourcesMissing by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var seeAll by remember { mutableStateOf<DiscoveryLane?>(null) }
    var seeCursor by remember { mutableStateOf(0) }
    var sourceRows by remember { mutableStateOf<List<DownloadSource>>(emptyList()) }
    var counts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var tags by remember { mutableStateOf<List<SteamTag>>(emptyList()) }
    var onSource by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val session = remember { ExploreSession() }
    val gridState = rememberLazyGridState()
    val discoveryState = rememberLazyListState()
    val strategy = ExploreQueryPlanner.plan(ExploreQueryPlanner.normalized(filters.copy(query = query)))
    val showingDiscovery = strategy == ExploreStrategy.DISCOVERY && seeAll == null

    fun ask(immediate: Boolean) {
        debounce = !immediate
        request++
    }

    LaunchedEffect(Unit) {
        services.sources.observe().collect { sourceRows = it }
    }

    LaunchedEffect(sourceRows) {
        val active = sourceRows.filter { it.enabled }.map { it.id }.toSet()
        counts = runCatching { withContext(Dispatchers.IO) { services.sources.steamLinkCounts() } }.getOrDefault(emptyMap())
        onSource = runCatching {
            withContext(Dispatchers.IO) { services.sources.steamLinks(active).mapNotNull { it.catalogueIdentity.removePrefix("steam:").toIntOrNull() }.toSet() }
        }.getOrDefault(emptySet())
        if (filters.sourceMode == SourceFilterMode.SELECTED_SOURCES) {
            val gone = filters.sourceIds - active
            if (gone.isNotEmpty()) {
                filters = filters.copy(sourceIds = filters.sourceIds - gone)
                notice = context.getString(R.string.explore_source_gone)
                ask(immediate = true)
            }
        }
    }

    LaunchedEffect(sheet) {
        if (sheet && tags.isEmpty()) {
            tags = runCatching {
                withContext(Dispatchers.IO) { services.tags.load(app.gamenative.catalogue.SteamLanguages.code()) }
            }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(request) {
        if (debounce) delay(400)
        val activeIds = sourceRows.filter { it.enabled }.map { it.id }.toSet()
        val normalized = ExploreQueryPlanner.normalized(filters.copy(query = query))
        if (normalized.sort != filters.sort) filters = filters.copy(sort = normalized.sort)
        val planned = ExploreQueryPlanner.plan(normalized)
        loading = true
        error = null
        partial = false
        offline = false
        sourcesMissing = false
        if (planned == ExploreStrategy.DISCOVERY && seeAll == null) {
            val cached = withContext(Dispatchers.IO) { services.discovery.cached() }
            if (cached.isNotEmpty()) {
                sections = cached
                loading = false
            }
            val fresh = runCatching { withContext(Dispatchers.IO) { services.discovery.refresh() } }
            fresh.onSuccess { loaded -> if (loaded.isNotEmpty()) sections = loaded }
            fresh.onFailure { failure ->
                if (sections.isEmpty()) error = failure.message
            }
            games = emptyList()
            hasMore = false
            total = null
            loading = false
            return@LaunchedEffect
        }
        val lane = seeAll
        try {
            val outcome = withContext(Dispatchers.IO) {
                val facts = libraryFacts(libraryGames)
                if (lane != null && planned == ExploreStrategy.DISCOVERY) {
                    session.clear()
                    if (lane == DiscoveryLane.MOST_PLAYED) {
                        val page = services.catalogue.mostPlayed(null)
                        ExploreResult(page.games, page.nextCursor != null, false, false, false, null)
                    } else {
                        val page = services.discovery.page(lane, 0)
                        ExploreResult(page.games, SteamPageStep < page.total, false, false, false, page.total)
                    }
                } else {
                    session.clear()
                    val page = services.engine.load(normalized, session, reset = true, activeIds, facts)
                    ExploreResult(page.games, page.hasMore, page.partial, page.offline, page.sourcesMissing, page.total)
                }
            }
            if (lane != null && lane != DiscoveryLane.MOST_PLAYED) seeCursor = SteamPageStep
            if (lane == DiscoveryLane.MOST_PLAYED) seeCursor = outcome.games.size
            games = outcome.games
            hasMore = outcome.hasMore
            partial = outcome.partial
            offline = outcome.offline
            sourcesMissing = outcome.sourcesMissing
            total = outcome.total
        } catch (rate: CatalogueException.RateLimited) {
            error = context.getString(R.string.explore_rate_limit)
        } catch (_: IOException) {
            error = context.getString(R.string.catalogue_most_played_empty)
        } catch (failure: Exception) {
            error = failure.message
        } finally {
            loading = false
        }
    }

    suspend fun appendPage() {
        if (loadingMore) return
        loadingMore = true
        try {
            val lane = seeAll
            val start = seeCursor
            val activeIds = sourceRows.filter { it.enabled }.map { it.id }.toSet()
            val more = withContext(Dispatchers.IO) {
                if (lane != null && ExploreQueryPlanner.plan(filters.copy(query = query)) == ExploreStrategy.DISCOVERY) {
                    if (lane == DiscoveryLane.MOST_PLAYED) {
                        val page = services.catalogue.mostPlayed(start.toString())
                        Triple(page.games, page.nextCursor != null, false)
                    } else {
                        val page = services.discovery.page(lane, start)
                        Triple(page.games, start + SteamPageStep < page.total, false)
                    }
                } else {
                    val page = services.engine.load(filters.copy(query = query), session, false, activeIds, libraryFacts(libraryGames))
                    Triple(page.games, page.hasMore, page.partial)
                }
            }
            if (lane != null && lane != DiscoveryLane.MOST_PLAYED) seeCursor = start + SteamPageStep
            if (lane == DiscoveryLane.MOST_PLAYED) seeCursor = games.size + more.first.size
            games = (games + more.first).distinctBy { it.appId }
            hasMore = more.second
            partial = more.third
        } catch (failure: Exception) {
            error = failure.message
        } finally {
            loadingMore = false
        }
    }

    if (!visible) return

    BackHandler(enabled = seeAll != null) { seeAll = null }

    if (sheet) {
        ExploreFilterSheet(
            applied = filters.copy(query = query),
            sources = sourceRows,
            counts = counts,
            extraTags = tags,
            onDismiss = { sheet = false },
            onApply = { next ->
                sheet = false
                seeAll = null
                filters = next.copy(query = query)
                ask(immediate = true)
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
        ) {
            CerberusSearchField(
                value = query,
                onValueChange = {
                    query = it
                    seeAll = null
                    ask(immediate = false)
                },
                placeholder = stringResource(R.string.catalogue_search_hint),
                onSearch = { ask(immediate = true) },
                modifier = Modifier.weight(1f),
            )
            val activeFilters = filters.activeCount()
            BadgedBox(
                badge = {
                    if (activeFilters > 0) {
                        Badge(
                            containerColor = CerberusTokens.accent,
                            contentColor = CerberusTokens.onAccent,
                        ) {
                            Text(activeFilters.toString())
                        }
                    }
                },
            ) {
                ExploreIconButton(
                    icon = Icons.Rounded.Tune,
                    description = if (activeFilters > 0) {
                        stringResource(R.string.explore_filters_count, activeFilters)
                    } else {
                        stringResource(R.string.explore_filters)
                    },
                    onClick = { sheet = true },
                )
            }
            ExploreIconButton(
                icon = Icons.Rounded.Search,
                description = stringResource(R.string.catalogue_search),
                onClick = { ask(immediate = true) },
            )
        }
        if (!showingDiscovery) {
            val chips = filterChips(filters, sourceRows, tags)
            if (chips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                    chips.forEach { chip ->
                        CerberusFilterChip(label = chip.label, selected = true, onClick = {
                            filters = chip.clear(filters)
                            seeAll = null
                            ask(immediate = true)
                        })
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm), verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                sortChoices(filters.copy(query = query)).forEach { sort ->
                    CerberusFilterChip(label = sortLabel(sort), selected = filters.sort == sort, onClick = {
                        filters = filters.copy(sort = sort)
                        seeAll = null
                        ask(immediate = true)
                    })
                }
            }
            val count = when {
                total != null -> stringResource(R.string.explore_loaded_of, games.size, total!!)
                games.isNotEmpty() -> stringResource(R.string.explore_loaded, games.size)
                else -> null
            }
            if (count != null) {
                Text(count, style = MaterialTheme.typography.labelMedium, color = CerberusTokens.textMuted)
            }
        }
        notice?.let {
            CerberusNoticeBanner(message = it, onDismiss = { notice = null })
        }
        if (offline) {
            CerberusNoticeBanner(message = stringResource(R.string.explore_offline), onDismiss = { offline = false })
        }
        error?.let {
            CerberusErrorState(message = it, onRetry = { ask(immediate = true) })
        }
        when {
            loading && games.isEmpty() && sections.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth())
            showingDiscovery -> DiscoveryList(
                sections = sections,
                onSource = onSource,
                libraryGames = libraryGames,
                listState = discoveryState,
                onOpen = onOpenGame,
                onSeeAll = { lane ->
                    seeAll = lane
                    ask(immediate = true)
                },
                modifier = Modifier.weight(1f),
            )
            games.isEmpty() && !loading -> EmptyFilters(
                sourcesMissing = sourcesMissing,
                partial = partial,
                onClear = {
                    query = ""
                    filters = ExploreFilters()
                    seeAll = null
                    ask(immediate = true)
                },
                onChange = { sheet = true },
                onDropSource = {
                    filters = filters.copy(sourceMode = SourceFilterMode.ALL_CATALOG, sourceIds = emptySet())
                    ask(immediate = true)
                },
                onContinue = {
                    scope.launch { appendPage() }
                },
                modifier = Modifier.weight(1f),
            )
            else -> ResultGrid(
                games = games,
                onSource = onSource,
                libraryGames = libraryGames,
                gridState = gridState,
                hasMore = hasMore,
                loadingMore = loadingMore,
                partial = partial,
                onOpen = onOpenGame,
                onMore = { scope.launch { appendPage() } },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private data class ExploreResult(
    val games: List<CatalogueGame>,
    val hasMore: Boolean,
    val partial: Boolean,
    val offline: Boolean,
    val sourcesMissing: Boolean,
    val total: Int?,
)

private data class FilterChipModel(val label: String, val clear: (ExploreFilters) -> ExploreFilters)

@Composable
private fun filterChips(filters: ExploreFilters, sources: List<DownloadSource>, tags: List<SteamTag>): List<FilterChipModel> {
    val chips = mutableListOf<FilterChipModel>()
    filters.optionKeys.forEach { key ->
        val option = ExploreCatalog.find(key) ?: return@forEach
        chips += FilterChipModel(stringResource(option.label)) { current -> current.copy(optionKeys = current.optionKeys - key) }
    }
    filters.extraTagIds.forEach { id ->
        val name = tags.firstOrNull { it.id == id }?.name ?: "#$id"
        chips += FilterChipModel(name) { current -> current.copy(extraTagIds = current.extraTagIds - id) }
    }
    if (filters.sourceMode == SourceFilterMode.ANY_ACTIVE_SOURCE) {
        chips += FilterChipModel(stringResource(R.string.explore_source_any)) { it.copy(sourceMode = SourceFilterMode.ALL_CATALOG) }
    }
    filters.sourceIds.forEach { id ->
        val name = sources.firstOrNull { it.id == id }?.name ?: id.toString()
        chips += FilterChipModel(name) { current ->
            val next = current.sourceIds - id
            current.copy(sourceIds = next, sourceMode = if (next.isEmpty()) SourceFilterMode.ALL_CATALOG else current.sourceMode)
        }
    }
    if (filters.installationStatus != app.gamenative.explore.InstallationStatusFilter.ALL) {
        val label = if (filters.installationStatus == app.gamenative.explore.InstallationStatusFilter.INSTALLED) {
            stringResource(R.string.explore_installed)
        } else {
            stringResource(R.string.explore_not_installed)
        }
        chips += FilterChipModel(label) { it.copy(installationStatus = app.gamenative.explore.InstallationStatusFilter.ALL) }
    }
    if (filters.libraryStatus != app.gamenative.explore.LibraryStatusFilter.ALL) {
        val label = if (filters.libraryStatus == app.gamenative.explore.LibraryStatusFilter.IN_LIBRARY) {
            stringResource(R.string.explore_in_library)
        } else {
            stringResource(R.string.explore_not_in_library)
        }
        chips += FilterChipModel(label) { it.copy(libraryStatus = app.gamenative.explore.LibraryStatusFilter.ALL) }
    }
    if (filters.compatibility != app.gamenative.explore.CompatibilityFilter.ALL) {
        chips += FilterChipModel(stringResource(R.string.explore_compat)) { it.copy(compatibility = app.gamenative.explore.CompatibilityFilter.ALL) }
    }
    filters.maxDownloadSizeBytes?.let {
        chips += FilterChipModel(stringResource(R.string.explore_size)) { current -> current.copy(maxDownloadSizeBytes = null) }
    }
    return chips
}

@Composable
private fun DiscoveryList(
    sections: List<app.gamenative.explore.DiscoverySection>,
    onSource: Set<Int>,
    libraryGames: List<LibraryGame>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onOpen: (CatalogueGame) -> Unit,
    onSeeAll: (DiscoveryLane) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (sections.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            CerberusEmptyState(
                title = stringResource(R.string.catalogue_most_played),
                body = stringResource(R.string.catalogue_most_played_empty),
                icon = Icons.Rounded.Explore,
            )
        }
        return
    }
    LazyColumn(state = listState, modifier = modifier, verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceLg)) {
        items(sections, key = { it.lane.name }) { section ->
            CerberusSectionHeader(title = laneTitle(section.lane), actionLabel = stringResource(R.string.explore_see_all), onAction = { onSeeAll(section.lane) })
            LazyRow(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd)) {
                items(section.games, key = { it.appId }) { game ->
                    Poster(game, onSource, libraryGames, onOpen, Modifier.width(114.dp))
                }
            }
        }
    }
}

@Composable
private fun ResultGrid(
    games: List<CatalogueGame>,
    onSource: Set<Int>,
    libraryGames: List<LibraryGame>,
    gridState: LazyGridState,
    hasMore: Boolean,
    loadingMore: Boolean,
    partial: Boolean,
    onOpen: (CatalogueGame) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 114.dp),
        state = gridState,
        modifier = modifier,
        contentPadding = PaddingValues(bottom = CerberusTokens.spaceXl),
        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        items(games, key = { it.appId }) { game ->
            Poster(game, onSource, libraryGames, onOpen, Modifier.fillMaxWidth())
        }
        if (hasMore || partial) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = CerberusTokens.spaceMd)) {
                    if (partial) {
                        Text(stringResource(R.string.explore_partial), color = CerberusTokens.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (loadingMore) {
                        CircularProgressIndicator(color = CerberusTokens.accentBright)
                    } else {
                        CerberusSecondaryButton(
                            text = stringResource(if (partial) R.string.explore_continue else R.string.catalogue_more),
                            onClick = onMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Poster(
    game: CatalogueGame,
    onSource: Set<Int>,
    libraryGames: List<LibraryGame>,
    onOpen: (CatalogueGame) -> Unit,
    modifier: Modifier,
) {
    val inLibrary = libraryGames.any { it.catalogueIdentity == game.identity }
    CerberusPosterCard(
        title = game.name,
        primaryCoverUrl = steamPortraitCoverUrl(game.identity, game.headerUrl),
        fallbackCoverUrl = game.headerUrl ?: steamHeaderArtwork(game.identity),
        extraCoverUrls = steamCoverExtras(game.identity, game.capsuleUrl, steamHeaderArtwork(game.identity)),
        subtitle = if (inLibrary) stringResource(R.string.catalogue_in_library) else null,
        badge = if (game.appId in onSource) cerberusSourceAvailable() else null,
        onClick = { onOpen(game) },
        modifier = modifier,
    )
}

@Composable
private fun EmptyFilters(
    sourcesMissing: Boolean,
    partial: Boolean,
    onClear: () -> Unit,
    onChange: () -> Unit,
    onDropSource: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
            CerberusEmptyState(
                title = if (partial) stringResource(R.string.explore_partial) else stringResource(R.string.explore_none_title),
                body = when {
                    sourcesMissing -> stringResource(R.string.explore_no_sources)
                    partial -> stringResource(R.string.explore_none_body)
                    else -> stringResource(R.string.explore_none_body)
                },
                icon = Icons.Rounded.Search,
            )
            if (partial) CerberusSecondaryButton(stringResource(R.string.explore_continue), onClick = onContinue)
            CerberusSecondaryButton(stringResource(R.string.explore_clear), onClick = onClear)
            CerberusSecondaryButton(stringResource(R.string.explore_change_filters), onClick = onChange)
            if (!sourcesMissing) CerberusSecondaryButton(stringResource(R.string.explore_remove_source), onClick = onDropSource)
        }
    }
}

@Composable
private fun laneTitle(lane: DiscoveryLane): String = stringResource(
    when (lane) {
        DiscoveryLane.TRENDING -> R.string.explore_trending
        DiscoveryLane.TOP_SELLERS -> R.string.explore_top_sellers
        DiscoveryLane.MOST_PLAYED -> R.string.catalogue_most_played
        DiscoveryLane.NEW_RELEASES -> R.string.explore_new_releases
        DiscoveryLane.TOP_RATED -> R.string.explore_top_rated
    },
)

@Composable
private fun ExploreIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(CerberusTokens.radiusMd)
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier
            .size(52.dp)
            .cerberusFocusRing(shape),
        shape = shape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = CerberusTokens.bgSurfaceHigh,
            contentColor = CerberusTokens.textPrimary,
        ),
    ) {
        Icon(icon, contentDescription = description)
    }
}

private val filtersSaver = androidx.compose.runtime.saveable.Saver<ExploreFilters, String>(
    save = { it.encode() },
    restore = { ExploreFilters.decode(it) },
)

private const val SteamPageStep = 25
