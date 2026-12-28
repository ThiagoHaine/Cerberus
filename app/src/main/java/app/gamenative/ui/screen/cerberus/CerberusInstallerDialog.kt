package app.gamenative.ui.screen.cerberus

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.install.GameInstaller
import app.gamenative.library.LibraryGame

/**
 * Assistente guiado de instalação e configuração de executável para jogos Windows.
 */
@Composable
internal fun CerberusInstallerDialog(
    game: LibraryGame,
    executables: List<String>,
    onDismiss: () -> Unit,
    onRunWindowsInstaller: () -> Unit,
    onRunTraditionalInstaller: () -> Unit = {},
    onConfirmExecutable: (executable: String, workingDir: String, launchArgs: String) -> Unit,
    fitGirlRepack: Boolean = false,
    freeArcRepack: Boolean = false,
) {
    var selectedExe by remember(game.id, executables) {
        mutableStateOf(game.executable?.takeIf { it in executables } ?: executables.firstOrNull())
    }
    var showAdvanced by remember { mutableStateOf(false) }
    var showTraditionalConfirm by remember { mutableStateOf(false) }
    var workingDir by remember(game.id) { mutableStateOf(game.workingDirectory) }
    var launchArgs by remember(game.id) {
        mutableStateOf(
            game.launchArgs.ifBlank {
                if (game.installState == "READY") GameInstaller.DEFAULT_GAME_EXEC_ARGS else ""
            },
        )
    }

    val awaitingInstaller = game.installState == "AWAITING_SESSION"
    val fitGirlAwaiting = fitGirlRepack && awaitingInstaller
    val freeArcAwaiting = freeArcRepack && awaitingInstaller && !fitGirlAwaiting
    val isReady = game.installState == "READY"
    val statusVisual = cerberusInstallStatus(game.installState)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CerberusTokens.bgSurfaceElevated,
        titleContentColor = CerberusTokens.textPrimary,
        textContentColor = CerberusTokens.textPrimary,
        shape = RoundedCornerShape(CerberusTokens.radiusXl),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXs)) {
                Text(
                    text = stringResource(R.string.cerberus_installer_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CerberusTokens.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                ) {
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    CerberusStatusBadge(visual = statusVisual)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceMd),
            ) {
                // Indicador de etapas
                InstallerStepIndicator(
                    currentStep = when {
                        isReady -> 2
                        fitGirlAwaiting || freeArcAwaiting -> 0
                        executables.isNotEmpty() -> 1
                        else -> 0
                    },
                )

                if (awaitingInstaller) {
                    Surface(
                        shape = RoundedCornerShape(CerberusTokens.radiusMd),
                        color = CerberusTokens.warningContainer,
                        border = BorderStroke(1.dp, CerberusTokens.warning.copy(alpha = 0.4f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(CerberusTokens.spaceMd),
                            verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                        ) {
                            Text(
                                text = stringResource(
                                    if (fitGirlRepack) {
                                        R.string.cerberus_fitgirl_awaiting_hint
                                    } else if (freeArcRepack) {
                                        R.string.cerberus_freearc_hint
                                    } else {
                                        R.string.cerberus_installer_awaiting_hint
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = CerberusTokens.onWarningContainer,
                            )
                            if (fitGirlRepack) {
                                Text(
                                    text = stringResource(R.string.cerberus_fitgirl_license_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CerberusTokens.onWarningContainer.copy(alpha = 0.8f),
                                )
                            }
                            if (freeArcAwaiting) {
                                Text(
                                    text = stringResource(R.string.cerberus_freearc_license_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CerberusTokens.onWarningContainer.copy(alpha = 0.8f),
                                )
                            }
                            CerberusPrimaryButton(
                                text = stringResource(
                                    if (fitGirlRepack) {
                                        R.string.cerberus_fitgirl_install_cerberus
                                    } else if (freeArcRepack) {
                                        R.string.cerberus_freearc_install
                                    } else {
                                        R.string.cerberus_run_installer
                                    },
                                ),
                                icon = Icons.Rounded.PlayArrow,
                                onClick = {
                                    onRunWindowsInstaller()
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (fitGirlAwaiting) {
                    TraditionalInstallLink(onClick = { showTraditionalConfirm = true })
                }

                if (!fitGirlAwaiting && !freeArcAwaiting && executables.isEmpty()) {
                    CerberusErrorState(
                        message = stringResource(R.string.cerberus_installer_no_exe),
                    )
                } else if (!fitGirlAwaiting && !freeArcAwaiting) {
                    Text(
                        text = stringResource(R.string.cerberus_installer_select_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = CerberusTokens.textSecondary,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm)) {
                        executables.forEach { exe ->
                            val selected = selectedExe == exe
                            val rowShape = RoundedCornerShape(CerberusTokens.radiusMd)
                            Surface(
                                onClick = { selectedExe = exe },
                                shape = rowShape,
                                color = if (selected) CerberusTokens.accentContainer else CerberusTokens.bgSurface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) CerberusTokens.accentBright else CerberusTokens.borderSubtle,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = CerberusTokens.touch)
                                    .cerberusFocusRing(rowShape),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { selectedExe = exe },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = CerberusTokens.accentLight,
                                            unselectedColor = CerberusTokens.textMuted,
                                        ),
                                    )
                                    Text(
                                        text = exe,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = CerberusTokens.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // Opções avançadas recolhíveis
                    Surface(
                        shape = RoundedCornerShape(CerberusTokens.radiusMd),
                        color = CerberusTokens.bgSurface,
                        border = BorderStroke(1.dp, CerberusTokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = CerberusTokens.touch)
                                    .clickable { showAdvanced = !showAdvanced }
                                    .padding(horizontal = CerberusTokens.spaceMd, vertical = CerberusTokens.spaceSm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = CerberusTokens.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.cerberus_installer_advanced),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = CerberusTokens.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = CerberusTokens.textSecondary,
                                )
                            }
                            AnimatedVisibility(visible = showAdvanced) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = CerberusTokens.spaceMd,
                                            end = CerberusTokens.spaceMd,
                                            bottom = CerberusTokens.spaceMd,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceSm),
                                ) {
                                    OutlinedTextField(
                                        value = workingDir,
                                        onValueChange = { workingDir = it },
                                        label = { Text(stringResource(R.string.cerberus_installer_workdir)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = installerFieldColors(),
                                    )
                                    OutlinedTextField(
                                        value = launchArgs,
                                        onValueChange = { launchArgs = it },
                                        label = { Text(stringResource(R.string.cerberus_installer_args)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = installerFieldColors(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!fitGirlAwaiting && !freeArcAwaiting && selectedExe != null) {
                CerberusPrimaryButton(
                    text = stringResource(R.string.cerberus_installer_confirm),
                    onClick = {
                        onConfirmExecutable(selectedExe!!, workingDir.trim(), launchArgs.trim())
                        onDismiss()
                    },
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = CerberusTokens.touch),
            ) {
                Text(
                    text = stringResource(R.string.cancel),
                    color = CerberusTokens.textSecondary,
                )
            }
        },
    )

    if (showTraditionalConfirm) {
        AlertDialog(
            onDismissRequest = { showTraditionalConfirm = false },
            containerColor = CerberusTokens.bgSurfaceElevated,
            titleContentColor = CerberusTokens.textPrimary,
            textContentColor = CerberusTokens.textSecondary,
            shape = RoundedCornerShape(CerberusTokens.radiusXl),
            title = {
                Text(
                    text = stringResource(R.string.cerberus_fitgirl_traditional_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CerberusTokens.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.cerberus_fitgirl_traditional_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CerberusTokens.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTraditionalConfirm = false
                        onRunTraditionalInstaller()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CerberusTokens.danger,
                        contentColor = CerberusTokens.onAccent,
                    ),
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(stringResource(R.string.cerberus_fitgirl_traditional_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTraditionalConfirm = false },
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
private fun TraditionalInstallLink(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CerberusTokens.touch)
            .clip(RoundedCornerShape(CerberusTokens.radiusSm))
            .clickable(role = Role.Button, onClick = onClick)
            .cerberusFocusRing(RoundedCornerShape(CerberusTokens.radiusSm)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.cerberus_fitgirl_traditional),
            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
            color = CerberusTokens.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun InstallerStepIndicator(currentStep: Int) {
    val steps = listOf(
        stringResource(R.string.cerberus_installer_step_files),
        stringResource(R.string.cerberus_installer_step_exe),
        stringResource(R.string.cerberus_installer_step_ready),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { index, label ->
            val completed = index < currentStep
            val active = index == currentStep
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                completed -> CerberusTokens.success
                                active -> CerberusTokens.accent
                                else -> CerberusTokens.bgSurfaceHigh
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (completed) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = CerberusTokens.onAccent,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) CerberusTokens.onAccent else CerberusTokens.textSecondary,
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active || completed) CerberusTokens.textPrimary else CerberusTokens.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun installerFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = CerberusTokens.textPrimary,
    unfocusedTextColor = CerberusTokens.textPrimary,
    cursorColor = CerberusTokens.accentLight,
    focusedBorderColor = CerberusTokens.accentBright,
    unfocusedBorderColor = CerberusTokens.borderSubtle,
    focusedLabelColor = CerberusTokens.accentLight,
    unfocusedLabelColor = CerberusTokens.textSecondary,
    focusedContainerColor = CerberusTokens.bgSurfaceElevated,
    unfocusedContainerColor = CerberusTokens.bgSurfaceElevated,
)
