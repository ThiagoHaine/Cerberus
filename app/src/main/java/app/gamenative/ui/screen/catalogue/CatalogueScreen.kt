package app.gamenative.ui.screen.catalogue

import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallDesktop
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gamenative.R
import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CatalogueRepository
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.library.libraryAction
import app.gamenative.sources.SourceCandidate
import app.gamenative.sources.SourceCandidatePicker
import app.gamenative.sources.SourceRepository
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallState
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
import app.gamenative.torrent.TorrentState
import app.gamenative.ui.screen.cerberus.ArchivePasswordDialog
import app.gamenative.ui.screen.cerberus.CerberusInstalls
import app.gamenative.ui.screen.cerberus.CerberusCoverPoster
import app.gamenative.ui.screen.cerberus.CerberusDownloadConfirmDialog
import app.gamenative.ui.screen.cerberus.CerberusEmptyState
import app.gamenative.ui.screen.cerberus.CerberusErrorState
import app.gamenative.ui.screen.cerberus.CerberusNoticeBanner
import app.gamenative.ui.screen.cerberus.CerberusPosterCard
import app.gamenative.ui.screen.cerberus.CerberusPrimaryButton
import app.gamenative.ui.screen.cerberus.CerberusSearchField
import app.gamenative.ui.screen.cerberus.CerberusSecondaryButton
import app.gamenative.ui.screen.cerberus.CerberusSectionHeader
import app.gamenative.ui.screen.cerberus.CerberusStatusBadge
import app.gamenative.ui.screen.cerberus.CerberusTheme
import app.gamenative.ui.screen.cerberus.CerberusTokens
import app.gamenative.ui.screen.cerberus.CerberusTonalButton
import app.gamenative.ui.screen.cerberus.cerberusFocusRing
import app.gamenative.ui.screen.cerberus.cerberusInstallStatus
import app.gamenative.ui.screen.cerberus.localizedGenre
import app.gamenative.ui.screen.cerberus.steamCoverExtras
import app.gamenative.ui.screen.cerberus.steamHeaderArtwork
import app.gamenative.ui.screen.cerberus.steamHeroBannerUrl
import app.gamenative.ui.screen.cerberus.steamPortraitCoverUrl
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CatalogueScreen(
    onBack: () -> Unit,
    initialIdentity: String? = null,
    onManageSources: (() -> Unit)? = null,
    onOpenDownloads: (() -> Unit)? = null,
    onPlayLibraryGame: ((LibraryGame) -> Unit)? = null,
    onOpenContainer: ((LibraryGame) -> Unit)? = null,
) {
    val context = LocalContext.current
    val repository = remember { CatalogueRepository.get(context) }
    val sources = remember { SourceRepository.create(context) }
    val libraryRepository = remember { LibraryRepository.create(context) }
    val libraryGames by libraryRepository.observe().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var query by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var showingMostPlayed by rememberSaveable { mutableStateOf(true) }
    var games by remember { mutableStateOf<List<CatalogueGame>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<CatalogueGame?>(null) }
    var options by remember { mutableStateOf<List<SourceCandidate>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var noticeMessage by remember { mutableStateOf<String?>(null) }
    var pendingDownload by remember { mutableStateOf<PendingDownload?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var jobs by remember { mutableStateOf<List<TorrentJob>>(emptyList()) }
    var passwordJob by remember { mutableStateOf<TorrentJob?>(null) }
    var passwordRejected by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var configureEntry by remember { mutableStateOf<LibraryGame?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            jobs = runCatching { TorrentEngine.snapshot(context) }.getOrDefault(emptyList())
            delay(2_000)
        }
    }

    fun completedJob(identity: String): TorrentJob? =
        jobs.firstOrNull { it.state == TorrentState.COMPLETED && it.catalogueIdentity == identity }

    fun startInstall(job: TorrentJob, password: String?) {
        if (installing) return
        installing = true
        passwordJob = null
        val main = Handler(Looper.getMainLooper())
        var lastPercent = -1
        noticeMessage = context.getString(R.string.cerberus_archive_extracting_progress, 0)
        scope.launch {
            val inspection = try {
                withContext(Dispatchers.IO) {
                    CerberusInstalls.run(context, job, password) { percent ->
                        if (percent > lastPercent) {
                            lastPercent = percent
                            main.post {
                                noticeMessage = context.getString(R.string.cerberus_archive_extracting_progress, percent)
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                app.gamenative.install.InstallInspection(
                    state = InstallState.FAILED,
                    folder = job.saveDir,
                    executable = null,
                    executables = emptyList(),
                    message = error.message ?: context.getString(R.string.cerberus_install_failed),
                )
            }
            installing = false
            if (inspection.message == DownloadInstallBridge.PASSWORD_REQUIRED) {
                passwordJob = job
                passwordRejected = !password.isNullOrEmpty()
                noticeMessage = null
                return@launch
            }
            if (inspection.state == InstallState.READY || inspection.state == InstallState.AWAITING_SESSION) {
                TorrentService.command(context, TorrentService.ACTION_RELEASE, job.id)
            }
            libraryRepository.recordInstall(job.name, job.catalogueIdentity, inspection)
            noticeMessage = inspection.message
        }
    }

    fun performSearch() {
        keyboard?.hide()
        scope.launch {
            loading = true
            errorMessage = null
            hasSearched = true
            try {
                val blank = query.trim().isEmpty()
                showingMostPlayed = blank
                val page = if (blank) repository.mostPlayed() else repository.search(query)
                games = page.games.distinctBy { it.appId }
                cursor = page.nextCursor
            } catch (error: Exception) {
                errorMessage = error.message
            } finally {
                loading = false
            }
        }
    }

    fun openDetails(game: CatalogueGame) {
        scope.launch {
            loading = true
            errorMessage = null
            noticeMessage = null
            try {
                val sheet = repository.details(game.appId)
                selected = sheet
                options = sources.optionsFor(sheet.identity, sheet.name)
            } catch (error: CatalogueException) {
                errorMessage = error.message
                selected = game
                options = runCatching { sources.optionsFor(game.identity, game.name) }.getOrDefault(emptyList())
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(initialIdentity) {
        val appId = initialIdentity?.removePrefix("steam:")?.toIntOrNull()
        if (appId != null) {
            loading = true
            errorMessage = null
            try {
                val sheet = repository.details(appId)
                selected = sheet
                options = sources.optionsFor(sheet.identity, sheet.name)
            } catch (error: CatalogueException) {
                errorMessage = error.message
            } finally {
                loading = false
            }
        } else if (games.isEmpty() && !hasSearched) {
            loading = true
            errorMessage = null
            showingMostPlayed = true
            runCatching { repository.mostPlayed() }
                .onSuccess { page ->
                    games = page.games.distinctBy { it.appId }
                    cursor = page.nextCursor
                    hasSearched = true
                }
                .onFailure { error ->
                    errorMessage = error.message
                }
            loading = false
        }
    }

    BackHandler(enabled = selected != null) {
        noticeMessage = null
        val openedFromOutside = initialIdentity != null
        selected = null
        if (openedFromOutside) onBack()
    }

    CerberusTheme {
        val open = selected
        if (open != null) {
            val libraryEntry = remember(libraryGames, open.identity) {
                libraryGames.firstOrNull { it.catalogueIdentity == open.identity || it.id == open.identity }
            }
            CatalogueGameDetail(
                game = open,
                options = options,
                libraryEntry = libraryEntry,
                notice = noticeMessage,
                onDismissNotice = { noticeMessage = null },
                onBack = {
                    noticeMessage = null
                    selected = null
                    if (initialIdentity != null) onBack()
                },
                onSaveToLibrary = {
                    scope.launch {
                        libraryRepository.addCatalogue(open.identity, open.name, open.headerUrl)
                        noticeMessage = context.getString(R.string.cerberus_saved)
                    }
                },
                onPlay = { entry -> onPlayLibraryGame?.invoke(entry) },
                onDownloadOption = { option ->
                    val uri = SourceCandidatePicker.downloadUri(option)
                    if (uri == null) {
                        noticeMessage = context.getString(R.string.download_protocol_blocked)
                    } else {
                        pendingDownload = PendingDownload(
                            title = option.title,
                            uri = uri,
                            identity = option.catalogueIdentity ?: open.identity,
                        )
                    }
                },
                onManageSources = onManageSources,
                onOpenContainer = onOpenContainer,
                downloaded = completedJob(open.identity),
                installing = installing,
                onInstall = { job -> startInstall(job, null) },
                onConfigure = { entry -> configureEntry = entry },
                onSetInstallState = { entry, installed ->
                    scope.launch { libraryRepository.setManualInstallState(context, entry.id, installed) }
                },
                onToggleFavorite = { entry ->
                    scope.launch { libraryRepository.setFavorite(entry.id, !entry.favorite) }
                },
                onDeleteInstall = { entry ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            CerberusInstalls.purgeInstall(context, libraryRepository, entry, deleteFiles = true)
                        }
                        noticeMessage = context.getString(R.string.cerberus_delete_install_done)
                    }
                },
            )
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CerberusTokens.bgBase)
                .padding(horizontal = CerberusTokens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Spacer(Modifier.height(CerberusTokens.spaceXs))

            // Barra de pesquisa refinada + botão compacto de busca
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
            ) {
                CerberusSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.catalogue_search_hint),
                    onSearch = { performSearch() },
                    modifier = Modifier.weight(1f),
                )
                CerberusPrimaryButton(
                    text = stringResource(R.string.catalogue_search),
                    icon = Icons.Rounded.Search,
                    onClick = { performSearch() },
                )
            }

            errorMessage?.let { msg ->
                CerberusErrorState(
                    message = msg,
                    onRetry = { performSearch() },
                )
            }

            if (showingMostPlayed && games.isNotEmpty() && !loading) {
                CerberusSectionHeader(title = stringResource(R.string.catalogue_most_played))
            }

            if (loading) {
                ExploreSkeletonGrid(modifier = Modifier.weight(1f))
            } else if (games.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (hasSearched && !showingMostPlayed) {
                        CerberusEmptyState(
                            title = stringResource(R.string.catalogue_no_results),
                            body = stringResource(R.string.catalogue_no_results_body),
                            icon = Icons.Rounded.Search,
                        )
                    } else {
                        CerberusEmptyState(
                            title = stringResource(R.string.catalogue_most_played),
                            body = stringResource(R.string.catalogue_most_played_empty),
                            icon = Icons.Rounded.Explore,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 114.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = CerberusTokens.spaceXl),
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                ) {
                    items(games, key = { it.appId }) { game ->
                        val inLibrary = libraryGames.any { it.catalogueIdentity == game.identity }
                        CerberusPosterCard(
                            title = game.name,
                            primaryCoverUrl = steamPortraitCoverUrl(game.identity, game.headerUrl),
                            fallbackCoverUrl = game.headerUrl ?: steamHeaderArtwork(game.identity),
                            extraCoverUrls = steamCoverExtras(game.identity, game.capsuleUrl, steamHeaderArtwork(game.identity)),
                            subtitle = if (inLibrary) stringResource(R.string.catalogue_in_library)
                            else game.genres.firstOrNull()?.let { localizedGenre(it) },
                            onClick = { openDetails(game) },
                        )
                    }

                    if (cursor != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = CerberusTokens.spaceMd),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (loadingMore) {
                                    CircularProgressIndicator(
                                        color = CerberusTokens.accentBright,
                                        modifier = Modifier.size(28.dp),
                                    )
                                } else {
                                    CerberusSecondaryButton(
                                        text = stringResource(R.string.catalogue_more),
                                        onClick = {
                                            val next = cursor ?: return@CerberusSecondaryButton
                                            scope.launch {
                                                loadingMore = true
                                                try {
                                                    val page = if (showingMostPlayed) {
                                                        repository.mostPlayed(next)
                                                    } else {
                                                        repository.search(query, next)
                                                    }
                                                    games = (games + page.games).distinctBy { it.appId }
                                                    cursor = page.nextCursor
                                                } catch (error: Exception) {
                                                    errorMessage = error.message
                                                } finally {
                                                    loadingMore = false
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        LaunchedEffect(selected?.identity, jobs, libraryGames) {
            val open = selected ?: return@LaunchedEffect
            val entry = libraryGames.firstOrNull { it.catalogueIdentity == open.identity || it.id == open.identity }
            if (entry?.installState == InstallState.READY.name) return@LaunchedEffect
            if (entry != null) {
                libraryRepository.settleAfterGuest(context, entry.id)
                return@LaunchedEffect
            }
            val folder = withContext(Dispatchers.IO) {
                completedJob(open.identity)?.let { CerberusInstalls.resolvePlayableFolder(File(it.saveDir)) }
            } ?: return@LaunchedEffect
            val settled = withContext(Dispatchers.IO) { GameInstaller.settleAfterGuest(context, folder) }
            if (settled.state == InstallState.READY || settled.state == InstallState.PENDING) {
                libraryRepository.recordInstall(open.name, open.identity, settled, open.headerUrl)
            }
        }
        pendingDownload?.let { pending ->
            CerberusDownloadConfirmDialog(
                title = pending.title,
                uri = pending.uri,
                onDismiss = { pendingDownload = null },
                onConfirm = { ignored ->
                    TorrentService.enqueue(context, pending.uri, pending.title, pending.identity, ignored)
                    noticeMessage = context.getString(R.string.sources_download_started, pending.title)
                    pendingDownload = null
                    onOpenDownloads?.invoke()
                },
            )
        }
        configureEntry?.let { game ->
            val folder = remember(game.folder, game.title) {
                val recorded = game.folder?.let { File(it) }?.takeIf { it.isDirectory }
                app.gamenative.install.InstalledFolder.resolve(context, game.title, recorded) ?: recorded
            }
            val executables = remember(folder, game.installState) {
                val all = folder?.let { GameInstaller.inspect(it).executables }.orEmpty()
                app.gamenative.install.ExtractCompletion.pickerExecutables(all).ifEmpty { all }
            }
            app.gamenative.ui.screen.cerberus.CerberusInstallerDialog(
                game = game,
                executables = executables,
                onDismiss = { configureEntry = null },
                onRunWindowsInstaller = {
                    configureEntry = null
                    onPlayLibraryGame?.invoke(game)
                },
                onConfirmExecutable = { exe, workDir, args ->
                    configureEntry = null
                    scope.launch {
                        val recorded = game.folder?.let { File(it) }?.takeIf { it.isDirectory }
                        val resolved = withContext(kotlinx.coroutines.Dispatchers.IO) {
                            app.gamenative.install.InstalledFolder.resolve(context, game.title, recorded) ?: recorded
                        }
                        if (resolved != null && resolved.absolutePath != game.folder) {
                            libraryRepository.moveFolder(game.id, resolved.absolutePath)
                        }
                        libraryRepository.chooseExecutable(game.id, exe, workDir, args)
                    }
                },
            )
        }
        passwordJob?.let { job ->
            ArchivePasswordDialog(
                title = job.name,
                rejected = passwordRejected,
                busy = installing,
                onDismiss = {
                    passwordJob = null
                    passwordRejected = false
                },
                onConfirm = { password -> startInstall(job, password) },
            )
        }
    }
}

private data class PendingDownload(val title: String, val uri: String, val identity: String?)

/** Altura de uma linha de opção; max ~3,5 linhas (height auto até esse teto). */
private val DownloadOptionRowHeight = 88.dp

@Composable
private fun ExploreSkeletonGrid(modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 114.dp),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        items(9) {
            Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                        .background(CerberusTokens.bgSurfaceElevated),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CerberusTokens.bgSurfaceElevated),
                )
            }
        }
    }
}

@Composable
private fun ScreenshotLightbox(
    urls: List<String>,
    initialPage: Int,
    title: String,
    onDismiss: () -> Unit,
) {
    if (urls.isEmpty()) return
    val start = initialPage.coerceIn(0, urls.lastIndex)
    val pagerState = rememberPagerState(initialPage = start, pageCount = { urls.size })
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(CerberusTokens.spaceLg),
                    contentAlignment = Alignment.Center,
                ) {
                    CoilImage(
                        imageModel = { urls[page] },
                        imageOptions = ImageOptions(
                            contentScale = ContentScale.Fit,
                            contentDescription = title,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(CerberusTokens.spaceMd)
                    .size(CerberusTokens.touch)
                    .clip(CircleShape)
                    .background(CerberusTokens.bgBase.copy(alpha = 0.72f))
                    .cerberusFocusRing(CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.catalogue_screenshot_close),
                    tint = CerberusTokens.textPrimary,
                )
            }
            if (urls.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${urls.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = CerberusTokens.textSecondary,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = CerberusTokens.spaceXl),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogueGameDetail(
    game: CatalogueGame,
    options: List<SourceCandidate>,
    libraryEntry: LibraryGame?,
    notice: String?,
    onDismissNotice: () -> Unit,
    onBack: () -> Unit,
    onSaveToLibrary: () -> Unit,
    onPlay: (LibraryGame) -> Unit,
    onDownloadOption: (SourceCandidate) -> Unit,
    onManageSources: (() -> Unit)?,
    onOpenContainer: ((LibraryGame) -> Unit)?,
    downloaded: TorrentJob? = null,
    installing: Boolean = false,
    onInstall: (TorrentJob) -> Unit = {},
    onConfigure: (LibraryGame) -> Unit = {},
    onSetInstallState: (LibraryGame, Boolean) -> Unit = { _, _ -> },
    onToggleFavorite: (LibraryGame) -> Unit,
    onDeleteInstall: (LibraryGame) -> Unit = {},
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var descriptionExpanded by remember(game.appId) { mutableStateOf(false) }
    var requirementsExpanded by remember(game.appId) { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<LibraryGame?>(null) }
    var screenshotPage by remember(game.appId) { mutableStateOf<Int?>(null) }
    val screenshots = remember(game.screenshots) { game.screenshots.take(8) }
    val bannerUrl = remember(game) {
        steamHeroBannerUrl(game.identity, game.backgroundUrl, game.headerUrl)
    }

    screenshotPage?.let { initialPage ->
        ScreenshotLightbox(
            urls = screenshots,
            initialPage = initialPage,
            title = game.name,
            onDismiss = { screenshotPage = null },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CerberusTokens.bgBase),
        contentPadding = PaddingValues(bottom = CerberusTokens.space2xl),
    ) {
        // Banner Hero com botão voltar flutuante
        item(key = "hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (landscape) 180.dp else 220.dp),
            ) {
                if (!bannerUrl.isNullOrBlank()) {
                    CoilImage(
                        imageModel = { bannerUrl },
                        imageOptions = ImageOptions(
                            contentScale = ContentScale.Crop,
                            contentDescription = game.name,
                        ),
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(CerberusTokens.accentContainer, CerberusTokens.bgBase),
                                ),
                            ),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to CerberusTokens.bgBase.copy(alpha = 0.25f),
                                0.55f to CerberusTokens.bgBase.copy(alpha = 0.65f),
                                1f to CerberusTokens.bgBase,
                            ),
                        ),
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(CerberusTokens.spaceMd)
                        .size(CerberusTokens.touch)
                        .clip(CircleShape)
                        .background(CerberusTokens.bgBase.copy(alpha = 0.72f))
                        .cerberusFocusRing(CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cerberus_back),
                        tint = CerberusTokens.textPrimary,
                    )
                }
            }
        }

        // Cabeçalho com capa 2:3 + Título + Gêneros + Ação Principal
        item(key = "header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CerberusTokens.spaceLg),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceLg),
            ) {
                if (notice != null) {
                    CerberusNoticeBanner(message = notice, onDismiss = onDismissNotice)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceLg),
                    verticalAlignment = Alignment.Top,
                ) {
                    CerberusCoverPoster(
                        title = game.name,
                        primaryUrl = steamPortraitCoverUrl(game.identity, game.headerUrl),
                        fallbackUrl = game.headerUrl ?: steamHeaderArtwork(game.identity),
                        extraUrls = steamCoverExtras(game.identity, game.capsuleUrl, steamHeaderArtwork(game.identity)),
                        cornerRadius = CerberusTokens.radiusMd,
                        modifier = Modifier.size(width = 108.dp, height = 162.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                    ) {
                        Text(
                            text = game.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = CerberusTokens.textPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (libraryEntry != null) {
                            app.gamenative.ui.screen.cerberus.CerberusInstallStateRow(
                                installState = libraryEntry.installState,
                                canOverride = libraryEntry.installState != "CATALOGUE" &&
                                    !libraryEntry.folder.isNullOrBlank(),
                                onMarkInstalled = { onSetInstallState(libraryEntry, true) },
                                onMarkAwaiting = { onSetInstallState(libraryEntry, false) },
                            )
                        }
                        if (game.genres.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                game.genres.take(4).forEach { genre ->
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = CerberusTokens.bgSurfaceElevated,
                                        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                                    ) {
                                        Text(
                                            text = localizedGenre(genre),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CerberusTokens.textSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Ação principal única + ações secundárias discretas
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val action = libraryEntry?.let { libraryAction(it.installState) }
                    when {
                        action == LibraryAction.PLAY && libraryEntry != null -> {
                            val pickFirst = libraryEntry.installState == "PENDING"
                            CerberusPrimaryButton(
                                text = stringResource(R.string.cerberus_play),
                                icon = Icons.Rounded.PlayArrow,
                                onClick = {
                                    if (pickFirst) onConfigure(libraryEntry) else onPlay(libraryEntry)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        action == LibraryAction.CONFIRM && libraryEntry != null -> {
                            CerberusPrimaryButton(
                                text = stringResource(R.string.cerberus_choose_exe),
                                icon = Icons.Rounded.Tune,
                                onClick = { onConfigure(libraryEntry) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        downloaded != null -> {
                            CerberusPrimaryButton(
                                text = stringResource(
                                    if (installing) R.string.cerberus_archive_extracting else R.string.cerberus_install,
                                ),
                                icon = Icons.Rounded.InstallDesktop,
                                enabled = !installing,
                                onClick = { onInstall(downloaded) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        options.isNotEmpty() -> {
                            CerberusPrimaryButton(
                                text = stringResource(R.string.catalogue_download),
                                icon = Icons.Rounded.Download,
                                onClick = {
                                    val chosen = SourceCandidatePicker.newest(options) ?: return@CerberusPrimaryButton
                                    onDownloadOption(chosen)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        libraryEntry == null -> {
                            CerberusPrimaryButton(
                                text = stringResource(R.string.cerberus_save),
                                icon = Icons.Rounded.BookmarkBorder,
                                onClick = onSaveToLibrary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        else -> {
                            CerberusTonalButton(
                                text = stringResource(R.string.catalogue_in_library),
                                icon = Icons.Rounded.BookmarkAdded,
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (libraryEntry == null && options.isNotEmpty()) {
                        CerberusTonalButton(
                            text = stringResource(R.string.cerberus_save),
                            icon = Icons.Rounded.BookmarkBorder,
                            onClick = onSaveToLibrary,
                        )
                    }

                    if (libraryEntry != null) {
                        IconButton(
                            onClick = { onToggleFavorite(libraryEntry) },
                            modifier = Modifier
                                .size(CerberusTokens.touch)
                                .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                                .background(CerberusTokens.bgSurfaceElevated)
                                .border(1.dp, CerberusTokens.borderSubtle, RoundedCornerShape(CerberusTokens.radiusMd))
                                .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                        ) {
                            Icon(
                                imageVector = if (libraryEntry.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                                    if (libraryEntry.favorite) R.string.cerberus_unfavorite else R.string.cerberus_favorite,
                                ),
                                tint = if (libraryEntry.favorite) CerberusTokens.warning else CerberusTokens.textPrimary,
                            )
                        }
                    }

                    val withFiles = libraryEntry?.takeIf { !it.folder.isNullOrBlank() }
                    if (withFiles != null && onOpenContainer != null) {
                        IconButton(
                            onClick = { onOpenContainer(withFiles) },
                            modifier = Modifier
                                .size(CerberusTokens.touch)
                                .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                                .background(CerberusTokens.bgSurfaceElevated)
                                .border(1.dp, CerberusTokens.borderSubtle, RoundedCornerShape(CerberusTokens.radiusMd))
                                .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.cerberus_runtime),
                                tint = CerberusTokens.textPrimary,
                            )
                        }
                    }

                    if (withFiles != null) {
                        IconButton(
                            onClick = { pendingDelete = withFiles },
                            modifier = Modifier
                                .size(CerberusTokens.touch)
                                .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                                .background(CerberusTokens.bgSurfaceElevated)
                                .border(1.dp, CerberusTokens.borderSubtle, RoundedCornerShape(CerberusTokens.radiusMd))
                                .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.cerberus_delete_install),
                                tint = CerberusTokens.danger,
                            )
                        }
                    }
                }
            }
        }

        // Opções de download organizadas
        item(key = "downloads_section") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CerberusTokens.spaceLg, vertical = CerberusTokens.spaceLg),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
            ) {
                CerberusSectionHeader(
                    title = stringResource(R.string.catalogue_download_options),
                    actionLabel = if (onManageSources != null) stringResource(R.string.catalogue_manage_sources) else null,
                    onAction = onManageSources,
                )
                if (options.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(CerberusTokens.radiusMd),
                        color = CerberusTokens.bgSurface,
                        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(CerberusTokens.spaceLg),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Source,
                                contentDescription = null,
                                tint = CerberusTokens.textMuted,
                            )
                            Text(
                                text = stringResource(R.string.catalogue_no_sources_for_game),
                                style = MaterialTheme.typography.bodySmall,
                                color = CerberusTokens.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(CerberusTokens.radiusMd),
                        color = CerberusTokens.bgSurface,
                        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = DownloadOptionRowHeight * 3.5f),
                        ) {
                            itemsIndexed(options, key = { _, option -> option.id }) { index, option ->
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(DownloadOptionRowHeight)
                                            .padding(horizontal = CerberusTokens.spaceMd),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (option.sourceName.isNotBlank()) {
                                                Text(
                                                    text = option.sourceName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = CerberusTokens.accentLight,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(CerberusTokens.radiusSm))
                                                        .background(CerberusTokens.accentContainer)
                                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                                )
                                            }
                                            Text(
                                                text = option.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = CerberusTokens.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta = listOfNotNull(option.fileSize, option.uploadDate)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = CerberusTokens.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        CerberusTonalButton(
                                            text = stringResource(R.string.catalogue_download),
                                            icon = Icons.Rounded.Download,
                                            onClick = { onDownloadOption(option) },
                                        )
                                    }
                                    if (index < options.lastIndex) {
                                        HorizontalDivider(color = CerberusTokens.borderSubtle)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Galeria horizontal de screenshots
        if (game.screenshots.isNotEmpty()) {
            item(key = "screenshots") {
                Column(
                    modifier = Modifier.padding(bottom = CerberusTokens.spaceLg),
                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                ) {
                    CerberusSectionHeader(
                        title = stringResource(R.string.catalogue_screenshots),
                        modifier = Modifier.padding(horizontal = CerberusTokens.spaceLg),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = CerberusTokens.spaceLg),
                        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                    ) {
                        itemsIndexed(screenshots) { index, shotUrl ->
                            CoilImage(
                                imageModel = { shotUrl },
                                imageOptions = ImageOptions(
                                    contentScale = ContentScale.Crop,
                                    contentDescription = stringResource(
                                        R.string.catalogue_screenshot_open,
                                        index + 1,
                                    ),
                                ),
                                modifier = Modifier
                                    .width(248.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(CerberusTokens.radiusMd))
                                    .background(CerberusTokens.bgSurfaceElevated)
                                    .border(
                                        1.dp,
                                        CerberusTokens.borderSubtle,
                                        RoundedCornerShape(CerberusTokens.radiusMd),
                                    )
                                    .clickable { screenshotPage = index }
                                    .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusMd)),
                            )
                        }
                    }
                }
            }
        }

        // Descrição
        val fullDescription = game.description.ifBlank { game.shortDescription }
        if (fullDescription.isNotBlank()) {
            item(key = "about") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CerberusTokens.spaceLg, vertical = CerberusTokens.spaceSm),
                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                ) {
                    CerberusSectionHeader(title = stringResource(R.string.catalogue_about))
                    Surface(
                        shape = RoundedCornerShape(CerberusTokens.radiusMd),
                        color = CerberusTokens.bgSurface,
                        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(CerberusTokens.spaceLg),
                            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                        ) {
                            if (game.shortDescription.isNotBlank() && game.shortDescription != fullDescription) {
                                Text(
                                    text = game.shortDescription,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CerberusTokens.textPrimary,
                                )
                            }
                            Text(
                                text = fullDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = CerberusTokens.textSecondary,
                                maxLines = if (descriptionExpanded) Int.MAX_VALUE else 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (fullDescription.length > 220) {
                                TextButton(
                                    onClick = { descriptionExpanded = !descriptionExpanded },
                                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (descriptionExpanded) R.string.catalogue_read_less
                                            else R.string.catalogue_read_more,
                                        ),
                                        color = CerberusTokens.accentLight,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Requisitos do sistema (recolhível)
        if (game.requirements.isNotBlank()) {
            item(key = "requirements") {
                Surface(
                    shape = RoundedCornerShape(CerberusTokens.radiusMd),
                    color = CerberusTokens.bgSurface,
                    border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CerberusTokens.spaceLg, vertical = CerberusTokens.spaceSm),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CerberusTokens.touch)
                                .clickable { requirementsExpanded = !requirementsExpanded }
                                .padding(horizontal = CerberusTokens.spaceLg, vertical = CerberusTokens.spaceMd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.catalogue_requirements),
                                style = MaterialTheme.typography.titleSmall,
                                color = CerberusTokens.textPrimary,
                            )
                            Icon(
                                imageVector = if (requirementsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = CerberusTokens.textSecondary,
                            )
                        }
                        AnimatedVisibility(visible = requirementsExpanded) {
                            Text(
                                text = game.requirements,
                                style = MaterialTheme.typography.bodySmall,
                                color = CerberusTokens.textSecondary,
                                modifier = Modifier.padding(
                                    start = CerberusTokens.spaceLg,
                                    end = CerberusTokens.spaceLg,
                                    bottom = CerberusTokens.spaceLg,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = CerberusTokens.bgSurfaceElevated,
            titleContentColor = CerberusTokens.textPrimary,
            textContentColor = CerberusTokens.textSecondary,
            shape = RoundedCornerShape(CerberusTokens.radiusXl),
            title = {
                Text(
                    text = stringResource(R.string.cerberus_delete_install_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.cerberus_delete_install_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textSecondary,
                )
            },
            confirmButton = {
                CerberusPrimaryButton(
                    text = stringResource(R.string.cerberus_delete_install),
                    onClick = {
                        pendingDelete = null
                        onDeleteInstall(entry)
                    },
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
                }
            },
        )
    }
}
