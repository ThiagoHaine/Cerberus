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
import app.gamenative.sources.SourceRepository
import app.gamenative.torrent.TorrentService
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
import kotlinx.coroutines.launch

private enum class AddSourceMode { URL, FILE, PASTE }

@Composable
fun SourceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { SourceRepository.create(context) }
    val scope = rememberCoroutineScope()

    var sources by remember { mutableStateOf<List<DownloadSource>>(emptyList()) }
    var itemCounts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var activeSource by remember { mutableStateOf<DownloadSource?>(null) }
    var candidates by remember { mutableStateOf<List<SourceCandidate>>(emptyList()) }
    var candidateFilter by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var noticeMessage by remember { mutableStateOf<String?>(null) }

    suspend fun reloadSources() {
        val loaded = repository.sources()
        sources = loaded
        itemCounts = loaded.associate { src ->
            src.id to runCatching { repository.candidates(src.id).size }.getOrDefault(0)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { reloadSources() }.onFailure { errorMessage = it.message }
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
                    CerberusPrimaryButton(
                        text = stringResource(R.string.sources_add),
                        icon = Icons.Rounded.Add,
                        onClick = { showAddDialog = true },
                    )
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
                                            TorrentService.enqueue(
                                                context,
                                                selection.uri,
                                                candidate.title,
                                                candidate.catalogueIdentity,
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
                            itemCount = itemCounts[source.id] ?: 0,
                            onToggleEnabled = { enabled ->
                                scope.launch {
                                    repository.setEnabled(source.id, enabled)
                                    reloadSources()
                                }
                            },
                            onOpenItems = {
                                scope.launch {
                                    errorMessage = null
                                    try {
                                        if (source.location != null && (itemCounts[source.id] ?: 0) == 0) {
                                            repository.sync(source.id)
                                            reloadSources()
                                        }
                                        candidates = repository.candidates(source.id)
                                        activeSource = source
                                    } catch (error: SourceException) {
                                        errorMessage = error.message
                                    }
                                }
                            },
                            onSync = {
                                scope.launch {
                                    errorMessage = null
                                    try {
                                        repository.sync(source.id)
                                        reloadSources()
                                        noticeMessage = "${source.name}: ${context.getString(R.string.sources_sync)}"
                                    } catch (error: SourceException) {
                                        errorMessage = error.message
                                    }
                                }
                            },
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
                            repository.add(
                                name = name,
                                location = location?.trim()?.ifBlank { null },
                                document = document?.trim()?.ifBlank { null },
                            )
                            reloadSources()
                            showAddDialog = false
                        } catch (error: SourceException) {
                            errorMessage = error.message
                        } catch (error: Exception) {
                            errorMessage = error.message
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
    itemCount: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenItems: () -> Unit,
    onSync: () -> Unit,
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
                            if (itemCount > 0) {
                                append(" · ")
                                append(stringResource(R.string.sources_items_count, itemCount))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textSecondary,
                        maxLines = 1,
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
                    if (source.location != null) {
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
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(AddSourceMode.URL) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var document by remember { mutableStateOf("") }
    var fileError by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        fileError = null
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            fileError = context.getString(R.string.cerberus_source_file_empty)
        } else {
            document = text
            onAdd(name.ifBlank { "JSON" }, null, text)
        }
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

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sources_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors,
                )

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
                            text = stringResource(R.string.cerberus_pick_source_file),
                            icon = Icons.Rounded.UploadFile,
                            onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.fillMaxWidth(),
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
            if (mode != AddSourceMode.FILE) {
                CerberusPrimaryButton(
                    text = stringResource(R.string.sources_add),
                    enabled = name.isNotBlank() && (
                        (mode == AddSourceMode.URL && url.isNotBlank()) ||
                            (mode == AddSourceMode.PASTE && document.isNotBlank())
                        ),
                    onClick = {
                        onAdd(
                            name,
                            if (mode == AddSourceMode.URL) url else null,
                            if (mode == AddSourceMode.PASTE) document else null,
                        )
                    },
                )
            }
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
