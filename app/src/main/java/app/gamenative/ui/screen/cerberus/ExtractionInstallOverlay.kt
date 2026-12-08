package app.gamenative.ui.screen.cerberus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.gamenative.PluviaApp
import app.gamenative.R
import app.gamenative.events.AndroidEvent
import app.gamenative.install.ExtractionProgress
import app.gamenative.install.ExtractionRuntime
import app.gamenative.utils.ContainerUtils
import android.database.sqlite.SQLiteDatabase
import com.winlator.container.Container
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Native install surface for an extraction session. It reads the stdout log
 * written by the launcher and does not start a terminal process.
 */
@Composable
fun ExtractionInstallOverlay(
    container: Container,
    appId: String,
    onCancel: () -> Unit,
) {
    val pack = ContainerUtils.getADrivePath(container.drives)?.let { File(it) }
    if (!ExtractionRuntime.isExtractionSession(pack, container.executablePath) || pack == null) return
    val title = ExtractionProgress.displayName(
        ContainerUtils.resolveGameName(appId).ifBlank { pack.name },
    )
    val context = LocalContext.current
    var coverUrl by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf(ExtractionProgress.parse("")) }
    var volumePercent by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    val started = remember { SystemClock.elapsedRealtime() }
    var elapsedSec by remember { mutableStateOf(0L) }
    var logsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(pack) {
        PluviaApp.events.emit(AndroidEvent.ClearBootingSplash)
        coverUrl = withContext(Dispatchers.IO) { steamCoverFor(context, pack) }
        while (true) {
            val next = ExtractionProgress.read(pack)
            snapshot = next
            val key = next.volume
            val previous = volumePercent
            volumePercent = when {
                next.percent == null -> previous
                previous == null || previous.first != key -> key to next.percent
                next.percent >= previous.second -> key to next.percent
                else -> previous
            }
            elapsedSec = (SystemClock.elapsedRealtime() - started) / 1000L
            delay(400)
        }
    }
    val stage = snapshot.stage
    val stageText = stringResource(
        when (stage) {
            ExtractionProgress.Stage.PREPARING -> R.string.cerberus_install_preparing
            ExtractionProgress.Stage.ANALYZING -> R.string.cerberus_install_analyzing
            ExtractionProgress.Stage.EXTRACTING -> R.string.cerberus_install_extracting
            ExtractionProgress.Stage.DONE -> R.string.cerberus_install_done
            ExtractionProgress.Stage.FAILED -> R.string.cerberus_install_failed
        },
    )
    val shown = volumePercent?.second
    CerberusTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CerberusTokens.bgBase)
                .padding(CerberusTokens.spaceXl)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CerberusCoverPoster(
                    title = title,
                    primaryUrl = coverUrl,
                    modifier = Modifier.width(96.dp).height(144.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = CerberusTokens.textPrimary,
                    )
                    Text(
                        text = stageText,
                        style = MaterialTheme.typography.titleMedium,
                        color = CerberusTokens.textSecondary,
                    )
                }
            }
            snapshot.lines.lastOrNull()?.let { latest ->
                Text(
                    text = latest,
                    style = MaterialTheme.typography.bodySmall,
                    color = CerberusTokens.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                )
            }
            snapshot.volume?.let { volume ->
                Text(
                    text = stringResource(R.string.cerberus_install_volume, volume),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textSecondary,
                )
            }
            if (shown == null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = CerberusTokens.accentBright,
                    trackColor = CerberusTokens.bgSurfaceHigh,
                )
            } else {
                LinearProgressIndicator(
                    progress = { shown / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = CerberusTokens.accentBright,
                    trackColor = CerberusTokens.bgSurfaceHigh,
                )
                Text(
                    text = "$shown%",
                    style = MaterialTheme.typography.titleLarge,
                    color = CerberusTokens.textPrimary,
                )
            }
            Text(
                text = stringResource(R.string.cerberus_install_elapsed, formatElapsed(elapsedSec)),
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textMuted,
            )
            snapshot.eta?.let { eta ->
                Text(
                    text = stringResource(R.string.cerberus_install_eta, eta),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textPrimary,
                )
            }
            TextButton(onClick = { logsOpen = !logsOpen }) {
                Text(
                    text = stringResource(R.string.cerberus_install_logs),
                    color = CerberusTokens.accentLight,
                )
            }
            if (logsOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                        CerberusSecondaryButton(
                            text = stringResource(R.string.cerberus_install_copy),
                            onClick = { copyText(context, snapshot.lines.joinToString("\n")) },
                        )
                        CerberusSecondaryButton(
                            text = stringResource(R.string.cerberus_install_share),
                            onClick = {
                                shareText(
                                    context,
                                    context.getString(R.string.cerberus_install_share_title),
                                    snapshot.lines.joinToString("\n"),
                                )
                            },
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .background(CerberusTokens.bgSurface)
                            .verticalScroll(rememberScrollState())
                            .padding(CerberusTokens.spaceMd),
                    ) {
                        if (snapshot.lines.isEmpty()) {
                            Text(
                                text = stageText,
                                color = CerberusTokens.textMuted,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        snapshot.lines.forEach { line ->
                            val error = line.contains("error", ignoreCase = true)
                            Text(
                                text = line,
                                color = if (error) CerberusTokens.danger else CerberusTokens.textPrimary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            if (stage != ExtractionProgress.Stage.DONE) {
                CerberusSecondaryButton(
                    text = stringResource(R.string.cerberus_install_cancel),
                    onClick = onCancel,
                    modifier = Modifier.align(Alignment.Start),
                )
            }
        }
    }
}

private fun steamCoverFor(context: Context, pack: File): String? {
    val database = context.getDatabasePath("cerberus-library.db")
    if (!database.isFile) return null
    val target = runCatching { pack.canonicalPath }.getOrDefault(pack.absolutePath)
    return runCatching {
        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT folder, catalogueIdentity, coverUrl FROM library_game",
                null,
            ).use { cursor ->
                val folderIndex = cursor.getColumnIndex("folder")
                val identityIndex = cursor.getColumnIndex("catalogueIdentity")
                val coverIndex = cursor.getColumnIndex("coverUrl")
                while (cursor.moveToNext()) {
                    val folder = cursor.getString(folderIndex) ?: continue
                    val stored = File(folder)
                    val same = runCatching { stored.canonicalPath }.getOrDefault(stored.absolutePath) == target
                    if (!same && stored.name != pack.name) continue
                    val identity = cursor.getString(identityIndex)
                    val cover = cursor.getString(coverIndex)
                    return steamPortraitCoverUrl(identity, cover)
                }
                null
            }
        }
    }.getOrNull()
}

private fun formatElapsed(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val minutes = safe / 60L
    val rest = safe % 60L
    return "%d:%02d".format(minutes, rest)
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("cerberus-install", text))
}

private fun shareText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
