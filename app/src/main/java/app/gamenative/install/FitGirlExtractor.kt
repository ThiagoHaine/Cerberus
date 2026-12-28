package app.gamenative.install

import android.content.Context
import app.gamenative.PrefManager
import com.winlator.container.Container
import com.winlator.xenvironment.ImageFs
import java.io.File
import java.security.MessageDigest
import timber.log.Timber

/**
 * Prepares a FitGirl unpack session that runs [FitGirlExtractorTool] (`arc-unpack.exe`)
 * under Wine instead of the interactive `setup.exe` / ISDone path.
 *
 * arc-unpack executes the repack's own install script (FreeArc codecs + post-install
 * steps) and exits on its own — no interactive UI and no `pause`. The codecs still
 * need Windows PEs from the pack, so this is not a host-native unpack like ZIP/Inno.
 *
 * Install sessions use Proton **x86_64** + Box64 (unarc/CLS hangs under arm64ec+FEX).
 * After extract, the game container returns to the app's default arm64 Proton.
 */
object FitGirlExtractor {
    /**
     * Folder name for the extract. The guest writes it on `Z:` (imagefs), not inside the
     * pack: drive `A:` is the pack itself, so a target under `A:` makes arc-unpack treat
     * `inner.fgpack` (a file the script builds, then extracts) as a missing volume and stop.
     * A leading dot in the name confuses some Wine/codec paths.
     */
    const val STAGING = "cerberus-fg-staging"
    /** Shared parent on `Z:`. Each pack unpacks into its own child of this folder. */
    const val STAGING_GUEST = "Z:\\home\\xuser\\$STAGING"
    private const val LEGACY_STAGING = ".cerberus-fg-staging"
    private const val OWNER_MARKER = ".cerberus-fg-owner"

    /**
     * Host folder for this pack only: `{app}/files/imagefs/home/xuser/cerberus-fg-staging/<id>`.
     * A shared staging directory let `refreshFromDisk` promote one game into another pack.
     */
    fun stagingDir(pack: File): File {
        val appRoot = pack.parentFile?.parentFile ?: return File(pack, STAGING)
        return File(File(appRoot, "files/imagefs/home/xuser/$STAGING"), stagingId(pack))
    }

    /** Wine path matching [stagingDir]. `Z:` is the imagefs root, outside drive `A:`. */
    fun stagingGuest(pack: File): String = "$STAGING_GUEST\\${stagingId(pack)}"

    fun stagingId(pack: File): String {
        val path = runCatching { pack.canonicalFile.absolutePath }.getOrDefault(pack.absolutePath)
        return MessageDigest.getInstance("SHA-256")
            .digest(path.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
    }

    fun hasStaging(pack: File): Boolean =
        ownedStaging(pack) != null ||
            File(pack, STAGING).isDirectory ||
            File(pack, LEGACY_STAGING).isDirectory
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
     * Copies `arc-unpack.exe` into [folder], writes the launch marker, and leaves the
     * install in [InstallState.AWAITING_SESSION] so the existing Wine guest path
     * starts the unpacker instead of `setup.exe`.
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
            ?: return failed(pack, "arc-unpack.exe is unavailable")
        val staging = stagingDir(pack)
        staging.mkdirs()
        writeOwner(staging, pack)
        val bat = FitGirlExtractorTool.writeSessionBat(pack, stagingGuest(pack))
        // Args live inside the bat (absolute %CD% paths + log). Empty launchArgs avoid the
        // "exe steals empty argv" Wine path that broke the first Skul spike.
        GameInstaller.choose(
            folder = pack,
            executable = bat.name,
            workingDirectory = "",
            launchArgs = "",
            source = "FITGIRL",
            confirmed = false,
        )
        writeState(pack, InstallState.AWAITING_SESSION.name, MESSAGE)
        Timber.tag("CerberusInstall").i(
            "fitgirl session folder=%s tool=%s launcher=%s staging=%s volumes=%d",
            pack.absolutePath,
            tool.name,
            bat.name,
            staging.name,
            FitGirlRepackDetector.volumes(pack).size,
        )
        val executables = GameInstaller.scanExecutables(pack)
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = pack.absolutePath,
            executable = bat.name,
            executables = executables,
            message = MESSAGE,
            launchArgs = "",
        )
    }

    /**
     * Kept for tests / older markers. Live sessions launch [FitGirlExtractorTool.BAT_NAME]
     * with empty args; the bat embeds `install --no-elevate` so the repack script,
     * including post-install, still runs. arc-unpack's own output is kept in the log.
     */
    fun guestArgs(
        @Suppress("UNUSED_PARAMETER") staging: File,
        @Suppress("UNUSED_PARAMETER") pack: File = staging.parentFile ?: staging,
    ): String = FitGirlExtractorTool.installCommand(stagingGuest(pack))

    /**
     * Pin the container to Proton x86_64 + Box64 for `arc-unpack.exe`.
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
        val outside = ownedStaging(folder)
        val staging = outside ?: File(folder, STAGING)
        var promoted = false
        if (staging.isDirectory) {
            val stagedExecutables = GameInstaller.scanExecutables(staging)
            val stagedGames = stagedExecutables.filter { PayloadLocator.isGameExecutable(it) }
            val finishedUnpack = ExtractCompletion.isMarked(folder) &&
                stagedExecutables.any { it.endsWith(".exe", ignoreCase = true) }
            if (stagedGames.isNotEmpty() || finishedUnpack) {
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
                // Replace the arc-unpack launch marker with the real game.
                GameInstaller.choose(folder, games.single(), confirmed = true, source = "USER")
            } else {
                val current = GameInstaller.inspect(folder)
                if (current.state == InstallState.READY && !current.executable.isNullOrBlank()) {
                    current
                } else {
                    current.copy(
                        state = InstallState.PENDING,
                        executable = null,
                        message = "Choose the executable",
                    )
                }
            }
            writeState(folder, inspected.state.name, inspected.message)
            return inspected
        }
        if (inspected.state == InstallState.READY || inspected.state == InstallState.PENDING) {
            cleanupInstallArtifacts(folder, staging)
            writeState(folder, inspected.state.name, inspected.message)
            return inspected
        }
        val batOnDisk = FitGirlExtractorTool.BAT_NAME.takeIf { File(folder, it).isFile }
        val toolOnDisk = FitGirlExtractorTool.EXE_NAME.takeIf { File(folder, it).isFile }
            ?: FitGirlExtractorTool.LEGACY_EXE_NAME.takeIf { File(folder, it).isFile }
        if (isFitGirl(folder) || toolOnDisk != null || batOnDisk != null) {
            val logTail = FitGirlExtractorTool.readLogTail(folder)
            val message = if (!logTail.isNullOrBlank()) {
                "arc-unpack failed:\n$logTail"
            } else {
                MESSAGE
            }
            ExtractionRuntime.noteOutcome(folder)
            if (toolOnDisk != null && batOnDisk == null) {
                FitGirlExtractorTool.writeSessionBat(folder)
            }
            writeState(folder, InstallState.AWAITING_SESSION.name, message)
            return inspected.copy(
                state = InstallState.AWAITING_SESSION,
                executable = batOnDisk ?: FitGirlExtractorTool.BAT_NAME.takeIf {
                    File(folder, FitGirlExtractorTool.BAT_NAME).isFile
                } ?: toolOnDisk ?: inspected.executable,
                message = message,
                launchArgs = "",
            )
        }
        return inspected
    }

    private fun cleanupInstallArtifacts(folder: File, staging: File) {
        if (staging.isDirectory) staging.deleteRecursively()
        stagingDir(folder).deleteRecursively()
        File(folder, LEGACY_STAGING).deleteRecursively()
        File(folder, FitGirlExtractorTool.EXE_NAME).delete()
        File(folder, FitGirlExtractorTool.BAT_NAME).delete()
        File(folder, "cerberus-arc-unpack-con.bat").delete()
        File(folder, FitGirlExtractorTool.CONSOLE_LOG_NAME).delete()
        File(folder, FitGirlExtractorTool.CONSOLE_LOG_STOP).delete()
        File(folder, FitGirlExtractorTool.LOG_NAME).delete()
        File(folder, FitGirlExtractorTool.OUT_NAME).delete()
        File(folder, FitGirlExtractorTool.EXIT_NAME).delete()
        File(folder, FitGirlExtractorTool.LEGACY_EXE_NAME).delete()
        File(folder, ".fgtmp").deleteRecursively()
        File(folder, STAGING).deleteRecursively()
    }

    fun beginInteractive(folder: File): InstallInspection {
        val staging = stagingDir(folder)
        staging.mkdirs()
        writeOwner(staging, folder)
        val exe = File(folder, FitGirlExtractorTool.EXE_NAME)
        val bat = if (exe.isFile) {
            ExtractionRuntime.noteOutcome(folder)
            FitGirlExtractorTool.writeSessionBat(folder, stagingGuest(folder))
        } else {
            File(folder, FitGirlExtractorTool.BAT_NAME)
        }
        if (bat.isFile) {
            GameInstaller.choose(folder, bat.name, launchArgs = "", source = "FITGIRL", confirmed = false)
        }
        writeState(folder, InstallState.INSTALLING.name, MESSAGE)
        return InstallInspection(
            state = InstallState.INSTALLING,
            folder = folder.absolutePath,
            executable = bat.name.takeIf { bat.isFile },
            executables = GameInstaller.scanExecutables(folder),
            message = MESSAGE,
            launchArgs = "",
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

    /**
     * Staging that belongs to [pack]. A directory without an owner marker is accepted
     * only at this pack's own path, so a leftover shared folder cannot be promoted
     * into the wrong game.
     */
    private fun ownedStaging(pack: File): File? {
        val staging = stagingDir(pack)
        if (!staging.isDirectory) return null
        val owner = File(staging, OWNER_MARKER)
        if (!owner.isFile) return staging
        val recorded = owner.readText().trim()
        val expected = runCatching { pack.canonicalFile.absolutePath }.getOrDefault(pack.absolutePath)
        return staging.takeIf { recorded.equals(expected, ignoreCase = true) }
    }

    private fun writeOwner(staging: File, pack: File) {
        if (!staging.isDirectory && !staging.mkdirs()) return
        val path = runCatching { pack.canonicalFile.absolutePath }.getOrDefault(pack.absolutePath)
        File(staging, OWNER_MARKER).writeText(path)
    }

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
