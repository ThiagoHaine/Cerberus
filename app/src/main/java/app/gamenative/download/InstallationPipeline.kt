package app.gamenative.download

import app.gamenative.install.CompatibilityState
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallInspection
import app.gamenative.install.InstallJournal
import app.gamenative.install.InstallPhase
import app.gamenative.install.InstallState
import java.io.File
import timber.log.Timber

data class InstallationOptions(
    val consultAppInfo: Boolean = true,
    val autoExecutable: Boolean = true,
    val autoNormalize: Boolean = true,
    val autoPatches: Boolean = true,
    val keepPatchBackups: Boolean = true,
)

/**
 * Continua depois da extração. A API externa é opcional: sem rede, a heurística
 * e a escolha manual seguem. Nenhum executável é aberto para ser identificado.
 */
class InstallationPipeline(private val appInfo: AppInfoSource) {
    suspend fun prepare(
        folder: File,
        appId: Long?,
        options: InstallationOptions = InstallationOptions(),
        gameName: String = folder.name,
    ): InstallInspection {
        if (!folder.isDirectory) {
            return GameInstaller.inspect(folder)
        }
        val current = GameInstaller.inspect(folder)
        if (current.state == InstallState.AWAITING_SESSION) {
            return current
        }
        note(folder, InstallPhase.FETCHING_APPINFO, "Reading launch metadata")
        val info = if (options.consultAppInfo && appId != null && appId > 0) {
            runCatching { appInfo.info(appId) }.getOrNull()
        } else {
            null
        }
        note(folder, InstallPhase.RESOLVING_GAME_DIRECTORY, "Finding the game directory")
        note(folder, InstallPhase.NORMALIZING_INSTALLATION, "Normalizing the installation")
        val (root, _) = if (options.autoNormalize) {
            GameInstallationNormalizer.normalize(folder, info)
        } else {
            folder to emptyList()
        }
        note(root, InstallPhase.APPLYING_PATCHES, "Applying companion overlays and authorized patches")
        if (options.autoPatches) {
            runCatching {
                GameCompanionOverlay.apply(folder, root, options.keepPatchBackups)
            }.onFailure {
                Timber.tag("CerberusInstall").w(it, "companion-overlay failed for %s", root.absolutePath)
            }
            runCatching { GamePatchManager.applyAuthorized(root, options.keepPatchBackups) }
        }
        note(root, InstallPhase.RESOLVING_EXECUTABLE, "Choosing the executable")
        if (options.autoExecutable && !GameInstaller.isUserConfirmed(root)) {
            val launch = info?.primaryWindowsLaunch()
            val paths = GameInstaller.scanExecutables(root)
            val selected = GameExecutableResolver.select(
                gameName = info?.name ?: gameName,
                paths = paths,
                officialPath = launch?.executable,
            )
            if (selected != null) {
                val fromAppInfo = selected.reasons.contains("official-path") || selected.reasons.contains("official-name")
                GameInstaller.choose(
                    root,
                    selected.relativePath,
                    if (fromAppInfo) launch?.workingDirectory.orEmpty() else "",
                    if (fromAppInfo) launch?.arguments.orEmpty() else "",
                    source = if (fromAppInfo) "STEAM_APPINFO" else "HEURISTIC",
                    confirmed = false,
                )
            }
        }
        note(root, InstallPhase.PREPARING_RUNTIME, "Preparing the runtime profile")
        note(root, InstallPhase.CLEANING_UP, "Finishing")
        val inspection = GameInstaller.inspect(root)
        val phase = if (inspection.state == InstallState.READY || inspection.state == InstallState.PENDING || inspection.state == InstallState.AWAITING_SESSION) {
            InstallPhase.READY
        } else {
            InstallPhase.FAILED
        }
        val relative = if (root.absolutePath == folder.absolutePath) "" else root.relativeTo(folder).path.replace('\\', '/')
        InstallJournal.write(root, phase, CompatibilityState.UNTESTED, inspection.message, relative)
        if (root.absolutePath != folder.absolutePath) {
            InstallJournal.write(folder, phase, CompatibilityState.UNTESTED, inspection.message, relative)
        }
        return inspection
    }

    private fun note(folder: File, phase: InstallPhase, message: String) {
        InstallJournal.write(folder, phase, CompatibilityState.UNTESTED, message, "")
    }
}
