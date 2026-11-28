package app.gamenative.ui.model

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gamenative.BuildConfig
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.data.CommunityCompatibilityClassifier
import app.gamenative.data.FavoritesManager
import app.gamenative.data.FavoritesUtils
import app.gamenative.data.GameSource
import app.gamenative.data.LibraryItem
import app.gamenative.data.LibraryPlayHistory
import app.gamenative.db.dao.LibraryPlayHistoryDao
import app.gamenative.events.AndroidEvent
import app.gamenative.ui.data.LibraryState
import app.gamenative.ui.data.statsFor
import app.gamenative.ui.enums.AppFilter
import app.gamenative.ui.enums.LibraryTab
import app.gamenative.ui.enums.LibraryTab.Companion.next
import app.gamenative.ui.enums.LibraryTab.Companion.previous
import app.gamenative.ui.enums.SortOption
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.CustomGameImporter
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.DeviceGameStatsCache
import app.gamenative.utils.GameCompatibilityCache
import app.gamenative.utils.GameCompatibilityService
import app.gamenative.utils.GpuGameStatsCache
import app.gamenative.utils.HardwareUtils
import com.winlator.core.GPUInformation
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.EnumSet
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong

private const val PLAYABLE_FPS_THRESHOLD = 30
private const val PROVEN_RUNS_THRESHOLD = 5

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryPlayHistoryDao: LibraryPlayHistoryDao,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(LibraryState(isLoading = true))
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    var listState: LazyGridState by mutableStateOf(LazyGridState(0, 0))

    private val onCustomGameImagesFetched: (AndroidEvent.CustomGameImagesFetched) -> Unit = {
        _state.update { it.copy(imageRefreshCounter = it.imageRefreshCounter + 1) }
        onFilterApps(paginationCurrentPage)
    }

    private val onLibraryTabsChanged: (AndroidEvent.LibraryTabsChanged) -> Unit = { event ->
        updateVisibleLibraryTabs(event.visibleTabs)
    }

    @Volatile private var paginationCurrentPage: Int = 0
    @Volatile private var lastPageInCurrentFilter: Int = 0
    @Volatile private var favoriteEligibleAppIds: Set<String> = emptySet()
    private var playHistoryByAppId: Map<String, Long> = emptyMap()

    private var searchDebounceJob: Job? = null
    private val searchDebounceMs = 500L
    private var filterJob: Job? = null
    private val filterGeneration = AtomicLong(0L)

    private val gpuName: String by lazy {
        try {
            GPUInformation.getRenderer(context)?.takeIf { it.isNotEmpty() } ?: "Unknown GPU"
        } catch (e: Exception) {
            Timber.tag("LibraryViewModel").e(e, "Failed to get GPU name")
            "Unknown GPU"
        }
    }

    init {
        PluviaApp.events.on<AndroidEvent.CustomGameImagesFetched, Unit>(onCustomGameImagesFetched)
        PluviaApp.events.on<AndroidEvent.LibraryTabsChanged, Unit>(onLibraryTabsChanged)

        viewModelScope.launch(Dispatchers.IO) {
            if (gpuName != "Unknown GPU") {
                DeviceGameStatsCache.refreshIfStale(
                    deviceModel = HardwareUtils.getMachineName(),
                    gpuName = gpuName,
                    modernBuild = BuildConfig.MODERN_ANDROID,
                )
                GpuGameStatsCache.refreshIfStale(
                    gpuName = gpuName,
                    modernBuild = BuildConfig.MODERN_ANDROID,
                )
            }
            _state.update {
                it.copy(
                    deviceGameStats = DeviceGameStatsCache.getAll(),
                    gpuGameStats = GpuGameStatsCache.getAll(),
                )
            }
            if (usesStats(_state.value)) onFilterApps(paginationCurrentPage)
        }

        viewModelScope.launch(Dispatchers.IO) {
            FavoritesManager.favorites.drop(1).collectLatest { favorites ->
                if (_state.value.currentTab == LibraryTab.FAVORITES) {
                    onFilterApps(paginationCurrentPage).join()
                } else {
                    val count = FavoritesUtils.countPresent(favorites, favoriteEligibleAppIds)
                    _state.update { it.copy(favoritesCount = count) }
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            libraryPlayHistoryDao.getAll().collect { entries ->
                val playHistory = entries.associate { it.appId to it.lastPlayed }
                if (playHistoryByAppId != playHistory) {
                    playHistoryByAppId = playHistory
                    onFilterApps(paginationCurrentPage)
                }
            }
        }

        onFilterApps(0)
    }

    override fun onCleared() {
        searchDebounceJob?.cancel()
        PluviaApp.events.off<AndroidEvent.CustomGameImagesFetched, Unit>(onCustomGameImagesFetched)
        PluviaApp.events.off<AndroidEvent.LibraryTabsChanged, Unit>(onLibraryTabsChanged)
        super.onCleared()
    }

    fun onModalBottomSheet(value: Boolean) {
        _state.update { it.copy(modalBottomSheet = value) }
    }

    fun onIsSearching(value: Boolean) {
        _state.update { it.copy(isSearching = value) }
        if (!value) onSearchQuery("")
    }

    fun onSourceToggle(source: GameSource) {
        if (source != GameSource.CUSTOM_GAME) return
        val newValue = !_state.value.showCustomGamesInLibrary
        PrefManager.showCustomGamesInLibrary = newValue
        _state.update { it.copy(showCustomGamesInLibrary = newValue) }
        onFilterApps(paginationCurrentPage)
    }

    fun onSortOptionChanged(sortOption: SortOption) {
        PrefManager.librarySortOption = sortOption
        _state.update { it.copy(currentSortOption = sortOption) }
        onFilterApps()
    }

    fun onShelfLayoutShown(shown: Boolean) {
        val sort = LibrarySortUtils.effectiveSortOption(
            shelf = shown,
            userSort = PrefManager.librarySortOption,
            shelfSort = if (shown) PrefManager.shelfLibrarySortOption else null,
        )
        if (sort == _state.value.currentSortOption) return
        _state.update { it.copy(currentSortOption = sort) }
        onFilterApps()
    }

    fun onOptionsPanelToggle(isOpen: Boolean) {
        _state.update { it.copy(isOptionsPanelOpen = isOpen) }
    }

    fun onTabChanged(tab: LibraryTab) {
        if (tab !in _state.value.visibleLibraryTabs) return
        _state.update { it.copy(currentTab = tab) }
        onFilterApps(0)
    }

    fun onNextTab() {
        _state.update { current ->
            current.copy(currentTab = current.currentTab.next(current.visibleLibraryTabs))
        }
        onFilterApps(0)
    }

    fun onPreviousTab() {
        _state.update { current ->
            current.copy(currentTab = current.currentTab.previous(current.visibleLibraryTabs))
        }
        onFilterApps(0)
    }

    private fun updateVisibleLibraryTabs(visibleTabs: List<LibraryTab>) {
        var tabChanged = false
        _state.update { current ->
            val currentTab = if (current.currentTab in visibleTabs) {
                current.currentTab
            } else {
                tabChanged = true
                LibraryTab.ALL
            }
            current.copy(currentTab = currentTab, visibleLibraryTabs = visibleTabs)
        }
        if (tabChanged) onFilterApps(0)
    }

    fun onSearchQuery(value: String) {
        _state.update { it.copy(searchQuery = value) }
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            kotlinx.coroutines.delay(searchDebounceMs)
            onFilterApps(0)
        }
    }

    fun onFilterChanged(value: AppFilter) {
        _state.update { current ->
            val updated = EnumSet.copyOf(current.appInfoSortType)
            if (!updated.remove(value)) updated.add(value)
            PrefManager.libraryFilter = updated
            current.copy(appInfoSortType = updated)
        }
        onFilterApps(0)
    }

    fun onSteamCollectionToggle(id: String) = Unit

    fun onClearSteamCollections() = Unit

    fun onCuratedListToggle(id: String) = Unit

    fun onClearCuratedLists() = Unit

    fun onPageChange(pageIncrement: Int) {
        val toPage = max(0, paginationCurrentPage + pageIncrement)
        onFilterApps(toPage)
    }

    fun onRefresh() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isRefreshing = true) }
            CustomGameScanner.invalidateCache()
            if (gpuName != "Unknown GPU") {
                DeviceGameStatsCache.refreshIfStale(
                    deviceModel = HardwareUtils.getMachineName(),
                    gpuName = gpuName,
                    modernBuild = BuildConfig.MODERN_ANDROID,
                )
                GpuGameStatsCache.refreshIfStale(
                    gpuName = gpuName,
                    modernBuild = BuildConfig.MODERN_ANDROID,
                )
            }
            _state.update {
                it.copy(
                    isRefreshing = false,
                    deviceGameStats = DeviceGameStatsCache.getAll(),
                    gpuGameStats = GpuGameStatsCache.getAll(),
                )
            }
            onFilterApps(paginationCurrentPage)
        }
    }

    data class CustomGameImportState(
        val isImporting: Boolean = false,
        val progress: CustomGameImporter.Progress? = null,
    )

    private val _importState = MutableStateFlow(CustomGameImportState())
    val importState: StateFlow<CustomGameImportState> = _importState.asStateFlow()

    fun importCustomGame(uri: Uri, removeOriginal: Boolean) {
        if (_importState.value.isImporting) return
        _importState.value = CustomGameImportState(isImporting = true)
        viewModelScope.launch(Dispatchers.IO) {
            var lastShown = 0L
            val result = CustomGameImporter.importFromTreeUri(context, uri, removeOriginal) { progress ->
                if (progress.copiedBytes - lastShown > 8_000_000L) {
                    lastShown = progress.copiedBytes
                    _importState.value = CustomGameImportState(isImporting = true, progress = progress)
                }
            }
            _importState.value = CustomGameImportState()
            result.onSuccess { path ->
                addCustomGameFolder(path)
                SnackbarManager.show(context.getString(R.string.custom_game_import_success))
            }.onFailure {
                SnackbarManager.show(context.getString(R.string.custom_game_import_failed))
            }
        }
    }

    fun addCustomGameFolder(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val normalizedPath = File(path).absolutePath
            val libraryItem = CustomGameScanner.createLibraryItemFromFolder(normalizedPath)
            if (libraryItem == null) {
                Timber.tag("LibraryViewModel").w("Selected folder is not a valid custom game: $normalizedPath")
                if (CustomGameScanner.hasStoragePermission(context, normalizedPath)) {
                    SnackbarManager.show(context.getString(R.string.custom_game_folder_add_failed))
                }
                return@launch
            }
            val manualFolders = PrefManager.customGameManualFolders.toMutableSet()
            if (!manualFolders.contains(normalizedPath)) {
                manualFolders.add(normalizedPath)
                PrefManager.customGameManualFolders = manualFolders
            }
            CustomGameScanner.invalidateCache()
            onFilterApps(paginationCurrentPage)
        }
    }

    private fun usesStats(state: LibraryState): Boolean {
        val statSorts = setOf(
            SortOption.FPS_HIGH,
            SortOption.RUNS_HIGH,
            SortOption.REVIEWS_HIGH,
            SortOption.REVIEWS_GPU_HIGH,
        )
        if (state.currentSortOption in statSorts) return true
        return state.appInfoSortType.any {
            it == AppFilter.PLAYABLE || it == AppFilter.FIVE_STAR ||
                it == AppFilter.FIVE_STAR_GPU || it == AppFilter.PROVEN_GPU
        }
    }

    private fun passesStatsFilters(state: LibraryState, source: GameSource, name: String): Boolean {
        val filters = state.appInfoSortType
        val playable = filters.contains(AppFilter.PLAYABLE)
        val fiveStar = filters.contains(AppFilter.FIVE_STAR)
        val fiveStarGpu = filters.contains(AppFilter.FIVE_STAR_GPU)
        val proven = filters.contains(AppFilter.PROVEN_GPU)
        if (!playable && !fiveStar && !fiveStarGpu && !proven) return true
        val stats = state.statsFor(source, name)
        if (playable && (stats?.fps ?: 0) < PLAYABLE_FPS_THRESHOLD) return false
        if (fiveStar && (stats?.reviewsDevice ?: 0) < 1) return false
        if (fiveStarGpu && (stats?.reviewsGpu ?: 0) < 1) return false
        if (proven && (stats?.runsGpu ?: 0) < PROVEN_RUNS_THRESHOLD) return false
        return true
    }

    private data class LibraryEntry(
        val item: LibraryItem,
        val isInstalled: Boolean,
        val lastPlayed: Long = 0L,
    )

    private fun onFilterApps(paginationPage: Int = 0): Job {
        val generation = filterGeneration.incrementAndGet()
        filterJob?.cancel()
        val job = viewModelScope.launch(Dispatchers.IO) {
            if (generation != filterGeneration.get()) return@launch
            val currentState = _state.value
            val currentTab = currentState.currentTab
            val showCustom = currentState.showCustomGamesInLibrary &&
                (currentTab == LibraryTab.ALL || currentTab == LibraryTab.LOCAL ||
                    currentTab == LibraryTab.FAVORITES || currentTab.showCustom)
            val items = if (showCustom && currentState.appInfoSortType.contains(AppFilter.GAME)) {
                CustomGameScanner.scanAsLibraryItems(query = currentState.searchQuery)
            } else {
                emptyList()
            }
            fun lastPlayedFor(appId: String): Long = playHistoryByAppId[appId] ?: 0L
            var entries = items
                .filter { passesStatsFilters(currentState, it.gameSource, it.name) }
                .map { item -> LibraryEntry(item, true, lastPlayedFor(item.appId)) }
            val favoriteIds = FavoritesManager.favorites.value
            if (currentTab == LibraryTab.FAVORITES) {
                entries = FavoritesUtils.filter(entries, favoriteIds) { it.item.appId }
            }
            val sortComparator: Comparator<LibraryEntry> = when (currentState.currentSortOption) {
                SortOption.INSTALLED_FIRST -> compareBy<LibraryEntry> { 0 }.thenBy { it.item.name.lowercase() }
                SortOption.NAME_ASC -> compareBy { it.item.name.lowercase() }
                SortOption.NAME_DESC -> compareByDescending { it.item.name.lowercase() }
                SortOption.RECENTLY_PLAYED -> LibrarySortUtils.recentlyPlayedComparator(
                    name = { it.item.name },
                    isInstalled = { it.isInstalled },
                    lastPlayed = { it.lastPlayed },
                )
                SortOption.SIZE_SMALLEST -> compareBy<LibraryEntry> { it.item.sizeBytes }.thenBy { it.item.name.lowercase() }
                SortOption.SIZE_LARGEST -> compareByDescending<LibraryEntry> { it.item.sizeBytes }.thenBy { it.item.name.lowercase() }
                SortOption.FPS_HIGH -> compareByDescending<LibraryEntry> { currentState.statsFor(it.item)?.fps ?: -1 }
                    .thenBy { it.item.name.lowercase() }
                SortOption.RUNS_HIGH -> compareByDescending<LibraryEntry> { currentState.statsFor(it.item)?.runsGpu ?: -1 }
                    .thenBy { it.item.name.lowercase() }
                SortOption.REVIEWS_HIGH -> compareByDescending<LibraryEntry> { currentState.statsFor(it.item)?.reviewsDevice ?: -1 }
                    .thenBy { it.item.name.lowercase() }
                SortOption.REVIEWS_GPU_HIGH -> compareByDescending<LibraryEntry> { currentState.statsFor(it.item)?.reviewsGpu ?: -1 }
                    .thenBy { it.item.name.lowercase() }
                SortOption.COMPATIBILITY -> LibrarySortUtils.compatibilityComparator(
                    name = { it.item.name },
                    isInstalled = { it.isInstalled },
                    summary = { entry ->
                        GameCompatibilityCache.getCached(entry.item.name)
                            ?.let(CommunityCompatibilityClassifier::fromCompatibilityResponse)
                    },
                )
            }
            val combined = entries.sortedWith(sortComparator).mapIndexed { idx, entry ->
                entry.item.copy(index = idx, isInstalled = entry.isInstalled)
            }
            if (generation != filterGeneration.get()) return@launch
            val totalFound = combined.size
            val pageSize = PrefManager.itemsPerPage
            lastPageInCurrentFilter = if (totalFound == 0) 0 else (totalFound - 1) / pageSize
            val clampedPage = paginationPage.coerceIn(0, lastPageInCurrentFilter)
            paginationCurrentPage = clampedPage
            val endIndex = min((clampedPage + 1) * pageSize, totalFound)
            val pagedList = combined.take(endIndex)
            favoriteEligibleAppIds = combined.map { it.appId }.toSet()
            fetchCompatibilityForPage(pagedList.map { it.name })
            if (generation != filterGeneration.get()) return@launch
            _state.update {
                it.copy(
                    appInfoList = pagedList,
                    isLoading = false,
                    totalAppsInFilter = totalFound,
                    currentPaginationPage = clampedPage + 1,
                    lastPaginationPage = lastPageInCurrentFilter + 1,
                    localCount = combined.size,
                    allCount = combined.size,
                    favoritesCount = FavoritesUtils.countPresent(favoriteIds, favoriteEligibleAppIds),
                    steamCount = 0,
                    gogCount = 0,
                    epicCount = 0,
                    amazonCount = 0,
                    storeCounts = emptyMap(),
                )
            }
        }
        filterJob = job
        return job
    }

    private suspend fun fetchCompatibilityForPage(names: List<String>) {
        if (names.isEmpty() || gpuName == "Unknown GPU") return
        val uncached = names.filter { GameCompatibilityCache.getCached(it) == null }
        if (uncached.isEmpty()) return
        withContext(Dispatchers.IO) {
            runCatching { GameCompatibilityService.fetchCompatibility(uncached, gpuName) }
                .onFailure { Timber.tag("LibraryViewModel").w(it, "Compatibility fetch failed") }
        }
    }
}
