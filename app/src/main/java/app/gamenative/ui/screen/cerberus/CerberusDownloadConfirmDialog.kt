package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gamenative.R
import app.gamenative.download.DownloadAnalysis
import app.gamenative.download.DownloadMetadataAnalyzer
import app.gamenative.download.DownloadMetadataBus
import app.gamenative.download.DownloadProtocol
import app.gamenative.download.InstallationStrategy
import app.gamenative.download.MetadataLoad
import app.gamenative.torrent.TorrentService
import java.io.File

@Composable
fun CerberusDownloadConfirmDialog(
    title: String,
    uri: String,
    onDismiss: () -> Unit,
    onConfirm: (ignored: Set<Int>) -> Unit,
) {
    val context = LocalContext.current
    var attempt by remember(uri) { mutableStateOf(0) }
    val preview by DownloadMetadataBus.loads.collectAsStateWithLifecycle()
    var selected by remember(uri) { mutableStateOf<Set<Int>?>(null) }

    LaunchedEffect(uri, attempt) {
        DownloadMetadataBus.clear()
        if (!DownloadProtocol.isBitTorrent(uri)) {
            DownloadMetadataBus.publish(MetadataLoad.Failed("unsupported"))
        } else if (!DownloadProtocol.isMagnet(uri) && File(uri).isFile) {
            TorrentService.preview(context, uri)
        } else {
            TorrentService.preview(context, uri)
        }
    }

    val ready = preview as? MetadataLoad.Ready
    val analysis = ready?.analysis?.let { current ->
        if (selected == null) current else app.gamenative.download.DownloadMetadataAnalyzer.analyze(current.files, selected)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
            ) {
                when (val load = preview) {
                    null -> CircularProgressIndicator(color = CerberusTokens.accentBright)
                    MetadataLoad.WaitingForPeers -> Text(
                        stringResource(R.string.download_metadata_peers),
                        color = CerberusTokens.textSecondary,
                    )
                    is MetadataLoad.Failed -> Text(
                        stringResource(
                            if (load.code == "unsupported") R.string.download_protocol_blocked
                            else R.string.download_metadata_failed,
                        ),
                        color = CerberusTokens.onDangerContainer,
                    )
                    is MetadataLoad.Ready -> AnalysisBody(
                        analysis = analysis ?: load.analysis,
                        selected = selected,
                        onToggle = { index ->
                            val current = analysis ?: load.analysis
                            val base = selected ?: current.files.map { it.index }.toSet()
                            selected = if (index in base) base - index else base + index
                        },
                    )
                }
            }
        },
        confirmButton = {
            val load = preview
            when (load) {
                is MetadataLoad.Ready -> CerberusPrimaryButton(
                    text = stringResource(R.string.download_confirm),
                    onClick = {
                        val files = (analysis ?: load.analysis).files.map { it.index }
                        onConfirm(app.gamenative.download.DownloadFileSelection.ignored(files, selected))
                    },
                )
                MetadataLoad.WaitingForPeers -> CerberusPrimaryButton(
                    text = stringResource(R.string.download_without_tree),
                    onClick = { onConfirm(emptySet()) },
                )
                is MetadataLoad.Failed -> CerberusSecondaryButton(
                    text = stringResource(R.string.download_retry),
                    onClick = { attempt += 1 },
                )
                null -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = CerberusTokens.touch)) {
                Text(stringResource(R.string.cancel), color = CerberusTokens.textSecondary)
            }
        },
    )
}

@Composable
private fun AnalysisBody(
    analysis: DownloadAnalysis,
    selected: Set<Int>?,
    onToggle: (Int) -> Unit,
) {
    Text(strategyLabel(analysis.strategy), color = CerberusTokens.textPrimary, style = MaterialTheme.typography.titleSmall)
    Text(
        stringResource(R.string.download_size_selected, formatBytes(analysis.selectedBytes)),
        color = CerberusTokens.textSecondary,
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.download_space_recommended, formatBytes(analysis.recommendedFreeBytes)),
        color = CerberusTokens.textSecondary,
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.download_format_detected, analysis.formatLabel),
        color = CerberusTokens.textSecondary,
        style = MaterialTheme.typography.bodySmall,
    )
    analysis.warnings.forEach { code ->
        val res = warningText(code) ?: return@forEach
        Text(stringResource(res), color = CerberusTokens.onWarningContainer, style = MaterialTheme.typography.bodySmall)
    }
    analysis.files.take(12).forEach { file ->
        val included = selected == null || file.index in selected
        TextButton(onClick = { onToggle(file.index) }) {
            Text(
                text = if (included) file.path else "– ${file.path}",
                color = if (included) CerberusTokens.textSecondary else CerberusTokens.textMuted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun strategyLabel(strategy: InstallationStrategy): String = stringResource(
    when (strategy) {
        InstallationStrategy.DIRECT -> R.string.download_strategy_direct
        InstallationStrategy.NATIVE_ARCHIVE -> R.string.download_strategy_archive
        InstallationStrategy.NATIVE_INSTALLER -> R.string.download_strategy_native_installer
        InstallationStrategy.WINDOWS_INSTALLER -> R.string.download_strategy_windows
        InstallationStrategy.DISK_IMAGE -> R.string.download_strategy_disk
        InstallationStrategy.UNKNOWN -> R.string.download_strategy_unknown
    },
)

private fun warningText(code: String): Int? = when (code) {
    DownloadMetadataAnalyzer.WARNING_WINDOWS -> R.string.download_warning_windows
    DownloadMetadataAnalyzer.WARNING_ARCHIVE -> R.string.download_warning_archive
    DownloadMetadataAnalyzer.WARNING_DISK -> R.string.download_warning_disk
    DownloadMetadataAnalyzer.WARNING_UNKNOWN -> R.string.download_warning_unknown
    DownloadMetadataAnalyzer.WARNING_PARTIAL -> R.string.download_warning_partial
    else -> null
}
