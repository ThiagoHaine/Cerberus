package app.gamenative.ui.screen.cerberus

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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.library.LibraryRepository
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentFiles
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
import app.gamenative.torrent.TorrentState
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun CerberusDownloadsPane(
    onInstalled: (String) -> Unit,
    onExplore: () -> Unit,
) {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf<List<TorrentJob>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var filesDialogJob by remember { mutableStateOf<TorrentJob?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        runCatching { TorrentEngine.snapshot(context) }
            .onSuccess {
                jobs = it
                failed = false
            }
            .onFailure { failed = true }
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
                    onCancel = {
                        TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                        scope.launch { refresh() }
                    },
                    onInstall = {},
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }

        if (completedJobs.isNotEmpty()) {
            item(key = "header_completed") {
                CerberusSectionHeader(
                    title = "${stringResource(R.string.cerberus_downloads_completed)} (${completedJobs.size})",
                )
            }
            items(completedJobs, key = { "done_${it.id}" }) { job ->
                DownloadJobCard(
                    job = job,
                    onPause = {},
                    onResume = {},
                    onCancel = {
                        TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                        scope.launch { refresh() }
                    },
                    onInstall = {
                        scope.launch {
                            val folder = File(job.saveDir)
                            val available = runCatching { StatFs(folder.absolutePath).availableBytes }.getOrDefault(0L)
                            val extracted = DownloadInstallBridge.execute(
                                DownloadInstallBridge.plan(folder, folder, available),
                                removeArchives = app.gamenative.download.DownloadPreferences.removeArchivesAfterInstall(context),
                            )
                            val appId = job.catalogueIdentity?.removePrefix("steam:")?.toLongOrNull()
                            val inspection = if (extracted.state == app.gamenative.install.InstallState.FAILED) {
                                extracted
                            } else {
                                app.gamenative.download.InstallationPipeline(
                                    app.gamenative.download.SteamAppInfoProvider.create(context),
                                ).prepare(
                                    folder = File(extracted.folder),
                                    appId = appId,
                                    options = app.gamenative.download.DownloadPreferences.options(context),
                                    gameName = job.name,
                                )
                            }
                            if (inspection.state.name == "READY" || inspection.state.name == "AWAITING_SESSION") {
                                TorrentService.command(context, TorrentService.ACTION_RELEASE, job.id)
                            }
                            LibraryRepository.create(context).recordInstall(
                                job.name,
                                job.catalogueIdentity,
                                inspection,
                            )
                            onInstalled(inspection.message)
                            refresh()
                        }
                    },
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }

        if (otherJobs.isNotEmpty()) {
            item(key = "header_other") {
                CerberusSectionHeader(
                    title = "${stringResource(R.string.cerberus_downloads_other)} (${otherJobs.size})",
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
                        TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                        scope.launch { refresh() }
                    },
                    onInstall = {},
                    onSelectFiles = { filesDialogJob = job },
                )
            }
        }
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
) {
    val status = cerberusTorrentStatus(job.state)
    val progress = if (job.totalBytes > 0L) {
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
                    val sizeLine = buildString {
                        append(formatBytes(job.downloadedBytes))
                        if (job.totalBytes > 0L) {
                            append(" / ")
                            append(formatBytes(job.totalBytes))
                            append(" (${(progress * 100).toInt()}%)")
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
                        CerberusPrimaryButton(
                            text = stringResource(R.string.cerberus_install),
                            icon = Icons.Rounded.InstallDesktop,
                            onClick = onInstall,
                        )
                    }
                    TorrentState.DOWNLOADING, TorrentState.QUEUED -> {
                        CerberusTonalButton(
                            text = stringResource(R.string.cerberus_pause),
                            icon = Icons.Rounded.Pause,
                            onClick = onPause,
                        )
                    }
                    TorrentState.PAUSED, TorrentState.FAILED -> {
                        CerberusPrimaryButton(
                            text = stringResource(R.string.cerberus_resume),
                            icon = Icons.Rounded.PlayArrow,
                            onClick = onResume,
                        )
                    }
                    TorrentState.CANCELLED -> Unit
                }

                if (hasTorrentFile) {
                    CerberusSecondaryButton(
                        text = stringResource(R.string.cerberus_downloads_files),
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onSelectFiles,
                    )
                }

                Spacer(Modifier.weight(1f))

                if (job.state != TorrentState.CANCELLED) {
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
