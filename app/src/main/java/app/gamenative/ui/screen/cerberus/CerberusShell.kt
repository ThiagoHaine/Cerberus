package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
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
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.StatFs
import app.gamenative.R
import app.gamenative.PluviaApp
import app.gamenative.events.AndroidEvent
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.library.SaveTransfer
import app.gamenative.library.libraryAction
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentFiles
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
import app.gamenative.torrent.TorrentState
import app.gamenative.ui.screen.catalogue.CatalogueScreen
import app.gamenative.ui.screen.sources.SourceScreen
import app.gamenative.utils.CustomGameImporter
import app.gamenative.utils.CustomGameScanner
import java.io.File
import kotlinx.coroutines.launch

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
            }.onFailure { error -> notice = error.message }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        repository.finishOpenSessions()
        repository.reconcileInterrupted()
    }

    fun leaveRuntime() {
        scope.launch { LibraryRepository.endWatched(context) }
        showRuntime = false
    }

    if (showRuntime) {
        Column(Modifier.fillMaxSize().background(CerberusTokens.ink)) {
            TextButton(onClick = { leaveRuntime() }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                Text(stringResource(R.string.cerberus_back), color = CerberusTokens.paper)
            }
            runtime { leaveRuntime() }
        }
        return
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val returnFocus = remember { FocusRequester() }
    LaunchedEffect(showRuntime) {
        if (!showRuntime) runCatching { returnFocus.requestFocus() }
    }
    val destination = section.destination()
    Scaffold(
        containerColor = CerberusTokens.ink,
        topBar = {
            Row(Modifier.fillMaxWidth().background(CerberusTokens.panel).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.cerberus_title), color = CerberusTokens.paper, modifier = Modifier.padding(top = 12.dp))
                Row {
                    TextButton(onClick = { PluviaApp.events.emit(AndroidEvent.RotateLauncherOrientation) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(stringResource(R.string.toggle_orientation), color = CerberusTokens.paper)
                    }
                    IconButton(onClick = { sectionName = CerberusSection.Settings.name }) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.cerberus_settings), tint = CerberusTokens.paper)
                    }
                }
            }
        },
        bottomBar = {
            if (!landscape) {
                CerberusDestinationBar(
                    selected = destination ?: CerberusDestination.Home,
                    landscape = false,
                    onSelect = { sectionName = it.section().name },
                    focusRequester = returnFocus,
                )
            }
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
        if (landscape) {
            CerberusDestinationBar(
                selected = destination ?: CerberusDestination.Home,
                landscape = true,
                onSelect = { sectionName = it.section().name },
                focusRequester = returnFocus,
            )
        }
        Column(
            Modifier
                .weight(1f)
                .padding(16.dp)
                .then(if (section == CerberusSection.Home) Modifier.verticalScroll(rememberScrollState()) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            notice?.let { Text(it, color = CerberusTokens.accent) }
            if (busy) CircularProgressIndicator(color = CerberusTokens.accent)
            when (section) {
                CerberusSection.Home -> HomePane(
                    games,
                    { sectionName = CerberusSection.Explore.name },
                    { sectionName = CerberusSection.Library.name },
                    { showRuntime = true },
                    { sectionName = CerberusSection.Sources.name },
                )
                CerberusSection.Explore -> CatalogueScreen(
                    onBack = {
                        sheetIdentity = null
                        sectionName = CerberusSection.Home.name
                    },
                    initialIdentity = sheetIdentity,
                )
                CerberusSection.Library -> LibraryPane(
                    games = games,
                    onImport = { importFolder.launch(null) },
                    onOpenSheet = { identity ->
                        sheetIdentity = identity
                        sectionName = CerberusSection.Explore.name
                    },
                    onAction = { game ->
                        scope.launch {
                            busy = true
                            notice = null
                            when (libraryAction(game.installState)) {
                                LibraryAction.OBTAIN -> {
                                    sheetIdentity = game.catalogueIdentity
                                    sectionName = CerberusSection.Explore.name
                                }
                                LibraryAction.PLAY, LibraryAction.RUN_INSTALLER -> launchGame(context, repository, game, onClickPlay) { notice = it }
                                LibraryAction.CONFIRM -> notice = context.getString(R.string.cerberus_choose_exe)
                                LibraryAction.LOCATE -> importFolder.launch(null)
                                LibraryAction.RETRY -> notice = context.getString(R.string.cerberus_install_failed)
                                LibraryAction.WAIT -> notice = context.getString(R.string.cerberus_not_ready)
                            }
                            busy = false
                        }
                    },
                    onChoose = { game, executable ->
                        scope.launch {
                            val folder = game.folder?.let { File(it) } ?: return@launch
                            val inspection = if (game.installState == "INSTALLING" || game.installState == "AWAITING_SESSION") {
                                DownloadInstallBridge.confirmInteractive(folder, executable)
                            } else {
                                GameInstaller.choose(folder, executable)
                            }
                            repository.recordInstall(game.title, game.catalogueIdentity, inspection, game.coverUrl)
                        }
                    },
                    onResetProfile = { game -> scope.launch { repository.resetRuntimeProfile(game.id) } },
                    onFavorite = { game -> scope.launch { repository.setFavorite(game.id, !game.favorite) } },
                    onRemove = { game, deleteFiles -> scope.launch { repository.remove(game.id, deleteFiles) } },
                )
                CerberusSection.Downloads -> DownloadsPane(onInstalled = { notice = it })
                CerberusSection.Sources -> SourceScreen(onBack = { sectionName = CerberusSection.Home.name })
                CerberusSection.Settings -> SettingsPane(
                    onAdvanced = { onNavigateRoute("settings") },
                    onSources = { sectionName = CerberusSection.Sources.name },
                    onRuntime = { showRuntime = true },
                )
            }
        }
        }
    }
}

@Composable
private fun HomePane(
    games: List<LibraryGame>,
    onExplore: () -> Unit,
    onLibrary: () -> Unit,
    onRuntime: () -> Unit,
    onSources: () -> Unit,
) {
    CerberusHero(
        title = stringResource(R.string.cerberus_home_lead),
        body = "",
        action = stringResource(R.string.cerberus_explore),
        onAction = onExplore,
    )
    Text(stringResource(R.string.cerberus_recent), color = CerberusTokens.muted)
    if (games.isEmpty()) {
        Text(stringResource(R.string.cerberus_no_recent), color = CerberusTokens.muted)
    } else {
        games.take(6).forEach { game ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch),
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CerberusCover(game.title, game.coverUrl, Modifier.size(72.dp, 96.dp))
                Column(Modifier.weight(1f)) {
                    Text(game.title, color = CerberusTokens.paper, maxLines = 2)
                    Text(game.installState, color = CerberusTokens.muted)
                }
            }
        }
    }
    TextButton(onClick = onLibrary, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
        Text(stringResource(R.string.cerberus_library), color = CerberusTokens.accent)
    }
    TextButton(onClick = onRuntime, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
        Text(stringResource(R.string.cerberus_runtime), color = CerberusTokens.muted)
    }
    Button(onClick = onSources, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
        Text(stringResource(R.string.sources_title))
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
    val folder = File(folderPath)
    if (game.installState == "AWAITING_SESSION") {
        val started = DownloadInstallBridge.beginInteractive(folder)
        val installer = started.executable
        if (installer != null) GameInstaller.choose(folder, installer)
        repository.recordInstall(game.title, game.catalogueIdentity, started, game.coverUrl)
    }
    repository.startSession(game.id)
    LibraryRepository.watch(context, game.id)
    GameInstaller.install(context, folder)
    val item = CustomGameScanner.createLibraryItemFromFolder(folderPath)
    if (item == null) onNotice(context.getString(R.string.cerberus_not_ready))
    else onClickPlay(item.appId, false)
}

@Composable
private fun LibraryPane(
    games: List<LibraryGame>,
    onImport: () -> Unit,
    onOpenSheet: (String) -> Unit,
    onAction: (LibraryGame) -> Unit,
    onChoose: (LibraryGame, String) -> Unit,
    onResetProfile: (LibraryGame) -> Unit,
    onFavorite: (LibraryGame) -> Unit,
    onRemove: (LibraryGame, Boolean) -> Unit,
) {
    var pending by remember { mutableStateOf<LibraryGame?>(null) }
    var saveGame by remember { mutableStateOf<LibraryGame?>(null) }
    var saveMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportSaves = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val game = saveGame
        val folder = game?.folder?.let { File(it) }
        if (uri == null || folder == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val temp = File(context.cacheDir, "cerberus-saves.zip")
                SaveTransfer.exportToZip(folder, "saves", temp)
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    temp.inputStream().use { input -> input.copyTo(output) }
                }
                saveMessage = context.getString(R.string.cerberus_saves_done)
            } catch (error: Exception) {
                saveMessage = error.message
            }
        }
    }
    val importSaves = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = saveGame
        val folder = game?.folder?.let { File(it) }
        if (uri == null || folder == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val temp = File(context.cacheDir, "cerberus-saves-in.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                SaveTransfer.importFromZip(folder, "saves", temp)
                saveMessage = context.getString(R.string.cerberus_saves_done)
            } catch (error: Exception) {
                saveMessage = error.message
            }
        }
    }
    saveMessage?.let { Text(it, color = CerberusTokens.accent) }
    if (games.isNotEmpty()) {
        Button(onClick = onImport, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
            Text(stringResource(R.string.cerberus_import_folder))
        }
    }
    if (games.isEmpty()) {
        CerberusEmptyState(
            title = stringResource(R.string.cerberus_library_empty),
            body = stringResource(R.string.cerberus_no_recent),
            action = stringResource(R.string.cerberus_import_folder),
            onAction = onImport,
        )
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(games, key = { it.id }) { game ->
            val action = libraryAction(game.installState)
            val executables = remember(game.folder, game.installState) {
                game.folder?.let { GameInstaller.inspect(File(it)).executables }.orEmpty()
            }
            Column(
                Modifier.fillMaxWidth().background(CerberusTokens.panel).padding(12.dp).cerberusFocusRing(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CerberusCover(game.title, game.coverUrl, Modifier.fillMaxWidth().height(140.dp))
                Text(game.title, color = CerberusTokens.paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(game.installState, color = CerberusTokens.muted)
                Text(stringResource(R.string.cerberus_play_time, game.playTimeSeconds / 60), color = CerberusTokens.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onAction(game) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(stringResource(actionLabel(action)))
                    }
                    if (game.catalogueIdentity != null) {
                        TextButton(onClick = { onOpenSheet(game.catalogueIdentity) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                            Text(stringResource(R.string.cerberus_open_sheet), color = CerberusTokens.accent)
                        }
                    }
                    TextButton(onClick = { onFavorite(game) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(if (game.favorite) stringResource(R.string.cerberus_unfavorite) else stringResource(R.string.cerberus_favorite), color = CerberusTokens.accent)
                    }
                    TextButton(onClick = { onResetProfile(game) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(stringResource(R.string.cerberus_reset_profile), color = CerberusTokens.paper)
                    }
                    TextButton(onClick = { pending = game }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(stringResource(R.string.cerberus_remove), color = CerberusTokens.paper)
                    }
                    if (game.folder != null) {
                        TextButton(onClick = {
                            saveGame = game
                            exportSaves.launch("${game.title}-saves.zip")
                        }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                            Text(stringResource(R.string.cerberus_export_saves), color = CerberusTokens.paper)
                        }
                        TextButton(onClick = {
                            saveGame = game
                            importSaves.launch(arrayOf("application/zip", "*/*"))
                        }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                            Text(stringResource(R.string.cerberus_import_saves), color = CerberusTokens.paper)
                        }
                    }
                }
                if (action == LibraryAction.CONFIRM) {
                    executables.forEach { executable ->
                        TextButton(onClick = { onChoose(game, executable) }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                            Text(executable, color = CerberusTokens.paper)
                        }
                    }
                }
            }
        }
    }
    pending?.let { game ->
        var deleteFiles by remember(game.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(game.title) },
            text = {
                Column {
                    Text(stringResource(R.string.cerberus_remove_body))
                    Row {
                        Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
                        Text(stringResource(R.string.cerberus_delete_files))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onRemove(game, deleteFiles); pending = null }) {
                    Text(stringResource(R.string.cerberus_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun actionLabel(action: LibraryAction): Int = when (action) {
    LibraryAction.PLAY -> R.string.cerberus_play
    LibraryAction.OBTAIN -> R.string.cerberus_obtain
    LibraryAction.RUN_INSTALLER -> R.string.cerberus_run_installer
    LibraryAction.CONFIRM -> R.string.cerberus_choose_exe
    LibraryAction.LOCATE -> R.string.cerberus_locate
    LibraryAction.RETRY -> R.string.cerberus_retry
    LibraryAction.WAIT -> R.string.cerberus_not_ready
}

@Composable
private fun DownloadsPane(onInstalled: (String) -> Unit) {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf<List<TorrentJob>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        runCatching { jobs = TorrentEngine.snapshot(context) }.onFailure { failed = true }
    }
    if (failed) {
        CerberusErrorState(message = stringResource(R.string.cerberus_downloads_error))
    } else if (jobs.isEmpty()) {
        CerberusEmptyState(
            title = stringResource(R.string.cerberus_downloads_empty),
            body = stringResource(R.string.cerberus_downloads_empty_body),
        )
    }
    jobs.forEach { job ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CerberusDownloadRow(
                name = job.name,
                detail = "${job.state} · ${job.downloadedBytes}/${job.totalBytes} · " +
                    stringResource(R.string.cerberus_download_rates, job.downloadRate, job.uploadRate, job.peers),
                progress = if (job.totalBytes > 0) job.downloadedBytes.toFloat() / job.totalBytes else 0f,
            )
            val entries = remember(job.uri) {
                val file = File(job.uri)
                if (!file.isFile) emptyList() else runCatching { TorrentFiles.listFiles(file.readBytes()) }.getOrDefault(emptyList())
            }
            val ignored = job.ignoredFiles.split(',').filter { it.isNotBlank() }.toSet()
            entries.forEach { entry ->
                if (ignored.contains(entry.index.toString())) {
                    Text(stringResource(R.string.cerberus_ignored_file, entry.path), color = CerberusTokens.muted)
                } else {
                    TextButton(
                        onClick = { TorrentService.ignore(context, job.id, entry.index, entries.size) },
                        modifier = Modifier.heightIn(min = CerberusTokens.touch),
                    ) { Text(stringResource(R.string.cerberus_ignore_file, entry.path), color = CerberusTokens.paper) }
                }
            }
            Row {
                if (job.state == TorrentState.COMPLETED) {
                    TextButton(onClick = {
                        scope.launch {
                            val folder = File(job.saveDir)
                            val available = runCatching { StatFs(folder.absolutePath).availableBytes }.getOrDefault(0L)
                            val inspection = DownloadInstallBridge.execute(DownloadInstallBridge.plan(folder, folder, available))
                            LibraryRepository.create(context).recordInstall(job.name, job.catalogueIdentity, inspection)
                            onInstalled(inspection.message)
                            jobs = TorrentEngine.snapshot(context)
                        }
                    }, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                        Text(stringResource(R.string.cerberus_install), color = CerberusTokens.paper)
                    }
                }
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_PAUSE, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cerberus_pause), color = CerberusTokens.paper) }
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_RESUME, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cerberus_resume), color = CerberusTokens.paper) }
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel), color = CerberusTokens.paper) }
            }
        }
    }
}

@Composable
private fun SettingsPane(
    onAdvanced: () -> Unit,
    onSources: () -> Unit,
    onRuntime: () -> Unit,
) {
    val context = LocalContext.current
    var notices by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.cerberus_settings_body), color = CerberusTokens.muted)
        Button(onClick = onAdvanced, modifier = Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch)) {
            Text(stringResource(R.string.cerberus_advanced_settings))
        }
        Button(onClick = onSources, modifier = Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch)) {
            Text(stringResource(R.string.sources_title))
        }
        Button(onClick = onRuntime, modifier = Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch)) {
            Text(stringResource(R.string.cerberus_runtime))
        }
        Button(onClick = {
            notices = context.assets.open("cerberus/NOTICES.txt").bufferedReader().use { it.readText() }
        }, modifier = Modifier.fillMaxWidth().heightIn(min = CerberusTokens.touch)) {
            Text(stringResource(R.string.cerberus_licenses))
        }
        notices?.let { Text(it, color = CerberusTokens.paper) }
    }
}
