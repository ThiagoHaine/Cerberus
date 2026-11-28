package app.gamenative.ui.screen.sources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.gamenative.ui.screen.cerberus.CerberusEmptyState
import app.gamenative.ui.screen.cerberus.CerberusTokens
import app.gamenative.R
import app.gamenative.sources.DownloadSource
import app.gamenative.sources.SourceCandidate
import app.gamenative.sources.SourceException
import app.gamenative.sources.SourceRepository
import app.gamenative.torrent.TorrentService
import kotlinx.coroutines.launch

@Composable
fun SourceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { SourceRepository.create(context) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var document by remember { mutableStateOf("") }
    var sources by remember { mutableStateOf<List<DownloadSource>>(emptyList()) }
    var candidates by remember { mutableStateOf<List<SourceCandidate>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(CerberusTokens.ink).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cancel))
            }
            Text(stringResource(R.string.sources_title), style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.sources_name_hint)) }, singleLine = true)
        OutlinedTextField(location, { location = it }, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.sources_url_hint)) }, singleLine = true)
        OutlinedTextField(document, { document = it }, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.sources_document_hint)) }, minLines = 3)
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                message = null
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    if (text.isNullOrBlank()) {
                        message = context.getString(R.string.cerberus_source_file_empty)
                    } else {
                        repository.add(name = name.ifBlank { "source" }, location = null, document = text)
                        name = ""
                        document = ""
                        sources = repository.sources()
                    }
                } catch (error: SourceException) {
                    message = error.message
                } catch (error: Exception) {
                    message = error.message
                }
            }
        }
        Button(onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.cerberus_pick_source_file))
        }
        Button(onClick = {
            scope.launch {
                message = null
                try {
                    repository.add(
                        name = name,
                        location = location.trim().ifBlank { null },
                        document = document.trim().ifBlank { null },
                    )
                    name = ""
                    document = ""
                    sources = repository.sources()
                } catch (error: SourceException) {
                    message = error.message
                }
            }
        }) { Text(stringResource(R.string.sources_add)) }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sources.isEmpty()) item {
                CerberusEmptyState(
                    title = stringResource(R.string.sources_empty),
                    body = stringResource(R.string.cerberus_settings_body),
                )
            }
            items(sources, key = { it.id }) { source ->
                Button(onClick = {
                    scope.launch {
                        try {
                            if (source.location != null) repository.sync(source.id)
                            candidates = repository.candidates(source.id)
                            sources = repository.sources()
                        } catch (error: SourceException) {
                            message = error.message
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("${source.name} · r${source.revision}${if (source.enabled) "" else " · off"}")
                }
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            repository.setEnabled(source.id, !source.enabled)
                            sources = repository.sources()
                        }
                    }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (source.enabled) R.string.cerberus_disable else R.string.cerberus_enable))
                    }
                    TextButton(onClick = {
                        scope.launch {
                            repository.remove(source.id)
                            candidates = emptyList()
                            sources = repository.sources()
                        }
                    }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.cerberus_remove))
                    }
                }
            }
            items(candidates, key = { "c${it.id}" }) { candidate ->
                Column {
                    Text(candidate.title)
                    Text(candidate.catalogueIdentity ?: if (candidate.ambiguous) "ambiguous" else "unlinked")
                    Text(candidate.uris.first())
                    Button(onClick = {
                        scope.launch {
                            val selection = repository.select(candidate.id)
                            repository.markHandedToTorrent(selection.candidateId)
                            TorrentService.enqueue(context, selection.uri, candidate.title, candidate.catalogueIdentity)
                            message = candidate.title
                        }
                    }) { Text(candidate.fileSize ?: candidate.title) }
                }
            }
        }
    }
}
