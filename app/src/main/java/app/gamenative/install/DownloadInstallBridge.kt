package app.gamenative.install

import android.content.Context
import java.io.File
import java.util.zip.ZipFile
import timber.log.Timber

enum class PayloadKind { PORTABLE, ARCHIVE, WINDOWS_INSTALLER, EMPTY }

data class InstallPlan(
    val kind: PayloadKind,
    val download: File,
    val destination: File,
    val requiredBytes: Long,
    val availableBytes: Long,
    val archives: List<File>,
    val executables: List<String>,
    val failure: String? = null,
)

/**
 * Turns a finished download folder into an installation plan.
 * The torrent job itself is only read by the caller. This object never changes it.
 * A Windows installer stays out of [InstallState.READY] until [confirmInteractive].
 */
object DownloadInstallBridge {
    const val STATE_FILE = ".cerberus-install.txt"
    const val PASSWORD_REQUIRED = "The archive is password protected"
    /** First silent try for encrypted Online-Fix (and similar) archives before prompting. */
    const val DEFAULT_ARCHIVE_PASSWORD = "online-fix.me"
    private const val STAGING = ".cerberus-staging"

    fun plan(download: File, destination: File, availableBytes: Long): InstallPlan {
        val located = PayloadLocator.locate(download)
        val root = if (download.isDirectory) download else download.parentFile ?: download
        val required = when {
            located.kind == PayloadKind.ARCHIVE -> located.archives.sumOf { uncompressed(it) }
            located.kind == PayloadKind.EMPTY -> 0L
            FitGirlRepackDetector.matches(root) -> FitGirlExtractor.requiredBytes(root)
            FreeArcRepackDetector.matches(root) -> FreeArcExtractor.requiredBytes(root)
            else -> folderSize(root)
        }
        Timber.tag("CerberusInstall").i(
            "plan download=%s destination=%s kind=%s required=%d available=%d archives=%s",
            download.absolutePath,
            destination.absolutePath,
            located.kind,
            required,
            availableBytes,
            located.archives.map { it.absolutePath },
        )
        return InstallPlan(
            kind = located.kind,
            download = download,
            destination = destination,
            requiredBytes = required,
            availableBytes = availableBytes,
            archives = located.archives,
            executables = located.executables,
            failure = located.failure,
        )
    }

    fun execute(
        plan: InstallPlan,
        cancelled: () -> Boolean = { false },
        removeArchives: Boolean = true,
        password: String? = null,
        onProgress: (Int) -> Unit = {},
        context: Context? = null,
    ): InstallInspection {
        if (plan.requiredBytes > plan.availableBytes) {
            return failed(plan.destination, "Not enough free space")
        }
        return when (plan.kind) {
            PayloadKind.EMPTY -> failed(plan.destination, plan.failure ?: "The download folder is missing")
            PayloadKind.WINDOWS_INSTALLER -> {
                val root = planRoot(plan)
                val fitGirl = FitGirlRepackDetector.packRoot(root)
                val freeArc = if (fitGirl == null) FreeArcRepackDetector.packRoot(root) else null
                if (context != null && fitGirl != null) {
                    FitGirlExtractor.prepareSession(context, fitGirl, plan.availableBytes)
                } else if (context != null && freeArc != null) {
                    FreeArcExtractor.prepareSession(context, freeArc, plan.availableBytes)
                } else {
                    awaiting(plan)
                }
            }
            PayloadKind.PORTABLE -> {
                if (plan.download.canonicalFile != plan.destination.canonicalFile) {
                    copyTree(plan.download, plan.destination)
                }
                finish(plan.destination, GameInstaller.inspect(plan.destination))
            }
            PayloadKind.ARCHIVE -> {
                val first = extractStaged(plan, cancelled, removeArchives, password, onProgress)
                if (
                    first.message == PASSWORD_REQUIRED &&
                    password.isNullOrBlank()
                ) {
                    Timber.tag("CerberusInstall").i(
                        "retrying encrypted archive with default password",
                    )
                    extractStaged(plan, cancelled, removeArchives, DEFAULT_ARCHIVE_PASSWORD, onProgress)
                } else {
                    first
                }
            }
        }
    }

    private fun planRoot(plan: InstallPlan): File =
        if (plan.download.isDirectory) plan.download else plan.destination

    fun beginInteractive(folder: File, context: Context? = null): InstallInspection {
        if (FitGirlRepackDetector.matches(folder) || File(folder, FitGirlExtractorTool.EXE_NAME).isFile) {
            if (context != null) FitGirlExtractorTool.placeConsoleLog(context, folder)
            return FitGirlExtractor.beginInteractive(folder)
        }
        if (FreeArcRepackDetector.matches(folder) || FreeArcExtractor.isSession(folder)) {
            return FreeArcExtractor.beginInteractive(folder)
        }
        return markWindowsInstallerRunning(folder)
    }

    /**
     * Opens the repack's own `setup.exe` under Wine. FitGirl normally unpacks
     * without that installer; this is the explicit fallback after the user confirms.
     */
    fun beginWindowsInstaller(folder: File): InstallInspection {
        val inspection = GameInstaller.inspect(folder)
        val installer = inspection.executables.firstOrNull { PayloadLocator.isInstaller(it) }
            ?: return inspection.copy(state = InstallState.FAILED, message = "No Windows installer was found")
        GameInstaller.choose(folder, installer, source = "USER", confirmed = true)
        writeState(folder, InstallState.INSTALLING.name, "Running the Windows installer")
        return inspection.copy(
            state = InstallState.INSTALLING,
            executable = installer,
            launchArgs = "",
            message = "Running the Windows installer",
        )
    }

    private fun markWindowsInstallerRunning(folder: File): InstallInspection {
        val inspection = GameInstaller.inspect(folder)
        val installer = inspection.executable?.takeIf { PayloadLocator.isInstaller(it) }
            ?: inspection.executables.firstOrNull { PayloadLocator.isInstaller(it) }
            ?: inspection.executables.firstOrNull()
        writeState(folder, InstallState.INSTALLING.name, "Running the Windows installer")
        return inspection.copy(
            state = InstallState.INSTALLING,
            executable = installer,
            message = "Running the Windows installer",
        )
    }

    fun confirmInteractive(
        folder: File,
        executable: String,
        workingDirectory: String = "",
        launchArgs: String = "",
    ): InstallInspection {
        val chosen = GameInstaller.choose(folder, executable, workingDirectory, launchArgs)
        if (chosen.state != InstallState.READY) {
            writeState(folder, InstallState.FAILED.name, chosen.message)
            return chosen
        }
        writeState(folder, InstallState.READY.name, "Ready")
        return chosen
    }

    /**
     * A process that died during [InstallState.INSTALLING] must not look installed.
     * Files already on disk, including saves, stay where they are.
     */
    fun reconcile(folder: File): InstallInspection {
        if (FitGirlExtractor.isFitGirl(folder) ||
            File(folder, FitGirlExtractorTool.EXE_NAME).isFile ||
            File(folder, FitGirlExtractor.STAGING).isDirectory
        ) {
            return FitGirlExtractor.finalizeIfNeeded(folder)
        }
        if (FreeArcExtractor.isSession(folder) || FreeArcRepackDetector.matches(folder)) {
            return FreeArcExtractor.finalizeIfNeeded(folder)
        }
        val inspected = GameInstaller.inspect(folder)
        if (inspected.state == InstallState.READY || inspected.state == InstallState.PENDING) {
            writeState(folder, inspected.state.name, inspected.message)
            return inspected
        }
        val record = InstallJournal.read(folder)
        if (record != null && record.phase != InstallPhase.READY && record.phase != InstallPhase.FAILED) {
            return inspected.copy(state = InstallState.INSTALLING, message = record.message)
        }
        val state = readState(folder)
        if (state == InstallState.INSTALLING.name) {
            writeState(folder, InstallState.FAILED.name, "Installation was interrupted")
            return failed(folder, "Installation was interrupted")
        }
        return inspected
    }

    private fun extractStaged(
        plan: InstallPlan,
        cancelled: () -> Boolean,
        removeArchives: Boolean,
        password: String?,
        onProgress: (Int) -> Unit,
    ): InstallInspection {
        if (plan.archives.isEmpty()) return failed(plan.destination, "The archive is missing")
        if (!plan.destination.mkdirs() && !plan.destination.isDirectory) {
            return failed(plan.destination, "The destination cannot be created")
        }
        val staging = File(plan.destination, STAGING)
        staging.deleteRecursively()
        writeState(plan.destination, InstallState.INSTALLING.name, "Extracting")
        val usable = plan.archives.filter { it.isFile && it.length() > 0L }
        val totalBytes = usable.sumOf { it.length() }.coerceAtLeast(1L)
        var doneBytes = 0L
        var extractedAny = false
        for (archive in plan.archives) {
            if (!archive.isFile || archive.length() == 0L) {
                Timber.tag("CerberusInstall").w("skip empty archive=%s", archive.absolutePath)
                continue
            }
            val archiveBytes = archive.length()
            Timber.tag("CerberusInstall").i(
                "extract archive=%s bytes=%d destination=%s",
                archive.absolutePath,
                archiveBytes,
                staging.absolutePath,
            )
            val extracted = ArchiveExtractor.extract(
                archive,
                staging,
                plan.availableBytes,
                cancelled,
                password = password,
                fraction = { fraction ->
                    val current = doneBytes + (archiveBytes * fraction.coerceIn(0f, 1f)).toLong()
                    onProgress(((current * 100L) / totalBytes).toInt().coerceIn(0, 100))
                },
            )
            onProgress((((doneBytes + archiveBytes) * 100L) / totalBytes).toInt().coerceIn(0, 100))
            doneBytes += archiveBytes
            if (cancelled()) {
                staging.deleteRecursively()
                writeState(plan.destination, InstallState.FAILED.name, extracted.message)
                return extracted.copy(folder = plan.destination.absolutePath, state = InstallState.FAILED)
            }
            if (extracted.state == InstallState.FAILED) {
                if (!extractedAny) {
                    staging.deleteRecursively()
                    writeState(plan.destination, InstallState.FAILED.name, extracted.message)
                    return extracted.copy(folder = plan.destination.absolutePath, state = InstallState.FAILED)
                }
                Timber.tag("CerberusInstall").w(
                    "companion archive skipped archive=%s message=%s",
                    archive.name,
                    extracted.message,
                )
                continue
            }
            extractedAny = true
        }
        if (!extractedAny) {
            staging.deleteRecursively()
            val message = "The archive is missing"
            writeState(plan.destination, InstallState.FAILED.name, message)
            return failed(plan.destination, message)
        }
        staging.listFiles().orEmpty().forEach { child ->
            val target = File(plan.destination, child.name)
            if (target.exists()) target.deleteRecursively()
            if (!child.renameTo(target)) child.copyRecursively(target, overwrite = true)
        }
        staging.deleteRecursively()
        val finished = finish(plan.destination, GameInstaller.inspect(plan.destination))
        if (removeArchives && finished.state != InstallState.FAILED) {
            plan.archives.forEach { archive -> archive.delete() }
        }
        return finished
    }

    private fun finish(folder: File, inspection: InstallInspection): InstallInspection {
        if (inspection.state == InstallState.AWAITING_SESSION) {
            writeState(folder, InstallState.AWAITING_SESSION.name, inspection.message)
            return inspection
        }
        val installersOnly = inspection.executables.isNotEmpty() &&
            inspection.executables.all { PayloadLocator.isInstaller(it) }
        if (installersOnly) {
            writeState(folder, InstallState.AWAITING_SESSION.name, "Run the Windows installer")
            return inspection.copy(
                state = InstallState.AWAITING_SESSION,
                executable = null,
                message = "Run the Windows installer",
            )
        }
        writeState(folder, inspection.state.name, inspection.message)
        return inspection
    }

    private fun awaiting(plan: InstallPlan): InstallInspection {
        val installer = plan.executables.firstOrNull { PayloadLocator.isInstaller(it) }
            ?: plan.executables.firstOrNull()
        writeState(plan.destination, InstallState.AWAITING_SESSION.name, "Run the Windows installer")
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = plan.destination.absolutePath,
            executable = installer,
            executables = plan.executables,
            message = "Run the Windows installer",
        )
    }

    private fun copyTree(from: File, to: File) {
        if (!to.mkdirs() && !to.isDirectory) return
        from.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(from).path.replace('\\', '/')
            val target = ArchiveExtractor.safeChild(to, relative) ?: return@forEach
            target.parentFile?.mkdirs()
            file.copyTo(target, overwrite = true)
        }
    }

    private fun uncompressed(archive: File): Long {
        if (!archive.name.endsWith(".zip", ignoreCase = true)) return archive.length()
        return ZipFile(archive).use { zip ->
            zip.entries().toList().filter { !it.isDirectory }.sumOf { entry ->
                if (entry.size >= 0) entry.size else archive.length()
            }
        }
    }

    private fun folderSize(folder: File): Long =
        folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun writeState(folder: File, state: String, message: String) {
        if (!folder.mkdirs() && !folder.isDirectory) return
        File(folder, STATE_FILE).writeText("state=$state\nmessage=$message\n")
    }

    /**
     * Failure text written when an unpack guest stops short of a finished install.
     * Null when the folder is ready, still waiting, or has no tool error to show.
     * Lines that name the failure (`error:`, `exit=`, `arc-unpack failed`) come first
     * so the reason is visible without scrolling past the scan.
     */
    fun guestFailureNotice(folder: File): String? {
        val file = File(folder, STATE_FILE)
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        return guestFailureNotice(text)
    }

    fun guestFailureNotice(stateFile: String): String? {
        val text = stateFile.replace("\r\n", "\n").replace('\r', '\n')
        val state = text.lineSequence()
            .firstOrNull { it.startsWith("state=") }
            ?.substringAfter("state=")
            ?.trim()
        if (state == InstallState.READY.name || state == InstallState.PENDING.name) return null
        val marker = "\nmessage="
        val at = when {
            text.startsWith("message=") -> "message=".length
            text.contains(marker) -> text.indexOf(marker) + marker.length
            else -> return null
        }
        val message = text.substring(at).trim()
        if (message.isBlank()) return null
        val failure = state == InstallState.FAILED.name ||
            message.startsWith("arc-unpack failed") ||
            message.contains("failed", ignoreCase = true) ||
            message.contains("error:", ignoreCase = true)
        if (!failure) return null
        val lines = message.lines()
        val headline = lines.filter { line ->
            val trimmed = line.trim()
            trimmed.startsWith("error:", ignoreCase = true) ||
                trimmed.startsWith("exit=") ||
                trimmed.startsWith("arc-unpack failed")
        }
        if (headline.isEmpty()) return message
        val rest = lines.filter { it !in headline }
        return (headline + listOf("") + rest).joinToString("\n").trim()
    }

    /**
     * Message for a Wine guest that just closed. A finished game stays quiet.
     * An unpack that died before it could record `error:` still has to say so:
     * the state file is left on the waiting text when the console log is empty.
     */
    fun guestCloseMessage(
        installState: String,
        executable: String?,
        notice: String?,
        stopped: String,
    ): String? {
        if (installState == InstallState.READY.name) return null
        if (!notice.isNullOrBlank()) return notice
        val name = executable?.replace('\\', '/')?.substringAfterLast('/')
        val unpack = name.equals(FitGirlExtractorTool.BAT_NAME, ignoreCase = true) ||
            name.equals(FreeArcExtractorTool.BAT_NAME, ignoreCase = true)
        if (installState == InstallState.AWAITING_SESSION.name && unpack) return stopped
        return null
    }

    private fun readState(folder: File): String? {
        val file = File(folder, STATE_FILE)
        if (!file.isFile) return null
        return file.readLines().firstNotNullOfOrNull { line ->
            if (line.startsWith("state=")) line.substringAfter("state=").trim() else null
        }
    }

    private fun failed(folder: File, message: String) = InstallInspection(
        state = InstallState.FAILED,
        folder = folder.absolutePath,
        executable = null,
        executables = emptyList(),
        message = message,
    )
}
