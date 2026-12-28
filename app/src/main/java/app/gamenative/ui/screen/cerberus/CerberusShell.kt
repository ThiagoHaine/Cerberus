package app.gamenative.ui.screen.cerberus

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.gamenative.PluviaApp
import app.gamenative.R
import app.gamenative.events.AndroidEvent
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.library.GameLauncherPolicy
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryLaunchers
import app.gamenative.library.LibraryRepository
import app.gamenative.library.libraryAction
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentService
import app.gamenative.ui.screen.catalogue.CatalogueScreen
import app.gamenative.ui.screen.sources.SourceScreen
import app.gamenative.utils.CustomGameImporter
import app.gamenative.utils.CustomGameScanner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

private enum class CerberusSection { Home, Explore, Library, Downloads, Sources, Settings }

private data class LauncherOffer(val id: String, val title: String)

@Composable
private fun LauncherOfferDialog(
    gameTitle: String,
    onConfirm: () -> Unit,
    onDecline: () -> Unit,
) {
    val title = gameTitle.ifBlank { stringResource(R.string.cerberus_launcher_fallback_name) }
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.cerberus_launcher_offer_title),
                style = MaterialTheme.typography.titleLarge,
                color = CerberusTokens.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.cerberus_launcher_offer_body, title),
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textSecondary,
            )
        },
        confirmButton = {
            CerberusPrimaryButton(
                text = stringResource(R.string.yes),
                onClick = onConfirm,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDecline,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(
                    text = stringResource(R.string.no),
                    color = CerberusTokens.textSecondary,
                )
            }
        },
    )
}

private fun CerberusSection.destination(): CerberusDestination? = when (this) {
    CerberusSection.Home -> CerberusDestination.Home
    CerberusSection.Explore -> CerberusDestination.Explore
    CerberusSection.Library -> CerberusDestination.Library
    CerberusSection.Downloads -> CerberusDestination.Downloads
    else -> null
}

private fun CerberusDestination.section(): CerberusSection = when (this) {
    CerberusDestination.Home -> CerberusSection.Home
    CerberusDestination.Explore -> CerberusSection.Explore
    CerberusDestination.Library -> CerberusSection.Library
    CerberusDestination.Downloads -> CerberusSection.Downloads
}

@Composable
fun CerberusShell(
    onClickPlay: (String, Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit,
    onOpenContainer: (String) -> Unit = {},
    runtime: @Composable (onBack: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { LibraryRepository.create(context) }
    val appContext = context.applicationContext
    val pendingLauncherId = rememberSaveable { mutableStateOf<String?>(null) }
    val pendingLauncherTitle = rememberSaveable { mutableStateOf("") }
    val queuedLauncherOffers = remember { mutableStateListOf<LauncherOffer>() }
    remember(appContext) {
        LibraryRepository.onEnteredReady = { game ->
            if (LibraryLaunchers.shouldPrompt(appContext, game)) withContext(Dispatchers.Main.immediate) {
                val offer = LauncherOffer(game.id, game.title)
                if (pendingLauncherId.value == null) {
                    pendingLauncherId.value = offer.id
                    pendingLauncherTitle.value = offer.title
                } else if (pendingLauncherId.value != offer.id && queuedLauncherOffers.none { it.id == offer.id }) {
                    queuedLauncherOffers.add(offer)
                }
            }
        }
        LibraryRepository.onRemoved = { id -> LibraryLaunchers.disableQuietly(appContext, id) }
        true
    }
    val games by repository.observe().collectAsStateWithLifecycle(emptyList())
    var sectionName by rememberSaveable { mutableStateOf(CerberusSection.Home.name) }
    val section = CerberusSection.valueOf(sectionName)
    var showRuntime by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val pendingLibraryLaunch by CerberusNavigation.pendingLibraryLaunch.collectAsStateWithLifecycle()
    LaunchedEffect(pendingLibraryLaunch) {
        val id = pendingLibraryLaunch ?: return@LaunchedEffect
        val game = withContext(Dispatchers.IO) { repository.find(id) }
        when (
            GameLauncherPolicy.launchStep(
                gameFound = game != null,
                hasFolder = !game?.folder.isNullOrBlank(),
                hasExecutable = !game?.executable.isNullOrBlank(),
                sessionRunning = PluviaApp.xEnvironment != null,
                playingLibraryId = LibraryRepository.playingLibraryId(),
                requestedId = id,
            )
        ) {
            GameLauncherPolicy.LaunchStep.NotReady ->
                notice = context.getString(R.string.cerberus_not_ready)
            GameLauncherPolicy.LaunchStep.Blocked ->
                notice = context.getString(R.string.cerberus_launcher_other_session)
            GameLauncherPolicy.LaunchStep.Resume -> Unit
            GameLauncherPolicy.LaunchStep.Play -> if (game != null) {
                launchGame(context, repository, game, onClickPlay) { notice = it }
            }
        }
        CerberusNavigation.consumeLibraryLaunch()
    }
    var sessionFailure by remember { mutableStateOf<String?>(null) }
    var sheetIdentity by remember { mutableStateOf<String?>(null) }
    var configureGameId by remember { mutableStateOf<String?>(null) }
    val trail = remember { mutableStateListOf<String>() }
    var handledDownloads by rememberSaveable { mutableIntStateOf(0) }
    val openDownloads by CerberusNavigation.openDownloads.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    fun goBack() {
        when {
            showRuntime -> {
                scope.launch { LibraryRepository.endWatched(context) }
                showRuntime = false
            }
            section == CerberusSection.Explore && sheetIdentity != null && trail.isNotEmpty() -> {
                sheetIdentity = null
                sectionName = trail.removeAt(trail.lastIndex)
            }
            trail.isNotEmpty() && (section == CerberusSection.Sources || section == CerberusSection.Settings) -> {
                sectionName = trail.removeAt(trail.lastIndex)
            }
            section != CerberusSection.Home -> {
                trail.clear()
                sheetIdentity = null
                sectionName = CerberusSection.Home.name
            }
        }
    }

    fun openSection(next: CerberusSection) {
        if (section != next) trail.add(section.name)
        sectionName = next.name
    }

    BackHandler(enabled = showRuntime || section != CerberusSection.Home) {
        goBack()
    }

    LaunchedEffect(openDownloads) {
        if (openDownloads == 0 || openDownloads == handledDownloads) return@LaunchedEffect
        handledDownloads = openDownloads
        showRuntime = false
        sheetIdentity = null
        sectionName = CerberusSection.Downloads.name
    }

    fun openGame(identity: String) {
        if (section != CerberusSection.Explore) trail.add(section.name)
        sheetIdentity = identity
        sectionName = CerberusSection.Explore.name
    }

    fun openContainer(game: LibraryGame) {
        val folder = game.folder ?: return
        scope.launch {
            val appId = withContext(Dispatchers.IO) {
                CustomGameScanner.createLibraryItemFromFolder(folder)?.appId
            } ?: return@launch
            onOpenContainer(appId)
        }
    }

    val importFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            notice = null
            val result = CustomGameImporter.importFromTreeUri(context, uri, false) {}
            result.onSuccess { path ->
                val folder = File(path)
                repository.recordInstall(folder.name, null, GameInstaller.inspect(folder))
                sectionName = CerberusSection.Library.name
            }.onFailure { error ->
                notice = error.message
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        repository.finishOpenSessions()
        repository.reconcileInterrupted()
        repository.refreshFromDisk()
        repository.refreshCatalogueArt(context)
        repository.settleOutstanding(context)
        CerberusInstalls.restoreReadyDownloads(context, repository)
        CerberusSessionSignals.setInGame(context, false)
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val closed = withContext(Dispatchers.IO) {
                runCatching { LibraryRepository.consumeGuestClose(context) }.getOrNull()
            } ?: return@repeatOnLifecycle
            notice = closed.message
            if (!closed.message.isNullOrBlank()) sessionFailure = closed.message
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val pending = withContext(Dispatchers.IO) {
                runCatching { TorrentEngine.snapshot(context) }.getOrNull().orEmpty()
                    .any { it.shouldResumeAfterRestart() }
            }
            if (pending) {
                runCatching { TorrentService.start(context) }
                    .onFailure { Timber.tag("CerberusTorrent").w(it, "resume unfinished failed") }
            }
        }
    }

    val pendingSourceInstall by app.gamenative.sources.SourceInstallLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSourceInstall) {
        if (pendingSourceInstall != null) sectionName = CerberusSection.Sources.name
    }
    LaunchedEffect(showRuntime) {
        CerberusSessionSignals.setInGame(context, showRuntime)
        PluviaApp.events.emit(AndroidEvent.SetSystemUIVisibility(!showRuntime))
    }

    fun leaveRuntime() {
        scope.launch { LibraryRepository.endWatched(context) }
        showRuntime = false
    }

    fun handleGameAction(game: LibraryGame) {
        scope.launch {
            busy = true
            notice = null
            when (libraryAction(game.installState)) {
                LibraryAction.OBTAIN -> game.catalogueIdentity?.let { openGame(it) }
                LibraryAction.PLAY, LibraryAction.RUN_INSTALLER -> {
                    if (game.installState == "PENDING") {
                        val latest = repository.settleAfterGuest(context, game.id) ?: game
                        if (latest.installState == "PENDING") {
                            configureGameId = latest.id
                            sectionName = CerberusSection.Library.name
                        } else {
                            launchGame(context, repository, latest, onClickPlay) { notice = it }
                        }
                    } else {
                        launchGame(context, repository, game, onClickPlay) { notice = it }
                    }
                }
                LibraryAction.CONFIRM -> {
                    sectionName = CerberusSection.Library.name
                    notice = context.getString(R.string.cerberus_choose_exe)
                }
                LibraryAction.LOCATE -> importFolder.launch(null)
                LibraryAction.RETRY -> {
                    val resolved = withContext(Dispatchers.IO) {
                        CerberusInstalls.resolveLibraryInstallFolder(game)
                    }
                    if (resolved != null && resolved.path != game.folder) {
                        repository.moveFolder(game.id, resolved.absolutePath)
                    }
                    val latest = game.copy(folder = resolved?.absolutePath ?: game.folder)
                    val inspected = withContext(Dispatchers.IO) {
                        resolved?.let { GameInstaller.inspect(it) }
                    }
                    when {
                        inspected?.state == app.gamenative.install.InstallState.READY -> {
                            val saved = repository.adoptReadyFolder(latest.id, inspected) ?: latest
                            launchGame(context, repository, saved, onClickPlay) { notice = it }
                        }
                        CerberusInstalls.canResumeFitGirlSession(latest) ||
                            inspected?.state == app.gamenative.install.InstallState.AWAITING_SESSION -> {
                            // FAILED FitGirl still has bins under CustomGames — relaunch unpack.
                            if (inspected != null) {
                                repository.recordInstall(
                                    latest.title,
                                    latest.catalogueIdentity,
                                    inspected.copy(
                                        state = app.gamenative.install.InstallState.AWAITING_SESSION,
                                        folder = resolved?.absolutePath ?: inspected.folder,
                                    ),
                                    latest.coverUrl,
                                )
                            }
                            launchGame(
                                context,
                                repository,
                                latest.copy(installState = "AWAITING_SESSION"),
                                onClickPlay,
                            ) { notice = it }
                        }
                        else -> notice = context.getString(R.string.cerberus_install_failed)
                    }
                }
                LibraryAction.WAIT -> notice = context.getString(R.string.cerberus_not_ready)
            }
            busy = false
        }
    }

    fun advanceLauncherOffer() {
        val next = queuedLauncherOffers.removeFirstOrNull()
        if (next == null) {
            pendingLauncherId.value = null
            pendingLauncherTitle.value = ""
        } else {
            pendingLauncherId.value = next.id
            pendingLauncherTitle.value = next.title
        }
    }

    CerberusTheme {
        CerberusAppUpdate(gameRunning = showRuntime || PluviaApp.xEnvironment != null)
        pendingLauncherId.value?.let { libraryId ->
            LauncherOfferDialog(
                gameTitle = pendingLauncherTitle.value,
                onConfirm = {
                    advanceLauncherOffer()
                    scope.launch {
                        val game = withContext(Dispatchers.IO) { repository.find(libraryId) } ?: return@launch
                        LibraryLaunchers.create(context, game)
                    }
                },
                onDecline = { advanceLauncherOffer() },
            )
        }
        if (showRuntime) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CerberusTokens.bgBase),
            ) {
                CerberusTopBar(
                    title = stringResource(R.string.cerberus_runtime),
                    onBack = { leaveRuntime() },
                )
                Box(modifier = Modifier.weight(1f)) {
                    runtime { leaveRuntime() }
                }
            }
            return@CerberusTheme
        }

        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val returnFocus = remember { FocusRequester() }
        LaunchedEffect(showRuntime) {
            if (!showRuntime) runCatching { returnFocus.requestFocus() }
        }
        val destination = section.destination()
        val isSubSection = section == CerberusSection.Sources || section == CerberusSection.Settings

        val pageTitle = when (section) {
            CerberusSection.Home -> stringResource(R.string.cerberus_title)
            CerberusSection.Explore -> stringResource(R.string.cerberus_explore)
            CerberusSection.Library -> stringResource(R.string.cerberus_library)
            CerberusSection.Downloads -> stringResource(R.string.cerberus_downloads)
            CerberusSection.Sources -> stringResource(R.string.sources_title)
            CerberusSection.Settings -> stringResource(R.string.cerberus_settings)
        }
        val pageSubtitle = when (section) {
            CerberusSection.Library -> if (games.isNotEmpty()) {
                stringResource(R.string.cerberus_library_count, games.size)
            } else {
                null
            }
            else -> null
        }

        Scaffold(
            containerColor = CerberusTokens.bgBase,
            contentColor = CerberusTokens.textPrimary,
            topBar = {
                CerberusTopBar(
                    title = pageTitle,
                    subtitle = pageSubtitle,
                    onBack = if (isSubSection) {
                        { goBack() }
                    } else {
                        null
                    },
                    actions = {
                        if (section == CerberusSection.Library) {
                            IconButton(
                                onClick = { importFolder.launch(null) },
                                modifier = Modifier
                                    .size(CerberusTokens.touch)
                                    .cerberusFocusRing(CircleShape),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = stringResource(R.string.cerberus_import_folder),
                                    tint = CerberusTokens.accentLight,
                                )
                            }
                        }
                        if (section != CerberusSection.Settings && !landscape) {
                            IconButton(
                                onClick = { openSection(CerberusSection.Settings) },
                                modifier = Modifier
                                    .size(CerberusTokens.touch)
                                    .cerberusFocusRing(CircleShape),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.cerberus_settings),
                                    tint = CerberusTokens.textSecondary,
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!landscape) {
                    CerberusDestinationBar(
                        selected = destination ?: CerberusDestination.Home,
                        landscape = false,
                        onSelect = {
                            sheetIdentity = null
                            trail.clear()
                            sectionName = it.section().name
                        },
                        focusRequester = returnFocus,
                    )
                }
            },
        ) { padding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                if (landscape) {
                    CerberusDestinationBar(
                        selected = destination ?: CerberusDestination.Home,
                        landscape = true,
                        onSelect = {
                            sheetIdentity = null
                            trail.clear()
                            sectionName = it.section().name
                        },
                        focusRequester = returnFocus,
                        bottomAction = {
                            IconButton(
                                onClick = { openSection(CerberusSection.Settings) },
                                modifier = Modifier
                                    .size(CerberusTokens.touch)
                                    .cerberusFocusRing(CircleShape),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.cerberus_settings),
                                    tint = if (section == CerberusSection.Settings) {
                                        CerberusTokens.accentLight
                                    } else {
                                        CerberusTokens.textSecondary
                                    },
                                )
                            }
                        },
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .background(CerberusTokens.bgBase),
                ) {
                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = CerberusTokens.accentBright,
                            trackColor = CerberusTokens.bgSurfaceHigh,
                        )
                    }
                    notice?.let { msg ->
                        CerberusNoticeBanner(
                            message = msg,
                            onDismiss = { notice = null },
                            modifier = Modifier.padding(
                                horizontal = CerberusTokens.spaceLg,
                                vertical = CerberusTokens.spaceSm,
                            ),
                        )
                    }
                    sessionFailure?.let { message ->
                        AlertDialog(
                            onDismissRequest = { sessionFailure = null },
                            containerColor = CerberusTokens.bgSurfaceElevated,
                            titleContentColor = CerberusTokens.textPrimary,
                            textContentColor = CerberusTokens.textSecondary,
                            shape = RoundedCornerShape(CerberusTokens.radiusXl),
                            title = {
                                Text(
                                    text = stringResource(R.string.cerberus_install_failed),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = CerberusTokens.textPrimary,
                                )
                            },
                            text = {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CerberusTokens.textSecondary,
                                    modifier = Modifier
                                        .heightIn(max = 360.dp)
                                        .verticalScroll(rememberScrollState()),
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { sessionFailure = null }) {
                                    Text(stringResource(R.string.cerberus_close))
                                }
                            },
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        when (section) {
                            CerberusSection.Home -> CerberusHomePane(
                                games = games,
                                onExplore = { openSection(CerberusSection.Explore) },
                                onLibrary = { openSection(CerberusSection.Library) },
                                onSources = { openSection(CerberusSection.Sources) },
                                onRuntime = { showRuntime = true },
                                onImportFolder = { importFolder.launch(null) },
                                onGameAction = { game -> handleGameAction(game) },
                                onOpenGame = { game ->
                                    if (game.catalogueIdentity != null) {
                                        openGame(game.catalogueIdentity)
                                    } else {
                                        openSection(CerberusSection.Library)
                                    }
                                },
                            )

                            CerberusSection.Explore -> CatalogueScreen(
                                onBack = { goBack() },
                                initialIdentity = sheetIdentity,
                                onManageSources = { openSection(CerberusSection.Sources) },
                                onOpenDownloads = { openSection(CerberusSection.Downloads) },
                                onPlayLibraryGame = { game -> handleGameAction(game) },
                                onOpenContainer = { game -> openContainer(game) },
                            )

                            CerberusSection.Library -> CerberusLibraryPane(
                                games = games,
                                onImport = { importFolder.launch(null) },
                                onExplore = { openSection(CerberusSection.Explore) },
                                onOpenSheet = { identity -> openGame(identity) },
                                onAction = { game -> handleGameAction(game) },
                                onRunTraditionalInstaller = { game ->
                                    scope.launch {
                                        launchGame(
                                            context,
                                            repository,
                                            game,
                                            onClickPlay,
                                            traditionalInstaller = true,
                                        ) { notice = it }
                                    }
                                },
                                onSetInstallState = { game, installed ->
                                    scope.launch {
                                        repository.setManualInstallState(context, game.id, installed)
                                    }
                                },
                                configureRequestId = configureGameId,
                                onConfigureRequestConsumed = { configureGameId = null },
                                onChooseExecutable = { game, executable, workingDir, launchArgs ->
                                    scope.launch {
                                        val folder = folderForChoice(context, game) ?: return@launch
                                        val inspection = if (
                                            game.installState == "INSTALLING" ||
                                            game.installState == "AWAITING_SESSION"
                                        ) {
                                            DownloadInstallBridge.confirmInteractive(
                                                folder,
                                                executable,
                                                workingDir,
                                                launchArgs,
                                            )
                                        } else {
                                            GameInstaller.choose(folder, executable, workingDir, launchArgs)
                                        }
                                        repository.recordInstall(
                                            game.title,
                                            game.catalogueIdentity,
                                            inspection,
                                            game.coverUrl,
                                        )
                                    }
                                },
                                onResetProfile = { game ->
                                    scope.launch { repository.resetRuntimeProfile(game.id) }
                                },
                                onFavorite = { game ->
                                    scope.launch { repository.setFavorite(game.id, !game.favorite) }
                                },
                                onRemove = { game, deleteFiles ->
                                    scope.launch {
                                        if (deleteFiles) {
                                            withContext(Dispatchers.IO) {
                                                CerberusInstalls.purgeInstall(
                                                    context,
                                                    repository,
                                                    game,
                                                    deleteFiles = true,
                                                )
                                            }
                                        } else {
                                            repository.remove(game.id, deleteFiles = false)
                                        }
                                    }
                                },
                            )

                            CerberusSection.Downloads -> CerberusDownloadsPane(
                                onInstalled = { notice = it },
                                games = games,
                                onPlay = { game -> handleGameAction(game) },
                                onExplore = { openSection(CerberusSection.Explore) },
                                onRunInstaller = { game -> handleGameAction(game) },
                                onRunTraditionalInstaller = { game ->
                                    scope.launch {
                                        launchGame(
                                            context,
                                            repository,
                                            game,
                                            onClickPlay,
                                            traditionalInstaller = true,
                                        ) { notice = it }
                                    }
                                },
                                onChooseExecutable = { game, executable, workingDir, launchArgs ->
                                    scope.launch {
                                        val folder = folderForChoice(context, game) ?: return@launch
                                        val inspection = if (
                                            game.installState == "INSTALLING" ||
                                            game.installState == "AWAITING_SESSION"
                                        ) {
                                            DownloadInstallBridge.confirmInteractive(
                                                folder,
                                                executable,
                                                workingDir,
                                                launchArgs,
                                            )
                                        } else {
                                            GameInstaller.choose(folder, executable, workingDir, launchArgs)
                                        }
                                        repository.recordInstall(
                                            game.title,
                                            game.catalogueIdentity,
                                            inspection,
                                            game.coverUrl,
                                        )
                                    }
                                },
                            )

                            CerberusSection.Sources -> SourceScreen(
                                onBack = { goBack() },
                            )

                            CerberusSection.Settings -> CerberusSettingsPane(
                                onAdvanced = { onNavigateRoute("settings") },
                                onSources = { openSection(CerberusSection.Sources) },
                                onRuntime = { showRuntime = true },
                                onImportFolder = { importFolder.launch(null) },
                                onToggleOrientation = {
                                    PluviaApp.events.emit(AndroidEvent.RotateLauncherOrientation)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun folderForChoice(context: android.content.Context, game: LibraryGame): File? {
    val recorded = game.folder?.let { File(it) }?.takeIf { it.isDirectory }
    return withContext(Dispatchers.IO) {
        app.gamenative.install.InstalledFolder.resolve(context, game.title, recorded) ?: recorded
    }
}

private suspend fun launchGame(
    context: android.content.Context,
    repository: LibraryRepository,
    game: LibraryGame,
    onClickPlay: (String, Boolean) -> Unit,
    traditionalInstaller: Boolean = false,
    onNotice: (String) -> Unit,
) {
    val folderPath = game.folder
    if (folderPath == null) {
        onNotice(context.getString(R.string.cerberus_not_ready))
        return
    }
    val folder = withContext(Dispatchers.IO) {
        val recorded = File(folderPath)
        val resolved = CerberusInstalls.resolvePlayableFolder(recorded)
            ?: CerberusInstalls.resolvePayloadFolder(recorded)
        if (resolved.isDirectory && resolved.path != recorded.path) {
            val ready = GameInstaller.inspect(resolved)
            if (ready.state == app.gamenative.install.InstallState.READY) {
                repository.adoptReadyFolder(game.id, ready)
            } else {
                repository.moveFolder(game.id, resolved.absolutePath)
            }
        }
        val base = if (resolved.isDirectory) resolved else recorded
        val prepared = CerberusInstalls.prepareRuntime(context, base)
        if (prepared.isDirectory && prepared.path != base.path) {
            repository.moveFolder(game.id, prepared.absolutePath)
        }
        prepared
    }
    if (!folder.isDirectory) {
        onNotice(context.getString(R.string.cerberus_not_ready))
        return
    }
    val finalized = withContext(Dispatchers.IO) {
        val fitGirl = app.gamenative.install.FitGirlExtractor.finalizeIfNeeded(folder)
        if (app.gamenative.install.FreeArcExtractor.isSession(folder) ||
            app.gamenative.install.FreeArcRepackDetector.matches(folder)
        ) {
            app.gamenative.install.FreeArcExtractor.finalizeIfNeeded(folder)
        } else {
            fitGirl
        }
    }
    if (File(finalized.folder).isDirectory && (
        finalized.state == app.gamenative.install.InstallState.READY ||
            finalized.state == app.gamenative.install.InstallState.PENDING ||
            finalized.state == app.gamenative.install.InstallState.AWAITING_SESSION ||
            finalized.state == app.gamenative.install.InstallState.FAILED
        )
    ) {
        repository.recordInstall(game.title, game.catalogueIdentity, finalized, game.coverUrl)
    }
    // Disk state after finalize wins — the pre-tap library row may still say AWAITING_SESSION
    // even when staging already has the game, which would restart the FitGirl guest forever.
    val inspected = finalized
    if (inspected.state == app.gamenative.install.InstallState.FAILED &&
        (app.gamenative.install.FreeArcRepackDetector.matches(folder) ||
            app.gamenative.install.FreeArcExtractor.isSession(folder))
    ) {
        onNotice(inspected.message.ifBlank { context.getString(R.string.cerberus_freearc_failed) })
        return
    }
    val awaiting = inspected.state == app.gamenative.install.InstallState.AWAITING_SESSION
    if (awaiting && traditionalInstaller) {
        val started = app.gamenative.install.DownloadInstallBridge.beginWindowsInstaller(folder)
        if (started.executable == null || started.state == app.gamenative.install.InstallState.FAILED) {
            onNotice(started.message.ifBlank { context.getString(R.string.cerberus_not_ready) })
            return
        }
        repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
    } else if (awaiting) {
        val fitGirl = app.gamenative.install.FitGirlRepackDetector.matches(folder) ||
            File(folder, app.gamenative.install.FitGirlExtractorTool.EXE_NAME).isFile
        if (fitGirl) {
            onNotice(context.getString(R.string.cerberus_fitgirl_extracting))
            val available = runCatching {
                android.os.StatFs(folder.absolutePath).availableBytes
            }.getOrDefault(Long.MAX_VALUE)
            if (!File(folder, app.gamenative.install.FitGirlExtractorTool.EXE_NAME).isFile) {
                val prepared = app.gamenative.install.FitGirlExtractor.prepareSession(
                    context,
                    folder,
                    available,
                )
                if (prepared.state == app.gamenative.install.InstallState.FAILED) {
                    onNotice(prepared.message)
                    return
                }
            }
            val started = DownloadInstallBridge.beginInteractive(folder, context)
            val selected = started.executable
            if (selected != null) {
                GameInstaller.choose(
                    folder,
                    selected,
                    launchArgs = started.launchArgs,
                    source = "FITGIRL",
                    confirmed = false,
                )
            }
            repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
        } else if (
            app.gamenative.install.FreeArcRepackDetector.matches(folder) ||
            app.gamenative.install.FreeArcExtractor.isSession(folder)
        ) {
            onNotice(context.getString(R.string.cerberus_freearc_analyzing))
            val available = runCatching {
                android.os.StatFs(folder.absolutePath).availableBytes
            }.getOrDefault(Long.MAX_VALUE)
            val prepared = app.gamenative.install.FreeArcExtractor.prepareSession(context, folder, available)
            if (prepared.state == app.gamenative.install.InstallState.FAILED) {
                onNotice(prepared.message)
                repository.recordInstall(game.title, game.catalogueIdentity, prepared, game.coverUrl)
                return
            }
            onNotice(context.getString(R.string.cerberus_freearc_extracting))
            val started = app.gamenative.install.FreeArcExtractor.beginInteractive(folder)
            repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
        } else {
            val installer = app.gamenative.install.PayloadLocator.primaryInstaller(GameInstaller.scanExecutables(folder))
                ?.let { File(folder, it.replace('/', File.separatorChar)) }
            if (installer != null && app.gamenative.install.InnoSetupExtractor.isInno(installer)) {
                onNotice(context.getString(R.string.cerberus_archive_extracting_progress, 0))
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                var lastPercent = -1
                val unpacked = app.gamenative.install.InnoSetupExtractor.unpackInstaller(context, folder) { percent ->
                    if (percent <= lastPercent) return@unpackInstaller
                    lastPercent = percent
                    val text = context.getString(R.string.cerberus_archive_extracting_progress, percent)
                    main.post { onNotice(text) }
                }
                if (unpacked != null) {
                    val appId = game.catalogueIdentity?.removePrefix("steam:")?.toLongOrNull()
                    val settled = if (unpacked.state == app.gamenative.install.InstallState.FAILED) {
                        unpacked
                    } else {
                        app.gamenative.download.InstallationPipeline(
                            app.gamenative.download.SteamAppInfoProvider.create(context),
                        ).prepare(
                            folder = File(unpacked.folder),
                            appId = appId,
                            options = app.gamenative.download.DownloadPreferences.options(context),
                            gameName = game.title,
                        )
                    }
                    repository.recordInstall(game.title, game.catalogueIdentity, settled, game.coverUrl)
                    if (settled.state == app.gamenative.install.InstallState.FAILED) {
                        onNotice(settled.message.ifBlank { context.getString(R.string.cerberus_inno_failed) })
                        return
                    }
                    if (settled.state != app.gamenative.install.InstallState.READY) {
                        onNotice(context.getString(R.string.cerberus_choose_exe))
                        return
                    }
                }
            } else if (!openWindowsInstaller(repository, game, folder, onNotice, context.getString(R.string.cerberus_not_ready))) {
                return
            }
        }
    }
    repository.startSession(game.id)
    LibraryRepository.watch(context, game.id)
    val item = withContext(Dispatchers.IO) {
        CerberusInstalls.prepareRuntime(context, folder)
        CustomGameScanner.createLibraryItemFromFolder(folder.absolutePath)
            ?: run {
                CustomGameScanner.invalidateCache()
                CustomGameScanner.createLibraryItemFromFolder(folder.absolutePath)
            }
    }
    if (item == null) {
        onNotice(context.getString(R.string.cerberus_not_ready))
    } else {
        onClickPlay(item.appId, false)
    }
}

/**
 * Extraction did not produce a game. Start the Windows installer inside the container
 * and keep the payload folder recorded so a later Install can find it.
 */
private suspend fun openWindowsInstaller(
    repository: LibraryRepository,
    game: LibraryGame,
    folder: File,
    onNotice: (String) -> Unit,
    notReady: String,
): Boolean {
    val started = DownloadInstallBridge.beginWindowsInstaller(folder)
    if (started.executable == null || started.state == app.gamenative.install.InstallState.FAILED) {
        onNotice(started.message.ifBlank { notReady })
        return false
    }
    repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
    return true
}
