package app.gamenative.ui.screen.cerberus

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.gamenative.R
import app.gamenative.update.AppRelease
import app.gamenative.update.AppUpdateChecks
import app.gamenative.update.AppUpdateInstaller
import app.gamenative.update.AppUpdatePrompt
import app.gamenative.update.AppUpdateSession
import app.gamenative.update.DownloadFailure
import app.gamenative.utils.BrightnessManager

@Composable
internal fun CerberusAppUpdate(gameRunning: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prompt = AppUpdateSession.prompt
    SideEffect { prompt.gameRunning = gameRunning }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        AppUpdateChecks.onPermissionResult(
            context = context,
            granted = AppUpdateInstaller.canRequestInstall(context),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val changing = BrightnessManager.findActivity(context)?.isChangingConfigurations == true
                    prompt.onStop(changing)
                }
                Lifecycle.Event.ON_START -> AppUpdateChecks.onForeground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            AppUpdateChecks.onForeground()
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val release = prompt.release
    if (gameRunning || release == null) return
    when (prompt.phase) {
        AppUpdatePrompt.Phase.Offer -> CerberusUpdateOfferDialog(
            release = release,
            onUpdate = {
                AppUpdateChecks.onUpdateAccepted(context) {
                    launchInstallPermission(context, permissionLauncher)
                }
            },
            onClose = { AppUpdateChecks.dismiss() },
        )
        AppUpdatePrompt.Phase.Downloading,
        AppUpdatePrompt.Phase.Failed -> CerberusUpdateDownloadDialog(
            release = release,
            bytesRead = prompt.bytesRead,
            totalBytes = prompt.totalBytes,
            failure = prompt.failure,
            onCancel = { AppUpdateChecks.cancelDownload() },
            onClose = { AppUpdateChecks.dismiss() },
        )
        else -> Unit
    }
}

private fun launchInstallPermission(
    context: Context,
    launcher: ActivityResultLauncher<Intent>,
) {
    val launched = runCatching {
        launcher.launch(AppUpdateInstaller.unknownSourcesIntent(context))
    }.isSuccess
    if (!launched) {
        AppUpdateSession.prompt.phase = AppUpdatePrompt.Phase.Offer
    }
}

@Composable
internal fun CerberusUpdateOfferDialog(
    release: AppRelease,
    onUpdate: () -> Unit,
    onClose: () -> Unit,
) {
    val notes = release.changelog.ifBlank { stringResource(R.string.cerberus_update_no_notes) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = stringResource(R.string.cerberus_update_title, release.tagName),
                style = MaterialTheme.typography.titleLarge,
                color = CerberusTokens.textPrimary,
            )
        },
        text = {
            Text(
                text = notes,
                style = MaterialTheme.typography.bodyMedium,
                color = CerberusTokens.textSecondary,
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            CerberusPrimaryButton(
                text = stringResource(R.string.cerberus_update_button),
                onClick = onUpdate,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onClose,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(
                    text = stringResource(R.string.cerberus_close),
                    color = CerberusTokens.textPrimary,
                )
            }
        },
    )
}

@Composable
internal fun CerberusUpdateDownloadDialog(
    release: AppRelease,
    bytesRead: Long,
    totalBytes: Long,
    failure: DownloadFailure?,
    onCancel: () -> Unit,
    onClose: () -> Unit,
) {
    val failed = failure != null
    AlertDialog(
        onDismissRequest = { if (failed) onClose() },
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textSecondary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Text(
                text = if (failed) {
                    stringResource(R.string.cerberus_update_title, release.tagName)
                } else {
                    stringResource(R.string.cerberus_update_downloading)
                },
                style = MaterialTheme.typography.titleLarge,
                color = CerberusTokens.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
            ) {
                if (failed) {
                    Text(
                        text = stringResource(
                            if (failure == DownloadFailure.Hash) {
                                R.string.cerberus_update_hash_failed
                            } else {
                                R.string.cerberus_update_failed
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.onDangerContainer,
                    )
                } else {
                    val fraction = if (totalBytes > 0L) {
                        (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    if (totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50)),
                            color = CerberusTokens.accentBright,
                            trackColor = CerberusTokens.bgSurfaceHigh,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50)),
                            color = CerberusTokens.accentBright,
                            trackColor = CerberusTokens.bgSurfaceHigh,
                        )
                    }
                    Text(
                        text = if (totalBytes > 0L) {
                            stringResource(
                                R.string.cerberus_update_progress,
                                formatBytes(bytesRead),
                                formatBytes(totalBytes),
                            )
                        } else {
                            stringResource(R.string.cerberus_update_progress_unknown, formatBytes(bytesRead))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.textSecondary,
                    )
                }
            }
        },
        confirmButton = {
            if (failed) {
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(
                        text = stringResource(R.string.cerberus_close),
                        color = CerberusTokens.textPrimary,
                    )
                }
            }
        },
        dismissButton = {
            if (!failed) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = CerberusTokens.textPrimary,
                    )
                }
            }
        },
    )
}
