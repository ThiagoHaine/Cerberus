package app.gamenative.ui.screen.cerberus

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.install.GameInstaller
import app.gamenative.library.LibraryAction
import app.gamenative.library.LibraryGame
import app.gamenative.library.SaveTransfer
import app.gamenative.library.libraryAction
import java.io.File
import kotlinx.coroutines.launch

private enum class LibraryFilter { ALL, READY, FAVORITES }

@Composable
internal fun CerberusLibraryPane(
    games: List<LibraryGame>,
    onImport: () -> Unit,
    onExplore: () -> Unit,
    onOpenSheet: (String) -> Unit,
    onAction: (LibraryGame) -> Unit,
    onRunTraditionalInstaller: (LibraryGame) -> Unit = {},
    onChooseExecutable: (LibraryGame, String, String, String) -> Unit,
    onSetInstallState: (LibraryGame, Boolean) -> Unit = { _, _ -> },
    configureRequestId: String? = null,
    onConfigureRequestConsumed: () -> Unit = {},
    onResetProfile: (LibraryGame) -> Unit,
    onFavorite: (LibraryGame) -> Unit,
    onRemove: (LibraryGame, Boolean) -> Unit,
) {
    var filterName by rememberSaveable { mutableStateOf(LibraryFilter.ALL.name) }
    val filter = LibraryFilter.valueOf(filterName)
    var pendingRemove by remember { mutableStateOf<LibraryGame?>(null) }
    var installerGame by remember { mutableStateOf<LibraryGame?>(null) }
    androidx.compose.runtime.LaunchedEffect(configureRequestId, games) {
        val id = configureRequestId ?: return@LaunchedEffect
        val game = games.firstOrNull { it.id == id } ?: return@LaunchedEffect
        installerGame = game
        onConfigureRequestConsumed()
    }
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

    val filteredGames = remember(games, filter) {
        when (filter) {
            LibraryFilter.ALL -> games
            LibraryFilter.READY -> games.filter { it.installState == "READY" }
            LibraryFilter.FAVORITES -> games.filter { it.favorite }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
    ) {
        Spacer(Modifier.height(CerberusTokens.spaceXs))

        saveMessage?.let { msg ->
            CerberusNoticeBanner(message = msg, onDismiss = { saveMessage = null })
        }

        // Barra de filtros limpa (todos os chips visíveis sem corte)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
        ) {
            item {
                CerberusFilterChip(
                    label = stringResource(R.string.cerberus_library_filter_all),
                    selected = filter == LibraryFilter.ALL,
                    onClick = { filterName = LibraryFilter.ALL.name },
                )
            }
            item {
                CerberusFilterChip(
                    label = stringResource(R.string.cerberus_library_filter_ready),
                    selected = filter == LibraryFilter.READY,
                    onClick = { filterName = LibraryFilter.READY.name },
                )
            }
            item {
                CerberusFilterChip(
                    label = stringResource(R.string.cerberus_library_filter_favorites),
                    selected = filter == LibraryFilter.FAVORITES,
                    onClick = { filterName = LibraryFilter.FAVORITES.name },
                )
            }
        }

        if (games.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CerberusEmptyState(
                    title = stringResource(R.string.cerberus_library_empty),
                    body = stringResource(R.string.cerberus_library_empty_body),
                    icon = Icons.Rounded.SportsEsports,
                    action = stringResource(R.string.cerberus_explore),
                    onAction = onExplore,
                )
            }
        } else if (filteredGames.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CerberusEmptyState(
                    title = stringResource(R.string.catalogue_no_results),
                    body = stringResource(R.string.cerberus_library_empty_body),
                    icon = Icons.Rounded.SportsEsports,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = CerberusTokens.spaceXl),
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
            ) {
                items(filteredGames, key = { it.id }) { game ->
                    LibraryGameGridCard(
                        game = game,
                        onCardClick = {
                            if (game.catalogueIdentity != null) {
                                onOpenSheet(game.catalogueIdentity)
                            } else if (game.installState == "PENDING" ||
                                libraryAction(game.installState) == LibraryAction.CONFIRM ||
                                libraryAction(game.installState) == LibraryAction.RUN_INSTALLER
                            ) {
                                installerGame = game
                            } else {
                                onAction(game)
                            }
                        },
                        onPrimaryAction = {
                            val act = libraryAction(game.installState)
                            val folder = game.folder?.let { File(it) }
                            val repack = folder != null && (
                                app.gamenative.install.FitGirlRepackDetector.matches(folder) ||
                                    app.gamenative.install.FreeArcRepackDetector.matches(folder)
                                )
                            if (game.installState == "PENDING" ||
                                act == LibraryAction.CONFIRM ||
                                (act == LibraryAction.RUN_INSTALLER && repack)
                            ) {
                                installerGame = game
                            } else {
                                onAction(game)
                            }
                        },
                        onMarkInstalled = { onSetInstallState(game, true) },
                        onMarkAwaiting = { onSetInstallState(game, false) },
                        onOpenSheet = { game.catalogueIdentity?.let(onOpenSheet) },
                        onConfigureExecutable = { installerGame = game },
                        onFavorite = { onFavorite(game) },
                        onResetProfile = { onResetProfile(game) },
                        onExportSaves = {
                            saveGame = game
                            exportSaves.launch("${game.title}-saves.zip")
                        },
                        onImportSaves = {
                            saveGame = game
                            importSaves.launch(arrayOf("application/zip", "*/*"))
                        },
                        onRemove = { pendingRemove = game },
                    )
                }
            }
        }
    }

    // Assistente guiado de instalação / escolha de executável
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
            val all = folder?.let { GameInstaller.inspect(it).executables }.orEmpty()
            if (game.installState == "PENDING") {
                app.gamenative.install.ExtractCompletion.pickerExecutables(all).ifEmpty { all }
            } else if (!fitGirl && !freeArc) {
                all
            } else {
                all.filter { app.gamenative.install.PayloadLocator.isGameExecutable(it) }
            }.ifEmpty {
                all.filter {
                    !it.equals(app.gamenative.install.FitGirlExtractorTool.EXE_NAME, ignoreCase = true) &&
                        !app.gamenative.install.FreeArcExtractorTool.isLauncherName(it)
                }
            }
        }
        CerberusInstallerDialog(
            game = game,
            executables = executables,
            onDismiss = { installerGame = null },
            onRunWindowsInstaller = { onAction(game) },
            onRunTraditionalInstaller = { onRunTraditionalInstaller(game) },
            onConfirmExecutable = { exe, workDir, args ->
                onChooseExecutable(game, exe, workDir, args)
            },
            fitGirlRepack = fitGirl,
            freeArcRepack = freeArc,
        )
    }

    // Diálogo de remoção da biblioteca
    pendingRemove?.let { game ->
        var deleteFiles by remember(game.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            containerColor = CerberusTokens.bgSurfaceElevated,
            titleContentColor = CerberusTokens.textPrimary,
            textContentColor = CerberusTokens.textSecondary,
            shape = RoundedCornerShape(CerberusTokens.radiusXl),
            title = {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = CerberusTokens.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd)) {
                    Text(
                        text = stringResource(R.string.cerberus_remove_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.textSecondary,
                    )
                    if (game.folder != null) {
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
                                text = stringResource(R.string.cerberus_delete_files),
                                style = MaterialTheme.typography.bodyMedium,
                                color = CerberusTokens.textPrimary,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemove(game, deleteFiles)
                        pendingRemove = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (deleteFiles) CerberusTokens.danger else CerberusTokens.accent,
                        contentColor = CerberusTokens.onAccent,
                    ),
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(stringResource(R.string.cerberus_remove))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRemove = null },
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = CerberusTokens.textSecondary,
                    )
                }
            },
        )
    }
}

@Composable
private fun LibraryGameGridCard(
    game: LibraryGame,
    onCardClick: () -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenSheet: () -> Unit,
    onConfigureExecutable: () -> Unit,
    onMarkInstalled: () -> Unit,
    onMarkAwaiting: () -> Unit,
    onFavorite: () -> Unit,
    onResetProfile: () -> Unit,
    onExportSaves: () -> Unit,
    onImportSaves: () -> Unit,
    onRemove: () -> Unit,
) {
    val action = libraryAction(game.installState)
    var menuExpanded by remember { mutableStateOf(false) }
    val notInstalled = game.installState.isBlank() || game.installState == "CATALOGUE"

    val subtitle = if (game.playTimeSeconds > 0L) {
        formatPlayTime(game.playTimeSeconds)
    } else {
        null
    }

    CerberusPosterCard(
        title = game.title,
        primaryCoverUrl = steamPortraitCoverUrl(game.catalogueIdentity, game.coverUrl),
        fallbackCoverUrl = game.coverUrl ?: steamHeaderArtwork(game.catalogueIdentity),
        extraCoverUrls = steamCoverExtras(game.catalogueIdentity, game.coverUrl),
        subtitle = subtitle,
        badge = null,
        favorite = game.favorite,
        onClick = onCardClick,
        underTitle = if (notInstalled) {
            null
        } else {
            {
                CerberusInstallStateRow(
                    installState = game.installState,
                    canOverride = !game.folder.isNullOrBlank(),
                    onMarkInstalled = onMarkInstalled,
                    onMarkAwaiting = onMarkAwaiting,
                    launcher = game,
                )
            }
        },
        footer = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs),
            ) {
                val isPlay = action == LibraryAction.PLAY
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = CerberusTokens.touch),
                    shape = RoundedCornerShape(CerberusTokens.radiusSm),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isPlay) CerberusTokens.accent else CerberusTokens.bgSurfaceHigh,
                        contentColor = CerberusTokens.textPrimary,
                    ),
                ) {
                    if (isPlay) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    } else if (action == LibraryAction.OBTAIN) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = stringResource(cerberusActionLabel(action)),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        modifier = Modifier.padding(start = if (isPlay || action == LibraryAction.OBTAIN) 4.dp else 0.dp),
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(CerberusTokens.touch)
                            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusSm)),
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
                        if (game.catalogueIdentity != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_open_sheet)) },
                                leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                                colors = itemColors,
                                onClick = {
                                    menuExpanded = false
                                    onOpenSheet()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (game.favorite) R.string.cerberus_unfavorite
                                        else R.string.cerberus_favorite,
                                    ),
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (game.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (game.favorite) CerberusTokens.warning else CerberusTokens.textSecondary,
                                )
                            },
                            colors = itemColors,
                            onClick = {
                                menuExpanded = false
                                onFavorite()
                            },
                        )
                        if (game.folder != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_installer_title)) },
                                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                colors = itemColors,
                                onClick = {
                                    menuExpanded = false
                                    onConfigureExecutable()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_export_saves)) },
                                leadingIcon = { Icon(Icons.Rounded.FileUpload, contentDescription = null) },
                                colors = itemColors,
                                onClick = {
                                    menuExpanded = false
                                    onExportSaves()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_import_saves)) },
                                leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                                colors = itemColors,
                                onClick = {
                                    menuExpanded = false
                                    onImportSaves()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cerberus_reset_profile)) },
                                leadingIcon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null) },
                                colors = itemColors,
                                onClick = {
                                    menuExpanded = false
                                    onResetProfile()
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
        },
    )
}
