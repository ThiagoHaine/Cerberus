package app.gamenative.install

import android.content.Context
import app.gamenative.PrefManager
import com.winlator.container.Container
import com.winlator.xenvironment.ImageFs
import java.io.File
import timber.log.Timber

/**
 * Prepares a FitGirl unpack session that runs [FitGirlExtractorTool] under Wine
 * instead of the interactive `setup.exe` / ISDone path.
 *
 * The FreeArc volumes still need the pack's own `unarc.dll` (Windows PE), so this
 * is not a host-native unpack like ZIP/Inno. Post-install redistributables and
 * script rebuilds are out of scope for v1.
 *
 * Install sessions use Proton **x86_64** + Box64 (unarc/CLS hangs under arm64ec+FEX).
 * After extract, the game container returns to the app's default arm64 Proton.
 */
object FitGirlExtractor {
    const val STAGING = ".cerberus-fg-staging"
    const val MESSAGE = "Extract FitGirl volumes without the installer"
    /** Catalog / `bionic_wine_entries` x86_64 Proton used for the unpack guest. */
    const val INSTALL_WINE_VERSION = "proton-9.0-x86_64"
    const val INSTALL_EMULATOR = "Box64"
    private const val PREV_WINE_EXTRA = "cerberusFitGirlPrevWine"
    private const val PREV_EMU_EXTRA = "cerberusFitGirlPrevEmulator"
    private const val SPACE_FACTOR = 3L
    private const val MARGIN_BYTES = 256L * 1024L * 1024L

    fun isFitGirl(folder: File): Boolean = FitGirlRepackDetector.matches(folder)

    fun requiredBytes(folder: File): Long {
        val pack = FitGirlRepackDetector.packRoot(folder) ?: folder
        val packed = FitGirlRepackDetector.estimatePackedBytes(pack)
        return packed * SPACE_FACTOR + MARGIN_BYTES
    }

    /**
     * Copies the extractor into [folder], writes the launch marker, and leaves the
     * install in [InstallState.AWAITING_SESSION] so the existing Wine guest path
     * starts `fitgirl-extractor.exe` instead of `setup.exe`.
     */
    fun prepareSession(context: Context, folder: File, availableBytes: Long): InstallInspection {
        val pack = FitGirlRepackDetector.packRoot(folder)
            ?: return failed(folder, "Not a FitGirl FreeArc repack")
        if (!isAnsiSafe(pack.absolutePath)) {
            return failed(
                pack,
                "The pack path must use Windows ANSI characters for FitGirl extraction",
            )
        }
        val needed = requiredBytes(pack)
        if (needed > availableBytes) {
            return failed(pack, "Not enough free space")
        }
        val tool = FitGirlExtractorTool.placeInFolder(context, pack)
            ?: return failed(pack, "fitgirl-extractor.exe is unavailable")
        val staging = File(pack, STAGING)
        staging.mkdirs()
        val args = guestArgs(staging)
        GameInstaller.choose(
            folder = pack,
            executable = tool.name,
            workingDirectory = "",
            launchArgs = args,
            source = "FITGIRL",
            confirmed = false,
        )
        writeState(pack, InstallState.AWAITING_SESSION.name, MESSAGE)
        Timber.tag("CerberusInstall").i(
            "fitgirl session folder=%s tool=%s staging=%s volumes=%d",
            pack.absolutePath,
            tool.name,
            staging.name,
            FitGirlRepackDetector.volumes(pack).size,
        )
        val executables = GameInstaller.scanExecutables(pack)
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = pack.absolutePath,
            executable = tool.name,
            executables = executables,
            message = MESSAGE,
            launchArgs = args,
        )
    }

    fun guestArgs(staging: File): String {
        // Working dir is the pack folder. Do not write "A:\ -d" — the trailing
        // backslash escapes the space and Wine receives a single "A: -d" token.
        val dest = staging.name.replace(" ", "\\ ")
        return ". -d $dest --exclude fg-selective-*"
    }

    /**
     * Pin the container to Proton x86_64 + Box64 for `fitgirl-extractor.exe`.
     * Remembers the previous wine/emulator so [restoreGameRuntime] can put the
     * game back on the default arm64 stack.
     */
    fun applyInstallRuntime(context: Context, container: Container) {
        val wine = resolveInstallWineVersion(context)
        if (container.getExtra(PREV_WINE_EXTRA).isEmpty()) {
            container.putExtra(PREV_WINE_EXTRA, container.wineVersion ?: PrefManager.wineVersion)
            container.putExtra(PREV_EMU_EXTRA, container.emulator ?: PrefManager.emulator)
        }
        if (container.wineVersion == wine && container.emulator == INSTALL_EMULATOR) {
            container.saveData()
            return
        }
        container.wineVersion = wine
        container.emulator = INSTALL_EMULATOR
        container.saveData()
        Timber.tag("CerberusInstall").i(
            "fitgirl install runtime wine=%s emulator=%s (was %s / %s)",
            wine,
            INSTALL_EMULATOR,
            container.getExtra(PREV_WINE_EXTRA),
            container.getExtra(PREV_EMU_EXTRA),
        )
    }

    /**
     * After unpack, run the game on the saved (arm64) Proton — or [PrefManager]
     * defaults when the saved value was already x86_64.
     */
    fun restoreGameRuntime(container: Container) {
        val prevWine = container.getExtra(PREV_WINE_EXTRA)
        if (prevWine.isEmpty()) return
        val prevEmu = container.getExtra(PREV_EMU_EXTRA)
        val wine = if (prevWine.contains("x86_64", ignoreCase = true)) {
            PrefManager.wineVersion
        } else {
            prevWine
        }
        val emulator = when {
            prevWine.contains("x86_64", ignoreCase = true) -> PrefManager.emulator
            prevEmu.isNotBlank() -> prevEmu
            else -> Container.DEFAULT_EMULATOR
        }
        container.wineVersion = wine
        container.emulator = emulator
        container.putExtra(PREV_WINE_EXTRA, null)
        container.putExtra(PREV_EMU_EXTRA, null)
        container.saveData()
        Timber.tag("CerberusInstall").i(
            "fitgirl game runtime restored wine=%s emulator=%s",
            wine,
            emulator,
        )
    }

    /** Prefer `proton-9.0-x86_64`, else any installed `*x86_64*` Proton layer. */
    fun resolveInstallWineVersion(context: Context): String {
        val candidates = linkedSetOf<String>()
        val shared = File(context.filesDir, "imagefs_shared/proton")
        shared.listFiles()
            ?.filter { it.isDirectory && it.name.contains("x86_64", ignoreCase = true) }
            ?.mapTo(candidates) { it.name }
        runCatching {
            File(ImageFs.find(context).rootDir, "opt").listFiles()
                ?.filter { it.isDirectory && it.name.contains("x86_64", ignoreCase = true) }
                ?.mapTo(candidates) { it.name }
        }
        if (INSTALL_WINE_VERSION in candidates) return INSTALL_WINE_VERSION
        return candidates.sorted().lastOrNull() ?: INSTALL_WINE_VERSION
    }

    /**
     * After the Wine guest exits, promote staging into the pack folder when game
     * executables appeared there. Otherwise keep awaiting or report failure.
     *
     * FitGirl packs keep `setup.exe` + `fg-*.bin` after a successful unpack; readiness
     * is "game .exe on disk", not "bins gone".
     */
    fun finalizeIfNeeded(folder: File): InstallInspection {
        val staging = File(folder, STAGING)
        var promoted = false
        if (staging.isDirectory) {
            val stagedGames = GameInstaller.scanExecutables(staging)
                .filter { PayloadLocator.isGameExecutable(it) }
            if (stagedGames.isNotEmpty()) {
                promote(staging, folder)
                promoted = true
            }
        }
        if (promoted) {
            cleanupInstallArtifacts(folder, staging)
        }
        var inspected = GameInstaller.inspect(folder)
        val games = inspected.executables.filter { PayloadLocator.isGameExecutable(it) }
        if (games.isNotEmpty()) {
            cleanupInstallArtifacts(folder, staging)
            inspected = if (games.size == 1) {
                // Replace the fitgirl-extractor launch marker with the real game.
                GameInstaller.choose(folder, games.single(), confirmed = true, source = "USER")
            } else {
                GameInstaller.inspect(folder).copy(
                    state = InstallState.PENDING,
                    executable = null,
                    message = "Choose the executable",
                )
            }
            writeState(folder, inspected.state.name, inspected.message)
            return inspected
        }
        if (inspected.state == InstallState.READY || inspected.state == InstallState.PENDING) {
            cleanupInstallArtifacts(folder, staging)
            writeState(folder, inspected.state.name, inspected.message)
            return inspected
        }
        if (isFitGirl(folder) || File(folder, FitGirlExtractorTool.EXE_NAME).isFile) {
            writeState(folder, InstallState.AWAITING_SESSION.name, MESSAGE)
            return inspected.copy(
                state = InstallState.AWAITING_SESSION,
                executable = FitGirlExtractorTool.EXE_NAME.takeIf {
                    File(folder, it).isFile
                } ?: inspected.executable,
                message = MESSAGE,
                launchArgs = FitGirlExtractor.guestArgs(File(folder, STAGING)),
            )
        }
        return inspected
    }

    private fun cleanupInstallArtifacts(folder: File, staging: File) {
        if (staging.isDirectory) staging.deleteRecursively()
        File(folder, FitGirlExtractorTool.EXE_NAME).delete()
        File(folder, ".fgtmp").deleteRecursively()
        File(folder, STAGING).deleteRecursively()
    }

    fun beginInteractive(folder: File): InstallInspection {
        val tool = File(folder, FitGirlExtractorTool.EXE_NAME)
        val staging = File(folder, STAGING).apply { mkdirs() }
        val args = guestArgs(staging)
        if (tool.isFile) {
            GameInstaller.choose(folder, tool.name, launchArgs = args, source = "FITGIRL", confirmed = false)
        }
        writeState(folder, InstallState.INSTALLING.name, MESSAGE)
        return InstallInspection(
            state = InstallState.INSTALLING,
            folder = folder.absolutePath,
            executable = tool.name.takeIf { tool.isFile },
            executables = GameInstaller.scanExecutables(folder),
            message = MESSAGE,
            launchArgs = args,
        )
    }

    private fun promote(staging: File, destination: File) {
        staging.listFiles().orEmpty().forEach { child ->
            if (child.name.startsWith(".")) return@forEach
            val target = File(destination, child.name)
            if (target.exists()) target.deleteRecursively()
            if (!child.renameTo(target)) {
                child.copyRecursively(target, overwrite = true)
                child.deleteRecursively()
            }
        }
    }

    /** unarc.dll takes ANSI paths; reject obvious non-Latin-1 folder names. */
    fun isAnsiSafe(path: String): Boolean = path.all { ch -> ch.code in 32..126 || ch == '/' || ch == '\\' }

    private fun writeState(folder: File, state: String, message: String) {
        if (!folder.mkdirs() && !folder.isDirectory) return
        File(folder, DownloadInstallBridge.STATE_FILE).writeText("state=$state\nmessage=$message\n")
    }

    private fun failed(folder: File, message: String) = InstallInspection(
        state = InstallState.FAILED,
        folder = folder.absolutePath,
        executable = null,
        executables = emptyList(),
        message = message,
    )
}
