package app.gamenative.install

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.R
import com.winlator.container.Container
import com.winlator.xenvironment.ImageFs
import java.io.File
import java.security.MessageDigest
import timber.log.Timber

/**
 * Unpacks FreeArc volumes without the original installer and without the FitGirl session.
 * Work files stay in [WORK]. Downloaded bins, Setup.exe and saves outside that directory stay.
 */
object FreeArcExtractor {
    const val WORK = "cerberus-freearc"
    const val POINTER = "cerberus-freearc.dir"
    const val MESSAGE = "Unpack the FreeArc volumes without the installer"
    const val INSTALL_WINE_VERSION = "proton-9.0-x86_64"
    const val INSTALL_EMULATOR = "Box64"
    private const val OUTPUT = "out"
    private const val PREV_WINE_EXTRA = "cerberusFreeArcPrevWine"
    private const val PREV_EMU_EXTRA = "cerberusFreeArcPrevEmulator"
    private const val SPACE_FACTOR = 8L
    private const val MARGIN_BYTES = 512L * 1024L * 1024L

    fun isSession(folder: File): Boolean {
        val pack = FreeArcRepackDetector.packRoot(folder) ?: folder
        return File(pack, POINTER).isFile || File(pack, FreeArcExtractorTool.BAT_NAME).isFile
    }

    /** Codec commands break on an apostrophe. Keep them outside the pack path. */
    fun sessionDir(context: Context, pack: File): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(pack.absolutePath.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return File(File(context.filesDir, "freearc"), digest)
    }

    fun sessionOf(folder: File): File? {
        val pack = FreeArcRepackDetector.packRoot(folder) ?: folder
        val pointer = File(pack, POINTER)
        if (!pointer.isFile) return null
        val path = pointer.readText().trim()
        if (path.isEmpty()) return null
        return File(path).takeIf { it.isDirectory }
    }

    fun requiredBytes(folder: File): Long {
        val pack = FreeArcRepackDetector.packRoot(folder) ?: folder
        val setup = FreeArcRepackDetector.setupExe(pack)?.length() ?: 0L
        return FreeArcRepackDetector.estimatePackedBytes(pack) * SPACE_FACTOR + setup + MARGIN_BYTES
    }

    fun requestCancel(folder: File) {
        val work = sessionOf(folder) ?: return
        File(work, "cancel").writeText("cancel\n")
    }

    fun prepareSession(context: Context, folder: File, availableBytes: Long): InstallInspection {
        val pack = FreeArcRepackDetector.packRoot(folder)
            ?: return failed(folder, context.getString(R.string.cerberus_freearc_no_volume))
        if (!FreeArcExtractorTool.pathAllowed(pack.absolutePath)) {
            return failed(pack, context.getString(R.string.cerberus_freearc_path))
        }
        val volumes = FreeArcRepackDetector.volumes(pack)
        if (volumes.isEmpty()) {
            return failed(pack, context.getString(R.string.cerberus_freearc_no_volume))
        }
        if (volumes.any { !FreeArcExtractorTool.volumeNameAllowed(it.name) }) {
            return failed(pack, context.getString(R.string.cerberus_freearc_no_volume))
        }
        val setup = FreeArcRepackDetector.setupExe(pack)
            ?: return failed(pack, context.getString(R.string.cerberus_freearc_unsupported_inno))
        val needed = requiredBytes(pack)
        if (needed > availableBytes) {
            return failed(pack, context.getString(R.string.cerberus_freearc_not_enough_space))
        }
        val work = sessionDir(context, pack)
        if (work.isDirectory) work.deleteRecursively()
        if (!work.mkdirs()) return failed(pack, context.getString(R.string.cerberus_freearc_tool_missing))
        File(pack, POINTER).writeText(work.absolutePath + "\n", Charsets.UTF_8)
        File(pack, WORK).deleteRecursively()
        val patched = File(work, "setup-patched.exe")
        val patch = FreeArcSignature.patchCopy(setup, patched)
        if (patch.contained543 && patch.replacements == 0) {
            work.deleteRecursively()
            return failed(pack, context.getString(R.string.cerberus_freearc_unsupported_inno))
        }
        if (patch.replacements > 0 && FreeArcSignature.containsSignature(patched, FreeArcSignature.FROM)) {
            work.deleteRecursively()
            return failed(pack, context.getString(R.string.cerberus_freearc_unsupported_inno))
        }
        if (setup.readBytes().contentEquals(patched.readBytes()) && patch.replacements > 0) {
            work.deleteRecursively()
            return failed(pack, context.getString(R.string.cerberus_freearc_unsupported_inno))
        }
        val toolError = FreeArcExtractorTool.placeTools(context, work)
        if (toolError != null) {
            work.deleteRecursively()
            return failed(pack, context.getString(R.string.cerberus_freearc_tool_missing))
        }
        val codecs = File(work, "codecs").apply { mkdirs() }
        File(work, "dispack070.exe").copyTo(File(codecs, "dispack070.exe"), overwrite = true)
        File(work, "delta.exe").copyTo(File(codecs, "delta.exe"), overwrite = true)
        File(codecs, "cls.ini").writeText(FreeArcCodecConfig.CLS_INI, Charsets.US_ASCII)
        val output = File(work, OUTPUT).apply { mkdirs() }
        File(work, "codecs.toml").writeText(
            FreeArcCodecConfig.toml(FreeArcCodecConfig.winePath(codecs.absolutePath)),
            Charsets.US_ASCII,
        )
        val done = ExtractionRuntime.completedFreeArcVolumes(work)
        val pending = volumes.map { it.name }.filter { it !in done }
        val names = if (done.isEmpty()) volumes.map { it.name } else pending
        val bat = FreeArcExtractorTool.writeLauncher(
            pack,
            names,
            FreeArcCodecConfig.winePath(work.absolutePath),
            FreeArcCodecConfig.winePath(output.absolutePath),
            resume = done.isNotEmpty(),
        )
        GameInstaller.choose(pack, bat.name, launchArgs = "", source = "FREEARC", confirmed = false)
        writeState(pack, InstallState.AWAITING_SESSION.name, MESSAGE)
        Timber.tag("CerberusInstall").i(
            "freearc session folder=%s volumes=%d patched=%d",
            pack.absolutePath,
            volumes.size,
            patch.replacements,
        )
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = pack.absolutePath,
            executable = bat.name,
            executables = GameInstaller.scanExecutables(pack),
            message = MESSAGE,
            launchArgs = "",
        )
    }

    fun beginInteractive(folder: File): InstallInspection {
        val pack = FreeArcRepackDetector.packRoot(folder) ?: folder
        refreshPendingLauncher(pack)
        val bat = File(pack, FreeArcExtractorTool.BAT_NAME)
        if (bat.isFile) {
            GameInstaller.choose(pack, bat.name, launchArgs = "", source = "FREEARC", confirmed = false)
        }
        writeState(pack, InstallState.INSTALLING.name, MESSAGE)
        return InstallInspection(
            state = InstallState.INSTALLING,
            folder = pack.absolutePath,
            executable = bat.name.takeIf { bat.isFile },
            executables = GameInstaller.scanExecutables(pack),
            message = MESSAGE,
            launchArgs = "",
        )
    }

    fun finalizeIfNeeded(folder: File): InstallInspection {
        val pack = FreeArcRepackDetector.packRoot(folder) ?: folder
        val output = File(sessionOf(pack) ?: File(pack, WORK), OUTPUT)
        val log = FreeArcExtractorTool.readLog(pack)
        val volumes = FreeArcRepackDetector.volumes(pack).map { it.name }
        if (ExtractCompletion.isMarked(pack) && output.isDirectory && contained(output).isNotEmpty() &&
            contained(output).none { escapes(output, it) }
        ) {
            mergeInto(output, pack)
            cleanup(pack)
            return GameInstaller.inspect(pack)
        }
        if (log == null) {
            val games = GameInstaller.scanExecutables(pack).filter { PayloadLocator.isGameExecutable(it) }
            if (games.isNotEmpty()) return GameInstaller.inspect(pack)
            return awaiting(pack)
        }
        val parsed = FreeArcLog.parse(log, volumes)
        if (!parsed.finished) return awaiting(pack)
        if (parsed.exitCode != 0 || parsed.cancelled || parsed.innoFailed || parsed.extractFailed) {
            val message = when {
                parsed.cancelled -> "The unpack was cancelled"
                parsed.innoFailed -> "This Inno Setup installer is not supported"
                else -> "Unpacking the volumes failed"
            }
            val work = sessionOf(pack)
            val keep = work != null && ExtractionRuntime.completedFreeArcVolumes(work).isNotEmpty() &&
                !parsed.cancelled && !parsed.innoFailed
            if (keep) {
                writeState(pack, InstallState.AWAITING_SESSION.name, message)
                return awaiting(pack)
            }
            cleanup(pack)
            writeState(pack, InstallState.FAILED.name, message)
            return failed(pack, message)
        }
        if (!output.isDirectory || contained(output).isEmpty()) {
            cleanup(pack)
            val message = "Unpacking the volumes failed"
            writeState(pack, InstallState.FAILED.name, message)
            return failed(pack, message)
        }
        val escaped = contained(output).filter { escapes(output, it) }
        if (escaped.isNotEmpty()) {
            cleanup(pack)
            val message = "Unpacking the volumes failed"
            writeState(pack, InstallState.FAILED.name, message)
            return failed(pack, message)
        }
        mergeInto(output, pack)
        cleanup(pack)
        val inspected = GameInstaller.inspect(pack)
        val games = inspected.executables.filter { PayloadLocator.isGameExecutable(it) }
        val ready = when {
            games.size == 1 -> GameInstaller.choose(pack, games.single(), confirmed = true, source = "USER")
            games.size > 1 -> inspected.copy(state = InstallState.PENDING, executable = null, message = "Choose the executable")
            else -> {
                val message = "Unpacking the volumes failed"
                writeState(pack, InstallState.FAILED.name, message)
                return failed(pack, message)
            }
        }
        val note = if (parsed.crcUnverified) {
            "Ready. The archive checksum was not verified; decoder status, file counts and sizes were."
        } else {
            ready.message
        }
        val withNote = ready.copy(message = note)
        writeState(pack, withNote.state.name, withNote.message)
        return withNote
    }

    fun applyInstallRuntime(context: Context, container: Container) {
        val wine = resolveInstallWineVersion(context)
        if (container.getExtra(PREV_WINE_EXTRA).isEmpty()) {
            container.putExtra(PREV_WINE_EXTRA, container.wineVersion ?: PrefManager.wineVersion)
            container.putExtra(PREV_EMU_EXTRA, container.emulator ?: PrefManager.emulator)
        }
        container.wineVersion = wine
        container.emulator = INSTALL_EMULATOR
        container.saveData()
    }

    fun restoreGameRuntime(container: Container) {
        val prevWine = container.getExtra(PREV_WINE_EXTRA)
        if (prevWine.isEmpty()) return
        val prevEmu = container.getExtra(PREV_EMU_EXTRA)
        val wine = if (prevWine.contains("x86_64", ignoreCase = true)) PrefManager.wineVersion else prevWine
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
    }

    fun resolveInstallWineVersion(context: Context): String {
        val candidates = linkedSetOf<String>()
        File(context.filesDir, "imagefs_shared/proton").listFiles()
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

    private fun refreshPendingLauncher(pack: File) {
        val work = sessionOf(pack) ?: return
        val done = ExtractionRuntime.completedFreeArcVolumes(work)
        if (done.isEmpty()) return
        val pending = FreeArcRepackDetector.volumes(pack).map { it.name }.filter { it !in done }
        if (pending.isEmpty()) return
        val output = File(work, OUTPUT)
        FreeArcExtractorTool.writeLauncher(
            pack,
            pending,
            FreeArcCodecConfig.winePath(work.absolutePath),
            FreeArcCodecConfig.winePath(output.absolutePath),
            resume = true,
        )
    }

    private fun awaiting(pack: File): InstallInspection {
        val bat = FreeArcExtractorTool.BAT_NAME.takeIf { File(pack, it).isFile }
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = pack.absolutePath,
            executable = bat ?: GameInstaller.inspect(pack).executable,
            executables = GameInstaller.scanExecutables(pack),
            message = MESSAGE,
            launchArgs = "",
        )
    }

    private fun cleanup(pack: File) {
        sessionOf(pack)?.deleteRecursively()
        File(pack, WORK).deleteRecursively()
        File(pack, POINTER).delete()
        File(pack, FreeArcExtractorTool.BAT_NAME).delete()
    }

    private fun contained(root: File): List<File> =
        root.walkTopDown().filter { it.isFile }.toList()

    fun escapes(root: File, file: File): Boolean {
        val base = root.canonicalFile.toPath()
        val path = file.canonicalFile.toPath()
        return !path.startsWith(base)
    }

    fun mergeInto(from: File, into: File) {
        val base = from.canonicalFile
        from.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.canonicalFile.relativeTo(base)
            if (relative.path.split(File.separatorChar, '/', '\\').any { it == ".." }) return@forEach
            val dest = File(into, relative.path)
            dest.parentFile?.mkdirs()
            file.copyTo(dest, overwrite = true)
        }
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
