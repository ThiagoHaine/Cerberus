package app.gamenative.ui.screen.sources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.sources.DownloadSource
import app.gamenative.sources.SourceCandidate
import app.gamenative.sources.SourceException
import app.gamenative.sources.SourceInstallLinks
import app.gamenative.sources.SourceRepository
import app.gamenative.sources.SourceSyncProgress
import app.gamenative.sources.sourceErrorText
import app.gamenative.torrent.TorrentService
import app.gamenative.ui.screen.cerberus.CerberusDownloadConfirmDialog
import app.gamenative.ui.screen.cerberus.CerberusEmptyState
import app.gamenative.ui.screen.cerberus.CerberusErrorState
import app.gamenative.ui.screen.cerberus.CerberusFilterChip
import app.gamenative.ui.screen.cerberus.CerberusNoticeBanner
import app.gamenative.ui.screen.cerberus.CerberusPrimaryButton
import app.gamenative.ui.screen.cerberus.CerberusSearchField
import app.gamenative.ui.screen.cerberus.CerberusSecondaryButton
import app.gamenative.ui.screen.cerberus.CerberusSectionHeader
import app.gamenative.ui.screen.cerberus.CerberusTheme
import app.gamenative.ui.screen.cerberus.CerberusTokens
import app.gamenative.ui.screen.cerberus.CerberusTonalButton
import app.gamenative.ui.screen.cerberus.cerberusFocusRing
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AddSourceMode { URL, FILE, PASTE }

private data class PendingDownload(val title: String, val uri: String, val identity: String?)

@Composable
fun SourceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { SourceRepository.create(context) }
    val scope = rememberCoroutineScope()
    val progressMap by repository.progress.collectAsStateWithLifecycle()
    val pendingInstall by SourceInstallLinks.pending.collectAsStateWithLifecycle()

    var sources by remember { mutableStateOf<List<DownloadSource>>(emptyList()) }
    var activeSource by remember { mutableStateOf<DownloadSource?>(null) }
    var candidates by remember { mutableStateOf<List<SourceCandidate>>(emptyList()) }
    var candidateFilter by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var noticeMessage by remember { mutableStateOf<String?>(null) }
    var pendingDownload by remember { mutableStateOf<PendingDownload?>(null) }
    var challengeSource by remember { mutableStateOf<DownloadSource?>(null) }

    suspend fun reloadSources() {
        sources = repository.sources()
        val current = activeSource ?: return
        val fresh = sources.firstOrNull { it.id == current.id }
        if (fresh == null) {
            activeSource = null
            candidates = emptyList()
        } else {
            activeSource = fresh
        }
    }

    /** Mesmo caminho do separador URL: grava a fonte e dispara o sync. */
    suspend fun addUrlAndSync(rawUrl: String, preferredName: String = "") {
        val url = rawUrl.trim()
        require(url.isNotEmpty()) { "URL is blank" }
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val label = preferredName.trim().ifBlank { host }.ifBlank { "Fonte" }
        val created = repository.add(name = label, location = url)
        repository.startSync(created.id)
    }

    var syncingIds by remember { mutableStateOf(emptySet<Long>()) }
    var autoOpenedForbidden by remember { mutableStateOf(emptySet<Long>()) }

    LaunchedEffect(Unit) {
        runCatching { reloadSources() }.onFailure { errorMessage = sourceErrorText(context, "INVALID") }
    }

    LaunchedEffect(progressMap.keys) {
        val finished = syncingIds - progressMap.keys
        // Novo sync: permite reabrir o challenge se voltar a dar 403.
        autoOpenedForbidden = autoOpenedForbidden - progressMap.keys
        syncingIds = progressMap.keys
        runCatching { reloadSources() }
        val activeId = activeSource?.id
        if (activeId != null && activeId in finished) {
            candidates = runCatching { repository.candidates(activeId) }.getOrDefault(candidates)
        }
        if (challengeSource == null) {
            for (id in finished) {
                if (id in autoOpenedForbidden) continue
                val source = sources.firstOrNull { it.id == id } ?: continue
                if (source.lastError == "FORBIDDEN" && !source.location.isNullOrBlank()) {
                    autoOpenedForbidden = autoOpenedForbidden + id
                    challengeSource = source
                    break
                }
            }
        }
    }

    CerberusTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CerberusTokens.bgBase)
                .padding(horizontal = CerberusTokens.spaceLg),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Spacer(Modifier.height(CerberusTokens.spaceXs))

            // Barra de ação sem repetir o título da TopBar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (activeSource != null) {
                        activeSource!!.name
                    } else {
                        stringResource(R.string.sources_items_count, sources.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (activeSource != null) {
                    CerberusSecondaryButton(
                        text = stringResource(R.string.cerberus_back),
                        onClick = {
                            activeSource = null
                            candidates = emptyList()
                            candidateFilter = ""
                        },
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                        if (sources.any { !it.location.isNullOrBlank() }) {
                            CerberusSecondaryButton(
                                text = stringResource(R.string.sources_sync_all),
                                onClick = { repository.startSyncEnabled() },
                            )
                        }
                        CerberusPrimaryButton(
                            text = stringResource(R.string.sources_add),
                            icon = Icons.Rounded.Add,
                            onClick = { showAddDialog = true },
                        )
                    }
                }
            }

            noticeMessage?.let { msg ->
                CerberusNoticeBanner(message = msg, onDismiss = { noticeMessage = null })
            }
            errorMessage?.let { msg ->
                CerberusErrorState(message = msg, onRetry = { scope.launch { reloadSources() } })
            }

            if (activeSource != null) {
                // Visualização dos itens de uma fonte específica
                CerberusSearchField(
                    value = candidateFilter,
                    onValueChange = { candidateFilter = it },
                    placeholder = stringResource(R.string.sources_filter_items),
                    onSearch = {},
                )
                val visibleCandidates = remember(candidates, candidateFilter) {
                    val needle = candidateFilter.trim()
                    if (needle.isEmpty()) candidates
                    else candidates.filter { it.title.contains(needle, ignoreCase = true) }
                }
                if (visibleCandidates.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CerberusEmptyState(
                            title = stringResource(R.string.catalogue_no_results),
                            body = stringResource(R.string.catalogue_no_results_body),
                            icon = Icons.Rounded.Source,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = CerberusTokens.spaceXl),
                        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                    ) {
                        items(visibleCandidates, key = { it.id }) { candidate ->
                            SourceCandidateCard(
                                candidate = candidate,
                                onDownload = {
                                    scope.launch {
                                        try {
                                            val selection = repository.select(candidate.id)
                                            repository.markHandedToTorrent(selection.candidateId)
                                            pendingDownload = PendingDownload(
                                                title = candidate.title,
                                                uri = selection.uri,
                                                identity = candidate.catalogueIdentity,
                                            )
                                            noticeMessage = context.getString(
                                                R.string.sources_download_started,
                                                candidate.title,
                                            )
                                        } catch (error: Exception) {
                                            errorMessage = error.message
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            } else if (sources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CerberusEmptyState(
                        title = stringResource(R.string.sources_empty),
                        body = stringResource(R.string.sources_empty_body),
                        icon = Icons.Rounded.Source,
                        action = stringResource(R.string.sources_add),
                        onAction = { showAddDialog = true },
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = CerberusTokens.spaceXl),
                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                ) {
                    items(sources, key = { it.id }) { source ->
                        SourceCard(
                            source = source,
                            progress = progressMap[source.id],
                            onToggleEnabled = { enabled ->
                                scope.launch {
                                    repository.setEnabled(source.id, enabled)
                                    reloadSources()
                                }
                            },
                            onOpenItems = {
                                scope.launch {
                                    errorMessage = null
                                    if (source.location != null && source.indexedCount == 0 && progressMap[source.id] == null) {
                                        repository.startSync(source.id)
                                    }
                                    candidates = runCatching { repository.candidates(source.id) }.getOrDefault(emptyList())
                                    activeSource = source
                                }
                            },
                            onSync = { repository.startSync(source.id) },
                            onCancel = { repository.requestCancel(source.id) },
                            onRemove = {
                                scope.launch {
                                    repository.remove(source.id)
                                    reloadSources()
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showAddDialog) {
            AddSourceDialog(
                onDismiss = { showAddDialog = false },
                onAdd = { name, location, document ->
                    scope.launch {
                        errorMessage = null
                        try {
                            val pasted = document?.trim()?.ifBlank { null }
                            val url = location?.trim()?.ifBlank { null }
                            if (pasted != null) {
                                repository.add(name = name, location = url, document = pasted)
                            } else if (url != null) {
                                addUrlAndSync(url, preferredName = name)
                            } else {
                                errorMessage = sourceErrorText(context, "INVALID")
                                return@launch
                            }
                            reloadSources()
                            showAddDialog = false
                        } catch (error: SourceException) {
                            errorMessage = sourceErrorText(context, error.code)
                        } catch (error: Exception) {
                            errorMessage = error.message
                        }
                    }
                },
                onAddFile = { name, stream ->
                    scope.launch {
                        errorMessage = null
                        try {
                            stream.use {
                                repository.addStream(name.ifBlank { "JSON" }, document = it)
                            }
                            reloadSources()
                            showAddDialog = false
                        } catch (error: SourceException) {
                            errorMessage = sourceErrorText(context, error.code)
                        } catch (error: Exception) {
                            errorMessage = error.message
                        }
                    }
                },
            )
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
                },
            )
        }

        pendingInstall?.let { urls ->
            AlertDialog(
                onDismissRequest = { SourceInstallLinks.clear() },
                containerColor = CerberusTokens.bgSurfaceElevated,
                titleContentColor = CerberusTokens.textPrimary,
                shape = RoundedCornerShape(CerberusTokens.radiusXl),
                title = { Text(stringResource(R.string.sources_confirm_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                        Text(
                            text = stringResource(R.string.sources_confirm_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CerberusTokens.textSecondary,
                        )
                        urls.forEach { url ->
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodySmall,
                                color = CerberusTokens.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                confirmButton = {
                    CerberusPrimaryButton(
                        text = stringResource(R.string.sources_confirm_add),
                        onClick = {
                            val accepted = urls
                            SourceInstallLinks.clear()
                            scope.launch {
                                errorMessage = null
                                try {
                                    // Mesmo caminho do separador URL — sem check/sync à parte.
                                    accepted.forEach { url -> addUrlAndSync(url) }
                                    reloadSources()
                                } catch (error: SourceException) {
                                    errorMessage = sourceErrorText(context, error.code)
                                    reloadSources()
                                } catch (error: Exception) {
                                    errorMessage = error.message
                                    reloadSources()
                                }
                            }
                        },
                    )
                },
                dismissButton = {
                    TextButton(onClick = { SourceInstallLinks.clear() }) {
                        Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
                    }
                },
            )
        }

        val challenge = challengeSource
        val challengeUrl = challenge?.location?.trim().orEmpty()
        if (challenge != null && challengeUrl.isNotEmpty()) {
            SourceChallengeWebViewDialog(
                url = challengeUrl,
                cacheDir = File(context.cacheDir, "source-challenge").also { it.mkdirs() },
                onDismissRequest = { challengeSource = null },
                onCaptured = { file ->
                    val sourceId = challenge.id
                    challengeSource = null
                    scope.launch {
                        errorMessage = null
                        try {
                            withContext(Dispatchers.IO) {
                                file.inputStream().use { stream ->
                                    repository.replace(
                                        sourceId = sourceId,
                                        document = stream,
                                        renameFromDocument = true,
                                    )
                                }
                            }
                            reloadSources()
                        } catch (error: SourceException) {
                            errorMessage = sourceErrorText(context, error.code)
                        } catch (error: Exception) {
                            errorMessage = error.message
                        } finally {
                            file.delete()
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SourceCard(
    source: DownloadSource,
    progress: SourceSyncProgress?,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenItems: () -> Unit,
    onSync: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(CerberusTokens.radiusLg)

    Surface(
        onClick = onOpenItems,
        shape = shape,
        color = CerberusTokens.bgSurface,
        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .cerberusFocusRing(shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CerberusTokens.spaceLg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (source.enabled) CerberusTokens.accentContainer else CerberusTokens.bgSurfaceElevated,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Source,
                    contentDescription = null,
                    tint = if (source.enabled) CerberusTokens.accentLight else CerberusTokens.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = source.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = CerberusTokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (source.enabled) CerberusTokens.success else CerberusTokens.textMuted),
                    )
                    Text(
                        text = buildString {
                            append(
                                stringResource(
                                    if (source.enabled) R.string.sources_active else R.string.sources_inactive,
                                ),
                            )
                            append(" · ")
                            append(stringResource(R.string.sources_indexed_count, source.indexedCount))
                            if (source.lastSkipped > 0) {
                                append(" · ")
                                append(stringResource(R.string.sources_skipped_count, source.lastSkipped))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = when {
                        progress != null -> stringResource(
                                when (progress.phase) {
                                    DownloadSource.SYNC_DOWNLOADING -> R.string.sources_state_downloading
                                    DownloadSource.SYNC_INDEXING -> R.string.sources_state_indexing
                                    else -> R.string.sources_state_processing
                                },
                            )
                            source.revision <= 0L -> stringResource(R.string.sources_never_synced)
                            source.syncState == DownloadSource.SYNC_FAILED -> stringResource(R.string.sources_state_failed)
                            source.syncState == DownloadSource.SYNC_CANCELLED -> stringResource(R.string.sources_state_cancelled)
                            else -> stringResource(
                                R.string.sources_updated_at,
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(source.updatedAt)),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (progress != null) {
                        val fraction = progress.bytesTotal?.takeIf { it > 0 }?.let { total ->
                            (progress.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        }
                        if (fraction == null) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = CerberusTokens.accentBright,
                                trackColor = CerberusTokens.bgSurfaceHigh,
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth(),
                                color = CerberusTokens.accentBright,
                                trackColor = CerberusTokens.bgSurfaceHigh,
                            )
                        }
                    }
                    if (progress == null && !source.lastError.isNullOrBlank()) {
                        Text(
                            text = sourceErrorText(LocalContext.current, source.lastError),
                            style = MaterialTheme.typography.bodySmall,
                            color = CerberusTokens.onDangerContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
            }

            Switch(
                checked = source.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CerberusTokens.onAccent,
                    checkedTrackColor = CerberusTokens.accent,
                    uncheckedThumbColor = CerberusTokens.textSecondary,
                    uncheckedTrackColor = CerberusTokens.bgSurfaceHigh,
                    uncheckedBorderColor = CerberusTokens.borderStrong,
                ),
            )

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(CerberusTokens.touch)
                        .cerberusFocusRing(CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.cerberus_more_options),
                        tint = CerberusTokens.textSecondary,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(CerberusTokens.bgSurfaceElevated),
                ) {
                    val itemColors = MenuDefaults.itemColors(
                        textColor = CerberusTokens.textPrimary,
                        leadingIconColor = CerberusTokens.textSecondary,
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sources_view_items)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.List, contentDescription = null) },
                        colors = itemColors,
                        onClick = {
                            menuExpanded = false
                            onOpenItems()
                        },
                    )
                    if (progress != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sources_cancel_sync)) },
                            leadingIcon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                            colors = itemColors,
                            onClick = {
                                menuExpanded = false
                                onCancel()
                            },
                        )
                    } else if (source.location != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sources_sync)) },
                            leadingIcon = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                            colors = itemColors,
                            onClick = {
                                menuExpanded = false
                                onSync()
                            },
                        )
                    }
                    HorizontalDivider(color = CerberusTokens.borderSubtle)
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.cerberus_remove),
                                color = CerberusTokens.onDangerContainer,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = CerberusTokens.onDangerContainer,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceCandidateCard(
    candidate: SourceCandidate,
    onDownload: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(CerberusTokens.radiusMd),
        color = CerberusTokens.bgSurface,
        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CerberusTokens.spaceMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = CerberusTokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusLabel = when {
                    candidate.catalogueIdentity != null -> stringResource(R.string.sources_status_linked)
                    candidate.ambiguous -> stringResource(R.string.sources_status_ambiguous)
                    else -> stringResource(R.string.sources_status_unlinked)
                }
                val meta = listOfNotNull(candidate.fileSize, candidate.uploadDate, statusLabel)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = CerberusTokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CerberusTonalButton(
                text = stringResource(R.string.catalogue_download),
                icon = Icons.Rounded.Download,
                onClick = onDownload,
            )
        }
    }
}

@Composable
private fun AddSourceDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, location: String?, document: String?) -> Unit,
    onAddFile: (name: String, document: java.io.InputStream) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(AddSourceMode.URL) }
    var url by remember { mutableStateOf("") }
    var document by remember { mutableStateOf("") }
    var pickedUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pickedLabel by remember { mutableStateOf<String?>(null) }
    var fileError by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        fileError = null
        pickedUri = uri
        pickedLabel = uri.lastPathSegment?.substringAfterLast('/') ?: "JSON"
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = CerberusTokens.textPrimary,
        unfocusedTextColor = CerberusTokens.textPrimary,
        cursorColor = CerberusTokens.accentLight,
        focusedBorderColor = CerberusTokens.accentBright,
        unfocusedBorderColor = CerberusTokens.borderSubtle,
        focusedLabelColor = CerberusTokens.accentLight,
        unfocusedLabelColor = CerberusTokens.textSecondary,
        focusedContainerColor = CerberusTokens.bgSurface,
        unfocusedContainerColor = CerberusTokens.bgSurface,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.sources_add),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                ) {
                    CerberusFilterChip(
                        label = stringResource(R.string.sources_tab_url),
                        selected = mode == AddSourceMode.URL,
                        onClick = { mode = AddSourceMode.URL },
                        modifier = Modifier.weight(1f),
                    )
                    CerberusFilterChip(
                        label = stringResource(R.string.sources_tab_file),
                        selected = mode == AddSourceMode.FILE,
                        onClick = { mode = AddSourceMode.FILE },
                        modifier = Modifier.weight(1f),
                    )
                    CerberusFilterChip(
                        label = stringResource(R.string.sources_tab_paste),
                        selected = mode == AddSourceMode.PASTE,
                        onClick = { mode = AddSourceMode.PASTE },
                        modifier = Modifier.weight(1f),
                    )
                }

                when (mode) {
                    AddSourceMode.URL -> {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            label = { Text(stringResource(R.string.sources_url_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = fieldColors,
                        )
                    }
                    AddSourceMode.FILE -> {
                        CerberusTonalButton(
                            text = pickedLabel ?: stringResource(R.string.cerberus_pick_source_file),
                            icon = Icons.Rounded.UploadFile,
                            onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.sources_name_from_document),
                            style = MaterialTheme.typography.bodySmall,
                            color = CerberusTokens.textSecondary,
                        )
                    }
                    AddSourceMode.PASTE -> {
                        OutlinedTextField(
                            value = document,
                            onValueChange = { document = it },
                            label = { Text(stringResource(R.string.sources_document_hint)) },
                            minLines = 4,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                            colors = fieldColors,
                        )
                    }
                }

                fileError?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.onDangerContainer,
                    )
                }
            }
        },
        confirmButton = {
            val ready = when (mode) {
                AddSourceMode.URL -> url.isNotBlank()
                AddSourceMode.PASTE -> document.isNotBlank()
                AddSourceMode.FILE -> pickedUri != null
            }
            CerberusPrimaryButton(
                text = stringResource(R.string.sources_add),
                enabled = ready,
                onClick = {
                    when (mode) {
                        AddSourceMode.FILE -> {
                            val uri = pickedUri ?: return@CerberusPrimaryButton
                            scope.launch {
                                val opened = withContext(Dispatchers.IO) {
                                    context.contentResolver.openInputStream(uri)
                                }
                                if (opened == null) {
                                    fileError = context.getString(R.string.cerberus_source_file_empty)
                                    return@launch
                                }
                                onAddFile("", opened)
                            }
                        }
                        else -> onAdd(
                            "",
                            if (mode == AddSourceMode.URL) url else null,
                            if (mode == AddSourceMode.PASTE) document else null,
                        )
                    }
                },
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
