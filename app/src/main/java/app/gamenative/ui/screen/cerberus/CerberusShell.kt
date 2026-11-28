package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.content.res.Configuration
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gamenative.R
import app.gamenative.install.GameInstaller
import app.gamenative.library.LibraryGame
import app.gamenative.library.LibraryRepository
import app.gamenative.torrent.TorrentEngine
import app.gamenative.torrent.TorrentJob
import app.gamenative.torrent.TorrentService
import app.gamenative.ui.screen.catalogue.CatalogueScreen
import app.gamenative.ui.screen.sources.SourceScreen
import app.gamenative.utils.CustomGameScanner
import java.io.File
import kotlinx.coroutines.launch

private val Ink = Color(0xFF101114)
private val Panel = Color(0xFF1B1D22)
private val Paper = Color(0xFFF3F4F6)
private val Muted = Color(0xFFA8ABB4)
private val Accent = Color(0xFF8B5CF6)

private enum class CerberusSection { Home, Explore, Library, Downloads, Sources }

@Composable
fun CerberusShell(
    onClickPlay: (String, Boolean) -> Unit,
    onNavigateRoute: (String) -> Unit,
    runtime: @Composable (onBack: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { LibraryRepository.create(context) }
    val games by repository.observe().collectAsStateWithLifecycle(emptyList())
    var section by remember { mutableStateOf(CerberusSection.Home) }
    var showRuntime by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { repository.finishOpenSessions() }

    if (showRuntime) {
        Column(Modifier.fillMaxSize().background(Ink)) {
            TextButton(onClick = { showRuntime = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cerberus_back), color = Paper)
            }
            runtime { showRuntime = false }
        }
        return
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Scaffold(
        containerColor = Ink,
        topBar = {
            Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.cerberus_title), color = Paper, modifier = Modifier.padding(top = 12.dp))
                IconButton(onClick = { onNavigateRoute("settings") }) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.cerberus_settings), tint = Paper)
                }
            }
        },
        bottomBar = {
            if (!landscape) NavigationBar(containerColor = Panel) {
                CerberusSection.entries.filter { it != CerberusSection.Sources }.forEach { item ->
                    NavigationBarItem(
                        selected = section == item,
                        onClick = { section = item },
                        icon = {
                            Icon(
                                when (item) {
                                    CerberusSection.Home -> Icons.Default.Home
                                    CerberusSection.Explore -> Icons.Default.Search
                                    CerberusSection.Library -> Icons.Default.Star
                                    else -> Icons.Default.Download
                                },
                                contentDescription = item.name,
                                tint = if (section == item) Accent else Muted,
                            )
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (item) {
                                        CerberusSection.Home -> R.string.cerberus_home
                                        CerberusSection.Explore -> R.string.cerberus_explore
                                        CerberusSection.Library -> R.string.cerberus_library
                                        else -> R.string.cerberus_downloads
                                    },
                                ),
                                color = Paper,
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
        if (landscape) {
            NavigationRail(containerColor = Panel) {
                CerberusSection.entries.filter { it != CerberusSection.Sources }.forEach { item ->
                    NavigationRailItem(
                        selected = section == item,
                        onClick = { section = item },
                        icon = {
                            Icon(
                                when (item) {
                                    CerberusSection.Home -> Icons.Default.Home
                                    CerberusSection.Explore -> Icons.Default.Search
                                    CerberusSection.Library -> Icons.Default.Star
                                    else -> Icons.Default.Download
                                },
                                contentDescription = item.name,
                                tint = if (section == item) Accent else Muted,
                            )
                        },
                        label = {
                            Text(
                                stringResource(
                                    when (item) {
                                        CerberusSection.Home -> R.string.cerberus_home
                                        CerberusSection.Explore -> R.string.cerberus_explore
                                        CerberusSection.Library -> R.string.cerberus_library
                                        else -> R.string.cerberus_downloads
                                    },
                                ),
                                color = Paper,
                            )
                        },
                    )
                }
            }
        }
        Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            notice?.let { Text(it, color = Accent) }
            if (busy) CircularProgressIndicator(color = Accent)
            when (section) {
                CerberusSection.Home -> HomePane(games, { section = CerberusSection.Explore }, { section = CerberusSection.Library }, { showRuntime = true })
                CerberusSection.Explore -> CatalogueScreen(onBack = { section = CerberusSection.Home })
                CerberusSection.Library -> LibraryPane(
                    games = games,
                    onPlay = { game ->
                        scope.launch {
                            busy = true
                            notice = null
                            val folder = game.folder
                            if (folder == null || game.installState != "READY") {
                                notice = context.getString(R.string.cerberus_not_ready)
                            } else {
                                repository.startSession(game.id)
                                LibraryRepository.watch(context, game.id)
                                GameInstaller.install(context, File(folder))
                                val item = CustomGameScanner.createLibraryItemFromFolder(folder)
                                if (item == null) notice = context.getString(R.string.cerberus_not_ready)
                                else onClickPlay(item.appId, false)
                            }
                            busy = false
                        }
                    },
                    onFavorite = { game -> scope.launch { repository.setFavorite(game.id, !game.favorite) } },
                    onRemove = { game, deleteFiles -> scope.launch { repository.remove(game.id, deleteFiles) } },
                )
                CerberusSection.Downloads -> DownloadsPane()
                CerberusSection.Sources -> SourceScreen(onBack = { section = CerberusSection.Home })
            }
            if (section == CerberusSection.Home) {
                Button(onClick = { section = CerberusSection.Sources }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.sources_title))
                }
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
) {
    Text(stringResource(R.string.cerberus_home_lead), color = Paper)
    Button(onClick = onExplore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cerberus_explore))
    }
    Text(stringResource(R.string.cerberus_recent), color = Muted)
    if (games.isEmpty()) Text(stringResource(R.string.cerberus_library_empty), color = Muted)
    games.take(3).forEach { game ->
        Text(game.title, color = Paper)
    }
    TextButton(onClick = onLibrary, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cerberus_library), color = Accent)
    }
    TextButton(onClick = onRuntime, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cerberus_runtime), color = Muted)
    }
}

@Composable
private fun LibraryPane(
    games: List<LibraryGame>,
    onPlay: (LibraryGame) -> Unit,
    onFavorite: (LibraryGame) -> Unit,
    onRemove: (LibraryGame, Boolean) -> Unit,
) {
    var pending by remember { mutableStateOf<LibraryGame?>(null) }
    if (games.isEmpty()) Text(stringResource(R.string.cerberus_library_empty), color = Muted)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(games, key = { it.id }) { game ->
            Column(Modifier.fillMaxWidth().background(Panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(game.title, color = Paper)
                Text(game.installState, color = Muted)
                Text(stringResource(R.string.cerberus_play_time, game.playTimeSeconds / 60), color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlay(game) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.cerberus_play))
                    }
                    TextButton(onClick = { onFavorite(game) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (game.favorite) stringResource(R.string.cerberus_unfavorite) else stringResource(R.string.cerberus_favorite), color = Accent)
                    }
                    TextButton(onClick = { pending = game }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.cerberus_remove), color = Paper)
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

@Composable
private fun DownloadsPane() {
    val context = LocalContext.current
    var jobs by remember { mutableStateOf<List<TorrentJob>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        runCatching { jobs = TorrentEngine.snapshot(context) }.onFailure { failed = true }
    }
    if (failed) Text(stringResource(R.string.cerberus_downloads_error), color = Accent)
    if (jobs.isEmpty() && !failed) Text(stringResource(R.string.cerberus_downloads_empty), color = Muted)
    jobs.forEach { job ->
        Column(Modifier.fillMaxWidth().background(Panel).padding(12.dp)) {
            Text(job.name, color = Paper)
            Text("${job.state} · ${job.downloadedBytes}/${job.totalBytes}", color = Muted)
            LinearProgressIndicator(
                progress = { if (job.totalBytes > 0) job.downloadedBytes.toFloat() / job.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                color = Accent,
            )
            Row {
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_PAUSE, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cerberus_pause), color = Paper) }
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_RESUME, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cerberus_resume), color = Paper) }
                TextButton(onClick = {
                    TorrentService.command(context, TorrentService.ACTION_CANCEL, job.id)
                    scope.launch { jobs = TorrentEngine.snapshot(context) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel), color = Paper) }
            }
        }
    }
}
