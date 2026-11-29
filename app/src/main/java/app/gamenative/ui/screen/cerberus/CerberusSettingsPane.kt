package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.gamenative.BuildConfig
import app.gamenative.R
import app.gamenative.download.DownloadPreferences

@Composable
internal fun CerberusSettingsPane(
    onAdvanced: () -> Unit,
    onSources: () -> Unit,
    onRuntime: () -> Unit,
    onImportFolder: () -> Unit,
    onToggleOrientation: () -> Unit,
) {
    val context = LocalContext.current
    var noticesText by remember { mutableStateOf<String?>(null) }
    var removeArchives by remember { mutableStateOf(DownloadPreferences.removeArchivesAfterInstall(context)) }
    var consultAppInfo by remember { mutableStateOf(DownloadPreferences.consultAppInfo(context)) }
    var autoExecutable by remember { mutableStateOf(DownloadPreferences.autoExecutable(context)) }
    var autoNormalize by remember { mutableStateOf(DownloadPreferences.autoNormalize(context)) }
    var autoPatches by remember { mutableStateOf(DownloadPreferences.autoPatches(context)) }
    var keepPatchBackups by remember { mutableStateOf(DownloadPreferences.keepPatchBackups(context)) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(CerberusTokens.spaceLg),
        verticalArrangement = Arrangement.spacedBy(CerberusTokens.spaceXl),
    ) {
        item(key = "group_content") {
            CerberusSettingsGroup(title = stringResource(R.string.cerberus_settings_group_content)) {
                CerberusSettingsRow(
                    icon = Icons.Rounded.Source,
                    title = stringResource(R.string.sources_title),
                    subtitle = stringResource(R.string.cerberus_sources_subtitle),
                    onClick = onSources,
                    showDivider = true,
                )
                CerberusSettingsRow(
                    icon = Icons.Rounded.CreateNewFolder,
                    title = stringResource(R.string.cerberus_import_folder),
                    subtitle = stringResource(R.string.cerberus_import_folder_subtitle),
                    onClick = onImportFolder,
                    showDivider = false,
                )
            }
        }

        item(key = "group_runtime") {
            CerberusSettingsGroup(title = stringResource(R.string.cerberus_settings_group_runtime)) {
                CerberusSettingsRow(
                    icon = Icons.Rounded.DeveloperBoard,
                    title = stringResource(R.string.cerberus_runtime),
                    subtitle = stringResource(R.string.cerberus_runtime_subtitle),
                    onClick = onRuntime,
                    showDivider = true,
                )
                CerberusSettingsRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.cerberus_advanced_settings),
                    subtitle = stringResource(R.string.cerberus_advanced_settings_subtitle),
                    onClick = onAdvanced,
                    showDivider = false,
                )
            }
        }

        item(key = "group_downloads") {
            CerberusSettingsGroup(title = stringResource(R.string.cerberus_downloads)) {
                CerberusSettingsRow(
                    icon = Icons.Rounded.FolderZip,
                    title = stringResource(R.string.download_remove_archives),
                    subtitle = stringResource(R.string.download_remove_archives_subtitle),
                    onClick = {
                        removeArchives = !removeArchives
                        DownloadPreferences.setRemoveArchivesAfterInstall(context, removeArchives)
                    },
                    showDivider = true,
                    trailing = {
                        Switch(
                            checked = removeArchives,
                            onCheckedChange = { enabled ->
                                removeArchives = enabled
                                DownloadPreferences.setRemoveArchivesAfterInstall(context, enabled)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = CerberusTokens.onAccent,
                                checkedTrackColor = CerberusTokens.accent,
                            ),
                        )
                    },
                )
                InstallPrefRow(
                    title = R.string.install_consult_appinfo,
                    subtitle = R.string.install_consult_appinfo_subtitle,
                    checked = consultAppInfo,
                    onChecked = {
                        consultAppInfo = it
                        DownloadPreferences.setConsultAppInfo(context, it)
                    },
                )
                InstallPrefRow(
                    title = R.string.install_auto_executable,
                    subtitle = R.string.install_auto_executable_subtitle,
                    checked = autoExecutable,
                    onChecked = {
                        autoExecutable = it
                        DownloadPreferences.setAutoExecutable(context, it)
                    },
                )
                InstallPrefRow(
                    title = R.string.install_auto_normalize,
                    subtitle = R.string.install_auto_normalize_subtitle,
                    checked = autoNormalize,
                    onChecked = {
                        autoNormalize = it
                        DownloadPreferences.setAutoNormalize(context, it)
                    },
                )
                InstallPrefRow(
                    title = R.string.install_auto_patches,
                    subtitle = R.string.install_auto_patches_subtitle,
                    checked = autoPatches,
                    onChecked = {
                        autoPatches = it
                        DownloadPreferences.setAutoPatches(context, it)
                    },
                )
                InstallPrefRow(
                    title = R.string.install_keep_backups,
                    subtitle = R.string.install_keep_backups_subtitle,
                    checked = keepPatchBackups,
                    onChecked = {
                        keepPatchBackups = it
                        DownloadPreferences.setKeepPatchBackups(context, it)
                    },
                    divider = false,
                )
            }
        }

        item(key = "group_display") {
            CerberusSettingsGroup(title = stringResource(R.string.cerberus_settings_group_display)) {
                CerberusSettingsRow(
                    icon = Icons.Rounded.ScreenRotation,
                    title = stringResource(R.string.toggle_orientation),
                    subtitle = stringResource(R.string.cerberus_orientation_subtitle),
                    onClick = onToggleOrientation,
                    showDivider = false,
                )
            }
        }

        item(key = "group_about") {
            CerberusSettingsGroup(title = stringResource(R.string.cerberus_settings_group_about)) {
                CerberusSettingsRow(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.cerberus_licenses),
                    subtitle = stringResource(R.string.cerberus_licenses_subtitle),
                    onClick = {
                        noticesText = runCatching {
                            context.assets.open("cerberus/NOTICES.txt").bufferedReader().use { it.readText() }
                        }.getOrDefault("GPL-3.0")
                    },
                    showDivider = false,
                    trailing = {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelMedium,
                            color = CerberusTokens.textMuted,
                        )
                    },
                )
            }
        }
    }

    noticesText?.let { notices ->
        AlertDialog(
            onDismissRequest = { noticesText = null },
            containerColor = CerberusTokens.bgSurfaceElevated,
            titleContentColor = CerberusTokens.textPrimary,
            shape = RoundedCornerShape(CerberusTokens.radiusXl),
            title = {
                Text(
                    text = stringResource(R.string.cerberus_licenses),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = notices,
                        style = MaterialTheme.typography.bodySmall,
                        color = CerberusTokens.textSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { noticesText = null },
                    modifier = Modifier.heightIn(min = CerberusTokens.touch),
                ) {
                    Text(
                        text = stringResource(R.string.cerberus_close),
                        color = CerberusTokens.accentLight,
                    )
                }
            },
        )
    }
}

@Composable
private fun InstallPrefRow(
    title: Int,
    subtitle: Int,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    divider: Boolean = true,
) {
    CerberusSettingsRow(
        icon = Icons.Rounded.Tune,
        title = stringResource(title),
        subtitle = stringResource(subtitle),
        onClick = { onChecked(!checked) },
        showDivider = divider,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onChecked,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CerberusTokens.onAccent,
                    checkedTrackColor = CerberusTokens.accent,
                ),
            )
        },
    )
}
