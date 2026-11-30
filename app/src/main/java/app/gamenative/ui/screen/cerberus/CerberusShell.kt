package app.gamenative.ui.screen.cerberus

import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gamenative.PluviaApp
import app.gamenative.R
import app.gamenative.events.AndroidEvent
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.library.libraryAction
import app.gamenative.ui.screen.catalogue.CatalogueScreen
import app.gamenative.ui.screen.sources.SourceScreen
import app.gamenative.utils.CustomGameImporter
import app.gamenative.utils.CustomGameScanner
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CerberusSection { Home, Explore, Library, Downloads, Sources, Settings }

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
    runtime: @Composable (onBack: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { LibraryRepository.create(context) }
    val games by repository.observe().collectAsStateWithLifecycle(emptyList())
    var sectionName by rememberSaveable { mutableStateOf(CerberusSection.Home.name) }
    val section = CerberusSection.valueOf(sectionName)
    var showRuntime by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var sheetIdentity by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
        CerberusSessionSignals.setInGame(context, false)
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
                LibraryAction.OBTAIN -> {
                    sheetIdentity = game.catalogueIdentity
                    sectionName = CerberusSection.Explore.name
                }
                LibraryAction.PLAY, LibraryAction.RUN_INSTALLER -> {
                    launchGame(context, repository, game, onClickPlay) { notice = it }
                }
                LibraryAction.CONFIRM -> {
                    sectionName = CerberusSection.Library.name
                    notice = context.getString(R.string.cerberus_choose_exe)
                }
                LibraryAction.LOCATE -> importFolder.launch(null)
                LibraryAction.RETRY -> notice = context.getString(R.string.cerberus_install_failed)
                LibraryAction.WAIT -> notice = context.getString(R.string.cerberus_not_ready)
            }
            busy = false
        }
    }

    CerberusTheme {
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
                        {
                            sectionName = if (section == CerberusSection.Sources) {
                                CerberusSection.Settings.name
                            } else {
                                CerberusSection.Home.name
                            }
                        }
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
                                onClick = { sectionName = CerberusSection.Settings.name },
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
                            sectionName = it.section().name
                        },
                        focusRequester = returnFocus,
                        bottomAction = {
                            IconButton(
                                onClick = { sectionName = CerberusSection.Settings.name },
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
                    Box(modifier = Modifier.weight(1f)) {
                        when (section) {
                            CerberusSection.Home -> CerberusHomePane(
                                games = games,
                                onExplore = {
                                    sheetIdentity = null
                                    sectionName = CerberusSection.Explore.name
                                },
                                onLibrary = { sectionName = CerberusSection.Library.name },
                                onSources = { sectionName = CerberusSection.Sources.name },
                                onImportFolder = { importFolder.launch(null) },
                                onGameAction = { game -> handleGameAction(game) },
                                onOpenGame = { game ->
                                    if (game.catalogueIdentity != null) {
                                        sheetIdentity = game.catalogueIdentity
                                        sectionName = CerberusSection.Explore.name
                                    } else {
                                        sectionName = CerberusSection.Library.name
                                    }
                                },
                            )

                            CerberusSection.Explore -> CatalogueScreen(
                                onBack = {
                                    sheetIdentity = null
                                    sectionName = CerberusSection.Home.name
                                },
                                initialIdentity = sheetIdentity,
                                onManageSources = { sectionName = CerberusSection.Sources.name },
                                onOpenDownloads = { sectionName = CerberusSection.Downloads.name },
                                onPlayLibraryGame = { game -> handleGameAction(game) },
                                onOpenRuntime = { showRuntime = true },
                            )

                            CerberusSection.Library -> CerberusLibraryPane(
                                games = games,
                                onImport = { importFolder.launch(null) },
                                onExplore = {
                                    sheetIdentity = null
                                    sectionName = CerberusSection.Explore.name
                                },
                                onOpenSheet = { identity ->
                                    sheetIdentity = identity
                                    sectionName = CerberusSection.Explore.name
                                },
                                onAction = { game -> handleGameAction(game) },
                                onChooseExecutable = { game, executable, workingDir, launchArgs ->
                                    scope.launch {
                                        val folder = game.folder?.let { File(it) } ?: return@launch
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
                                    scope.launch { repository.remove(game.id, deleteFiles) }
                                },
                            )

                            CerberusSection.Downloads -> CerberusDownloadsPane(
                                onInstalled = { notice = it },
                                onExplore = {
                                    sheetIdentity = null
                                    sectionName = CerberusSection.Explore.name
                                },
                                onRunInstaller = { game -> handleGameAction(game) },
                                onChooseExecutable = { game, executable, workingDir, launchArgs ->
                                    scope.launch {
                                        val folder = game.folder?.let { File(it) } ?: return@launch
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
                                onBack = { sectionName = CerberusSection.Settings.name },
                            )

                            CerberusSection.Settings -> CerberusSettingsPane(
                                onAdvanced = { onNavigateRoute("settings") },
                                onSources = { sectionName = CerberusSection.Sources.name },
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

private suspend fun launchGame(
    context: android.content.Context,
    repository: LibraryRepository,
    game: LibraryGame,
    onClickPlay: (String, Boolean) -> Unit,
    onNotice: (String) -> Unit,
) {
    val folderPath = game.folder
    if (folderPath == null) {
        onNotice(context.getString(R.string.cerberus_not_ready))
        return
    }
    val relocated = withContext(Dispatchers.IO) {
        CustomGameScanner.migrateToInternalStorage(folderPath) ?: folderPath
    }
    if (relocated != folderPath) {
        repository.moveFolder(game.id, relocated)
    }
    val folder = File(relocated)
    val inspected = GameInstaller.inspect(folder)
    if (inspected.state == app.gamenative.install.InstallState.AWAITING_SESSION || game.installState == "AWAITING_SESSION") {
        val started = DownloadInstallBridge.beginInteractive(folder)
        val installer = started.executable
        if (installer != null) {
            GameInstaller.choose(folder, installer, confirmed = false)
        }
        repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
    }
    repository.startSession(game.id)
    LibraryRepository.watch(context, game.id)
    GameInstaller.install(context, folder)
    val item = CustomGameScanner.createLibraryItemFromFolder(relocated)
    if (item == null) {
        app.gamenative.install.InstallJournal.recordLaunch(folder, false)
        onNotice(context.getString(R.string.cerberus_not_ready))
    } else {
        onClickPlay(item.appId, false)
    }
}
