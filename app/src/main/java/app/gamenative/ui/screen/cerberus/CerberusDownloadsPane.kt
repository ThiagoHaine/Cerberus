package app.gamenative.ui.screen.cerberus

import android.os.Handler
import android.os.Looper
import android.os.StatFs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallDesktop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallState
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentFiles
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
import app.gamenative.torrent.TorrentState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CerberusDownloadsPane(
    onInstalled: (String) -> Unit,
    onExplore: () -> Unit,
    games: List<LibraryGame> = emptyList(),
    onPlay: (LibraryGame) -> Unit = {},
    onRunInstaller: (LibraryGame) -> Unit = {},
    onRunTraditionalInstaller: (LibraryGame) -> Unit = {},
    onChooseExecutable: (LibraryGame, String, String, String) -> Unit = { _, _, _, _ -> },
) {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf<List<TorrentJob>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var filesDialogJob by remember { mutableStateOf<TorrentJob?>(null) }
    var pendingClear by remember { mutableStateOf<LongArray?>(null) }
    var pendingCancel by remember { mutableStateOf<TorrentJob?>(null) }
    var passwordJob by remember { mutableStateOf<TorrentJob?>(null) }
    var passwordRejected by remember { mutableStateOf(false) }
    var installerGame by remember { mutableStateOf<app.gamenative.library.LibraryGame?>(null) }
    var extracting by remember { mutableStateOf(false) }
    var extractingJobId by remember { mutableStateOf<Long?>(null) }
    var extractPercent by remember { mutableStateOf(-1) }
    var recorded by remember { mutableStateOf<List<LibraryGame>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val knownGames = remember(recorded, games) { (recorded + games).distinctBy { it.id } }

    fun gameFor(job: TorrentJob): LibraryGame? = libraryGameFor(job, knownGames)

    suspend fun refresh() {
        runCatching { TorrentEngine.snapshot(context) }
            .onSuccess {
                jobs = it
                failed = false
            }
            .onFailure { failed = true }
    }

    fun install(job: TorrentJob, password: String?) {
        if (extracting) return
        val existing = gameFor(job)
        val saveDir = File(job.saveDir)
        // Library READY + playable folder wins (FitGirl often leaves bins in saveDir while
        // the game lives under CustomGames). playable() rejects stale redist leftovers.
        // After migrate, saveDir may be empty while AWAITING still lives under CustomGames —
        // relaunch that session instead of re-planning an EMPTY torrent folder.
        if (password == null && existing != null &&
            (CerberusInstalls.isReadyForPlay(saveDir, existing) ||
                CerberusInstalls.canResumeFitGirlSession(existing))
        ) {
            onPlay(existing)
            return
        }
        extracting = true
        extractingJobId = job.id
        extractPercent = 0
        passwordJob = null
        val main = Handler(Looper.getMainLooper())
        var lastPercent = -1
        scope.launch {
            val inspection = try {
                withContext(Dispatchers.IO) {
                    CerberusInstalls.run(context, job, password, libraryGame = existing) { percent ->
                        if (percent > lastPercent) {
                            lastPercent = percent
                            main.post {
                                extractPercent = percent
                                onInstalled(context.getString(R.string.cerberus_archive_extracting_progress, percent))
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
            extracting = false
            extractingJobId = null
            extractPercent = -1
            if (inspection.message == DownloadInstallBridge.PASSWORD_REQUIRED) {
                passwordJob = job
                passwordRejected = !password.isNullOrEmpty()
                return@launch
            }
            passwordJob = null
            passwordRejected = false
            if (inspection.state.name == InstallState.READY.name || inspection.state.name == InstallState.AWAITING_SESSION.name) {
                TorrentService.command(context, TorrentService.ACTION_RELEASE, job.id)
            }
            val cover = job.catalogueIdentity
                ?.removePrefix("steam:")
                ?.toIntOrNull()
                ?.let { appId ->
                    runCatching {
                        app.gamenative.catalogue.CatalogueRepository.get(context).details(appId).headerUrl
                    }.getOrNull()
                }
            val saved = LibraryRepository.create(context).recordInstall(
                job.name,
                job.catalogueIdentity,
                inspection,
                cover,
            )
            recorded = listOf(saved) + recorded
            if (inspection.state == InstallState.AWAITING_SESSION ||
                inspection.state == InstallState.PENDING
            ) {
                installerGame = saved
            } else {
                onInstalled(inspection.message)
            }
            refresh()
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(2_000)
        }
    }

    val activeJobs = remember(jobs) {
        jobs.filter {
            it.state == TorrentState.DOWNLOADING ||
                it.state == TorrentState.QUEUED ||
                it.state == TorrentState.PAUSED
        }
    }
    val completedJobs = remember(jobs) {
        jobs.filter { it.state == TorrentState.COMPLETED }
    }
    val otherJobs = remember(jobs) {
        jobs.filter { it.state == TorrentState.FAILED || it.state == TorrentState.CANCELLED }
    }

    if (failed) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(CerberusTokens.spaceLg),
            contentAlignment = Alignment.TopCenter,
        ) {
            CerberusErrorState(
                message = stringResource(R.string.cerberus_downloads_error),
                onRetry = { scope.launch { refresh() } },
            )
        }
        return
    }

    if (jobs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(CerberusTokens.spaceLg),
            contentAlignment = Alignment.Center,
        ) {
            CerberusEmptyState(
                title = stringResource(R.string.cerberus_downloads_empty),
                body = stringResource(R.string.cerberus_downloads_empty_body),
                icon = Icons.Rounded.Download,
                action = stringResource(R.string.cerberus_explore),
                onAction = onExplore,
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        if (activeJobs.isNotEmpty()) {
            item(key = "header_active") {
                CerberusSectionHeader(
                    title = "${stringResource(R.string.cerberus_downloads_active)} (${activeJobs.size})",
                )
            }
            items(activeJobs, key = { "active_${it.id}" }) { job ->
                DownloadJobCard(
                    job = job,
                    onPause = {
                        TorrentService.command(context, TorrentService.ACTION_PAUSE, job.id)
                        scope.launch { refresh() }
                    },
                    onResume = {
                        TorrentService.command(context, TorrentService.ACTION_RESUME, job.id)
                        scope.launch { refresh() }
                    },
                    onCancel = { pendingCancel = job },
                    onInstall = {},
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }

        if (completedJobs.isNotEmpty()) {
            item(key = "header_completed") {
                CerberusSectionHeader(
                    title = "${stringResource(R.string.cerberus_downloads_completed)} (${completedJobs.size})",
                    actionLabel = stringResource(R.string.cerberus_downloads_clear),
                    onAction = { pendingClear = completedJobs.map { it.id }.toLongArray() },
                )
            }
            items(completedJobs, key = { "done_${it.id}" }) { job ->
                DownloadJobCard(
                    job = job,
                    onPause = {},
                    onResume = {},
                    onCancel = { pendingCancel = job },
                    onInstall = { install(job, null) },
                    onPlay = { gameFor(job)?.let(onPlay) },
                    onConfigure = { gameFor(job)?.let { installerGame = it } },
                    installed = gameFor(job),
                    extracting = extractingJobId == job.id,
                    extractPercent = if (extractingJobId == job.id) extractPercent else -1,
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }

        if (otherJobs.isNotEmpty()) {
            item(key = "header_other") {
                CerberusSectionHeader(
                    title = "${stringResource(R.string.cerberus_downloads_other)} (${otherJobs.size})",
                    actionLabel = stringResource(R.string.cerberus_downloads_clear),
                    onAction = { pendingClear = otherJobs.map { it.id }.toLongArray() },
                )
            }
            items(otherJobs, key = { "other_${it.id}" }) { job ->
                DownloadJobCard(
                    job = job,
                    onPause = {},
                    onResume = {
                        TorrentService.command(context, TorrentService.ACTION_RESUME, job.id)
                        scope.launch { refresh() }
                    },
                    onCancel = {
                        pendingClear = longArrayOf(job.id)
                    },
                    onInstall = {},
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }
    }

    installerGame?.let { game ->
        val folder = remember(game.folder, game.title) {
            val recorded = game.folder?.let { File(it) }?.takeIf { it.isDirectory }
            app.gamenative.install.InstalledFolder.resolve(context, game.title, recorded) ?: recorded
        }
        val fitGirl = remember(folder, game.installState) {
            folder != null && (
                app.gamenative.install.FitGirlRepackDetector.matches(folder) ||
                    File(folder, app.gamenative.install.FitGirlExtractorTool.EXE_NAME).isFile
                )
        }
        val freeArc = remember(folder, game.installState, fitGirl) {
            !fitGirl && folder != null && app.gamenative.install.FreeArcRepackDetector.matches(folder)
        }
        val executables = remember(folder, game.installState, fitGirl, freeArc) {
            val all = folder?.let { app.gamenative.install.GameInstaller.inspect(it).executables }.orEmpty()
            if (game.installState == "PENDING") {
                app.gamenative.install.ExtractCompletion.pickerExecutables(all).ifEmpty { all }
            } else if (!fitGirl && !freeArc) {
                all
            } else {
                all.filter {
                    app.gamenative.install.PayloadLocator.isGameExecutable(it)
                }
            }.ifEmpty {
                all.filter {
                    !it.equals(app.gamenative.install.FitGirlExtractorTool.EXE_NAME, true) &&
                        !app.gamenative.install.FreeArcExtractorTool.isLauncherName(it)
                }
            }
        }
        CerberusInstallerDialog(
            game = game,
            executables = executables,
            onDismiss = { installerGame = null },
            onRunWindowsInstaller = {
                installerGame = null
                onRunInstaller(game)
            },
            onRunTraditionalInstaller = {
                installerGame = null
                onRunTraditionalInstaller(game)
            },
            onConfirmExecutable = { exe, workDir, args ->
                installerGame = null
                onChooseExecutable(game, exe, workDir, args)
            },
            fitGirlRepack = fitGirl,
            freeArcRepack = freeArc,
        )
    }

    passwordJob?.let { job ->
        ArchivePasswordDialog(
            title = job.name,
            rejected = passwordRejected,
            onDismiss = {
                passwordJob = null
                passwordRejected = false
            },
            onConfirm = { password -> install(job, password) },
            busy = extracting,
        )
    }

    pendingCancel?.let { job ->
        CancelDownloadDialog(
            title = job.name,
            onDismiss = { pendingCancel = null },
            onConfirm = {
                TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                pendingCancel = null
                scope.launch { refresh() }
            },
        )
    }

    pendingClear?.let { ids ->
        ClearHistoryDialog(
            onDismiss = { pendingClear = null },
            onConfirm = { deleteFiles ->
                val idSet = ids.toSet()
                val cleared = jobs.filter { it.id in idSet }
                pendingClear = null
                scope.launch {
                    if (deleteFiles) {
                        withContext(Dispatchers.IO) {
                            CerberusInstalls.resetInstallsForClearedDownloads(
                                context,
                                LibraryRepository.create(context),
                                cleared,
                            )
                        }
                    }
                    TorrentService.dismiss(context, ids, deleteFiles)
                    refresh()
                }
            },
        )
    }

    filesDialogJob?.let { job ->
        TorrentFilesDialog(
            job = job,
            onDismiss = { filesDialogJob = null },
            onIgnoreIndex = { index, count ->
                TorrentService.ignore(context, job.id, index, count)
                scope.launch { refresh() }
            },
        )
    }
}

@Composable
private fun DownloadJobCard(
    job: TorrentJob,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onSelectFiles: () -> Unit,
    installed: LibraryGame? = null,
    onPlay: () -> Unit = {},
    onConfigure: () -> Unit = {},
    extracting: Boolean = false,
    extractPercent: Int = -1,
) {
    val status = cerberusTorrentStatus(job.state)
    val showingExtract = extracting && extractPercent in 0..100
    val progress = if (showingExtract) {
        extractPercent / 100f
    } else if (job.totalBytes > 0L) {
        (job.downloadedBytes.toFloat() / job.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else if (job.state == TorrentState.COMPLETED) {
        1f
    } else {
        0f
    }
    val hasTorrentFile = remember(job.uri) { File(job.uri).isFile }
    val shape = RoundedCornerShape(CerberusTokens.radiusLg)

    Surface(
        shape = shape,
        color = CerberusTokens.bgSurface,
        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .cerberusFocusRing(shape),
    ) {
        Column(
            modifier = Modifier.padding(CerberusTokens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
            ) {
                CerberusCoverPoster(
                    title = job.name,
                    primaryUrl = steamPortraitCoverUrl(job.catalogueIdentity, null),
                    cornerRadius = CerberusTokens.radiusSm,
                    modifier = Modifier.size(width = 52.dp, height = 74.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                    ) {
                        Text(
                            text = job.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = CerberusTokens.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        CerberusStatusBadge(visual = status)
                    }
                    val sizeLine = if (showingExtract) {
                        stringResource(R.string.cerberus_archive_extracting_progress, extractPercent)
                    } else {
                        buildString {
                            append(formatBytes(job.downloadedBytes))
                            if (job.totalBytes > 0L) {
                                append(" / ")
                                append(formatBytes(job.totalBytes))
                                append(" (${(progress * 100).toInt()}%)")
                            }
                        }
                    }
                    Text(
                        text = sizeLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textSecondary,
                    )
                    if (job.state == TorrentState.DOWNLOADING) {
                        val eta = formatEta(job.etaSeconds)
                        val metrics = buildList {
                            add("↓ ${formatSpeed(job.downloadRate)}")
                            if (job.uploadRate > 0) add("↑ ${formatSpeed(job.uploadRate)}")
                            add(stringResource(R.string.cerberus_downloads_peers, job.peers))
                            if (eta != null) add(stringResource(R.string.cerberus_downloads_eta, eta))
                        }.joinToString(" · ")
                        Text(
                            text = metrics,
                            style = MaterialTheme.typography.labelSmall,
                            color = CerberusTokens.accentLight,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!job.error.isNullOrBlank()) {
                        Text(
                            text = job.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = CerberusTokens.onDangerContainer,
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = when (job.state) {
                    TorrentState.COMPLETED -> CerberusTokens.success
                    TorrentState.FAILED -> CerberusTokens.danger
                    TorrentState.PAUSED -> CerberusTokens.warning
                    else -> CerberusTokens.accentBright
                },
                trackColor = CerberusTokens.bgSurfaceHigh,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (job.state) {
                    TorrentState.COMPLETED -> {
                        val chooseExe = installed?.installState == "PENDING"
                        val ready = remember(job.saveDir, installed?.folder, installed?.installState, chooseExe) {
                            !chooseExe && CerberusInstalls.isReadyForPlay(File(job.saveDir), installed)
                        }
                        CerberusPrimaryButton(
                            text = stringResource(
                                when {
                                    extracting -> R.string.cerberus_archive_extracting
                                    chooseExe || ready -> R.string.cerberus_play
                                    else -> R.string.cerberus_install
                                },
                            ),
                            icon = if (chooseExe || ready) Icons.Rounded.PlayArrow else Icons.Rounded.InstallDesktop,
                            enabled = !extracting,
                            onClick = when {
                                chooseExe -> onConfigure
                                ready -> onPlay
                                else -> onInstall
                            },
                        )
                    }
                    TorrentState.DOWNLOADING, TorrentState.QUEUED -> {
                        CerberusTonalButton(
                            text = stringResource(R.string.cerberus_pause),
                            icon = Icons.Rounded.Pause,
                            onClick = onPause,
                        )
                    }
                    TorrentState.PAUSED -> {
                        CerberusPrimaryButton(
                            text = stringResource(R.string.cerberus_resume),
                            icon = Icons.Rounded.PlayArrow,
                            onClick = onResume,
                        )
                    }
                    TorrentState.FAILED -> {
                        CerberusPrimaryButton(
                            text = stringResource(R.string.cerberus_resume),
                            icon = Icons.Rounded.PlayArrow,
                            onClick = onResume,
                        )
                        CerberusSecondaryButton(
                            text = stringResource(R.string.cerberus_downloads_clear),
                            icon = Icons.Rounded.Close,
                            onClick = onCancel,
                        )
                    }
                    TorrentState.CANCELLED -> {
                        CerberusSecondaryButton(
                            text = stringResource(R.string.cerberus_downloads_clear),
                            icon = Icons.Rounded.Close,
                            onClick = onCancel,
                        )
                    }
                }

                if (hasTorrentFile) {
                    CerberusSecondaryButton(
                        text = stringResource(R.string.cerberus_downloads_files),
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onSelectFiles,
                    )
                }

                Spacer(Modifier.weight(1f))

                if (job.state != TorrentState.CANCELLED && job.state != TorrentState.FAILED) {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .size(CerberusTokens.touch)
                            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusSm)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = CerberusTokens.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentFilesDialog(
    job: TorrentJob,
    onDismiss: () -> Unit,
    onIgnoreIndex: (index: Int, totalCount: Int) -> Unit,
) {
    val entries = remember(job.uri) {
        val file = File(job.uri)
        if (!file.isFile) emptyList() else runCatching { TorrentFiles.listFiles(file.readBytes()) }.getOrDefault(emptyList())
    }
    val ignored = remember(job.ignoredFiles) {
        job.ignoredFiles.split(',').filter { it.isNotBlank() }.toSet()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.cerberus_downloads_files_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
            ) {
                entries.forEach { entry ->
                    val isIgnored = ignored.contains(entry.index.toString())
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CerberusTokens.touch),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = !isIgnored,
                            enabled = !isIgnored,
                            onCheckedChange = { checked ->
                                if (!checked) onIgnoreIndex(entry.index, entries.size)
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = CerberusTokens.accent,
                                uncheckedColor = CerberusTokens.textMuted,
                                checkmarkColor = CerberusTokens.onAccent,
                            ),
                        )
                        Text(
                            text = entry.path,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isIgnored) CerberusTokens.textMuted else CerberusTokens.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(stringResource(R.string.cerberus_close), color = CerberusTokens.accentLight)
            }
        },
    )
}

@Composable
private fun CancelDownloadDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.cerberus_downloads_cancel_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.cerberus_downloads_cancel_body, title),
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textSecondary,
            )
        },
        confirmButton = {
            CerberusPrimaryButton(
                text = stringResource(R.string.cerberus_downloads_cancel_confirm),
                onClick = onConfirm,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
            }
        },
    )
}

@Composable
private fun ClearHistoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (deleteFiles: Boolean) -> Unit,
) {
    var deleteFiles by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.cerberus_downloads_clear_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd)) {
                Text(
                    text = stringResource(R.string.cerberus_downloads_clear_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textSecondary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CerberusTokens.touch),
                ) {
                    Checkbox(
                        checked = deleteFiles,
                        onCheckedChange = { deleteFiles = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = CerberusTokens.danger,
                            uncheckedColor = CerberusTokens.textMuted,
                            checkmarkColor = CerberusTokens.onAccent,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.cerberus_downloads_clear_files),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.textPrimary,
                    )
                }
            }
        },
        confirmButton = {
            CerberusPrimaryButton(
                text = stringResource(R.string.cerberus_remove),
                onClick = { onConfirm(deleteFiles) },
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
            }
        },
    )
}

@Composable
internal fun ArchivePasswordDialog(
    title: String,
    rejected: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(text = stringResource(R.string.cerberus_archive_password_title), style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = CerberusTokens.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    text = stringResource(
                        if (rejected) R.string.cerberus_archive_password_wrong else R.string.cerberus_archive_password_body,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (rejected) CerberusTokens.onDangerContainer else CerberusTokens.textSecondary,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.cerberus_archive_password_hint)) },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(
                                    if (visible) R.string.cerberus_archive_password_hide else R.string.cerberus_archive_password_show,
                                ),
                                tint = CerberusTokens.textSecondary,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = CerberusTokens.textPrimary,
                        unfocusedTextColor = CerberusTokens.textPrimary,
                        cursorColor = CerberusTokens.accentLight,
                        focusedBorderColor = CerberusTokens.accentBright,
                        unfocusedBorderColor = CerberusTokens.borderSubtle,
                        focusedLabelColor = CerberusTokens.accentLight,
                        unfocusedLabelColor = CerberusTokens.textSecondary,
                    ),
                )
            }
        },
        confirmButton = {
            CerberusPrimaryButton(
                text = stringResource(if (busy) R.string.cerberus_archive_extracting else R.string.cerberus_install),
                enabled = password.isNotEmpty() && !busy,
                onClick = { onConfirm(password) },
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
            }
        },
    )
}

private val setupStates = setOf(
    InstallState.AWAITING_SESSION.name,
    InstallState.PENDING.name,
    InstallState.INSTALLING.name,
)

private fun libraryGameFor(job: TorrentJob, games: List<LibraryGame>): LibraryGame? {
    val identity = job.catalogueIdentity?.takeIf { it.isNotBlank() }
    return games.firstOrNull { game ->
        (identity != null && (game.id == identity || game.catalogueIdentity == identity)) ||
            (game.folder != null && File(game.folder).path == File(job.saveDir).path)
    }
}
