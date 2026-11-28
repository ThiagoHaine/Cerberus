package app.gamenative.ui.screen.catalogue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CatalogueRepository
import app.gamenative.library.LibraryRepository
import app.gamenative.sources.SourceCandidate
import app.gamenative.sources.SourceRepository
import app.gamenative.torrent.TorrentService
import app.gamenative.ui.screen.cerberus.CerberusEmptyState
import app.gamenative.ui.screen.cerberus.CerberusErrorState
import app.gamenative.ui.screen.cerberus.CerberusSkeleton
import com.skydoves.landscapist.ImageOptions
import com.skydoves.landscapist.coil.CoilImage
import kotlinx.coroutines.launch

@Composable
fun CatalogueScreen(onBack: () -> Unit, initialIdentity: String? = null) {
    val context = LocalContext.current
    val repository = remember { CatalogueRepository.get(context) }
    val sources = remember { SourceRepository.create(context) }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var appIdText by remember { mutableStateOf("") }
    var games by remember { mutableStateOf<List<CatalogueGame>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<CatalogueGame?>(null) }
    var options by remember { mutableStateOf<List<SourceCandidate>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(initialIdentity) {
        val appId = initialIdentity?.removePrefix("steam:")?.toIntOrNull() ?: return@LaunchedEffect
        loading = true
        message = null
        try {
            val sheet = repository.details(appId)
            selected = sheet
            options = sources.optionsFor(sheet.identity)
        } catch (error: CatalogueException) {
            message = error.message
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (selected != null) selected = null else onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cancel))
            }
            Text(stringResource(R.string.catalogue_title), style = MaterialTheme.typography.titleLarge)
        }
        val open = selected
        if (open != null) {
            CatalogueDetail(open, options, onSave = {
                scope.launch {
                    LibraryRepository.create(context).addCatalogue(open.identity, open.name, open.headerUrl)
                    message = context.getString(R.string.cerberus_saved)
                }
            })
            message?.let { Text(it) }
            return
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.catalogue_search_hint)) },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        var showAppId by remember { mutableStateOf(false) }
        TextButton(onClick = { showAppId = !showAppId }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.catalogue_app_id_hint))
        }
        if (showAppId) {
            OutlinedTextField(
                value = appIdText,
                onValueChange = { appIdText = it.filter { char -> char.isDigit() } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.catalogue_app_id_hint)) },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                scope.launch {
                    loading = true
                    message = null
                    val page = repository.search(query)
                    games = page.games
                    cursor = page.nextCursor
                    loading = false
                }
            }            ) {
                Text(stringResource(R.string.catalogue_search))
            }
            if (showAppId) {
            Button(
                enabled = appIdText.isNotBlank() && !loading,
                onClick = {
                    val appId = appIdText.toIntOrNull() ?: return@Button
                    scope.launch {
                        loading = true
                        message = null
                        try {
                            val game = repository.refresh(appId)
                            selected = game
                            games = listOf(game) + games.filter { it.appId != game.appId }
                        } catch (error: CatalogueException) {
                            message = error.message
                        } finally {
                            loading = false
                        }
                    }
                },
            ) {
                Text(stringResource(R.string.catalogue_fetch))
            }
            }
        }
        if (loading) {
            CerberusSkeleton()
        }
        message?.let {
            CerberusErrorState(message = it)
        }
        LazyColumn(
            contentPadding = PaddingValues(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (games.isEmpty() && !loading) {
                item {
                    CerberusEmptyState(
                        title = stringResource(R.string.catalogue_empty),
                        body = stringResource(R.string.cerberus_home_lead),
                    )
                }
            }
            items(games, key = { it.appId }) { game ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        scope.launch {
                            loading = true
                            message = null
                            try {
                                val sheet = repository.details(game.appId)
                                selected = sheet
                                options = sources.optionsFor(sheet.identity)
                            } catch (error: CatalogueException) {
                                message = error.message
                                selected = game
                            } finally {
                                loading = false
                            }
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (game.headerUrl != null) {
                        CoilImage(
                            imageModel = { game.headerUrl },
                            imageOptions = ImageOptions(contentScale = ContentScale.Crop, contentDescription = game.name),
                            modifier = Modifier.size(72.dp, 40.dp),
                        )
                    } else {
                        Spacer(Modifier.size(72.dp, 40.dp).background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                    Text(game.name, style = MaterialTheme.typography.titleMedium)
                }
            }
            if (cursor != null) {
                item {
                    Button(onClick = {
                        val next = cursor ?: return@Button
                        scope.launch {
                            val page = repository.search(query, next)
                            games = games + page.games
                            cursor = page.nextCursor
                        }
                    }) {
                        Text(stringResource(R.string.catalogue_more))
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogueDetail(game: CatalogueGame, options: List<SourceCandidate>, onSave: () -> Unit) {
    val context = LocalContext.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            game.headerUrl?.let { url ->
                CoilImage(
                    imageModel = { url },
                    imageOptions = ImageOptions(contentScale = ContentScale.Crop, contentDescription = game.name),
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                )
            }
            Text(game.name, style = MaterialTheme.typography.headlineSmall)
            Text(game.identity, style = MaterialTheme.typography.labelMedium)
            Button(onClick = onSave) { Text(stringResource(R.string.cerberus_save)) }
            if (game.genres.isNotEmpty()) {
                Text(game.genres.joinToString(" · "))
            }
            if (game.shortDescription.isNotBlank()) {
                Text(game.shortDescription)
            }
            if (game.description.isNotBlank()) {
                Text(game.description)
            }
            game.screenshots.forEach { url ->
                CoilImage(
                    imageModel = { url },
                    imageOptions = ImageOptions(contentScale = ContentScale.Fit, contentDescription = game.name),
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                )
            }
            if (game.requirements.isNotBlank()) {
                Text(game.requirements)
            }
            options.forEach { option ->
                Text("${option.title} · ${option.fileSize ?: ""}")
                Text(option.uris.first())
                Button(onClick = {
                    TorrentService.enqueue(context, option.uris.first(), option.title, option.catalogueIdentity)
                }) { Text(stringResource(R.string.catalogue_download)) }
            }
        }
    }
}
