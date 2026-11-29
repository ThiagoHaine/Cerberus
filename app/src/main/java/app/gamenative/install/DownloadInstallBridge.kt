package app.gamenative.install

import java.io.File
import java.util.zip.ZipFile

enum class PayloadKind { PORTABLE, ARCHIVE, WINDOWS_INSTALLER, EMPTY }

data class InstallPlan(
    val kind: PayloadKind,
    val download: File,
    val destination: File,
    val requiredBytes: Long,
    val availableBytes: Long,
    val archive: File?,
    val executables: List<String>,
)

/**
 * Turns a finished download folder into an installation plan.
 * The torrent job itself is only read by the caller. This object never changes it.
 * A Windows installer stays out of [InstallState.READY] until [confirmInteractive].
 */
object DownloadInstallBridge {
    const val STATE_FILE = ".cerberus-install.txt"
    private const val STAGING = ".cerberus-staging"
    private val installerName = Regex("(?i)(^|/)(setup|install|installer)[^/]*\\.exe$")

    fun plan(download: File, destination: File, availableBytes: Long): InstallPlan {
        val archives = download.takeIf { it.isDirectory }?.listFiles().orEmpty().filter { isArchive(it) }
        val executables = if (download.isDirectory) GameInstaller.scanExecutables(download) else emptyList()
        val archive = archives.singleOrNull()
        val kind = when {
            !download.isDirectory -> PayloadKind.EMPTY
            archive != null && executables.isEmpty() -> PayloadKind.ARCHIVE
            executables.isNotEmpty() && executables.all { installerName.containsMatchIn(it) } -> PayloadKind.WINDOWS_INSTALLER
            executables.isEmpty() && archives.isEmpty() -> PayloadKind.EMPTY
            else -> PayloadKind.PORTABLE
        }
        val required = when (kind) {
            PayloadKind.ARCHIVE -> archive?.let { uncompressed(it) } ?: 0L
            PayloadKind.EMPTY -> 0L
            else -> folderSize(download)
        }
        return InstallPlan(kind, download, destination, required, availableBytes, archive, executables)
    }

    fun execute(
        plan: InstallPlan,
        cancelled: () -> Boolean = { false },
        removeArchives: Boolean = true,
    ): InstallInspection {
        if (plan.requiredBytes > plan.availableBytes) {
            return failed(plan.destination, "Not enough free space")
        }
        return when (plan.kind) {
            PayloadKind.EMPTY -> failed(plan.destination, "The download folder is missing")
            PayloadKind.WINDOWS_INSTALLER -> awaiting(plan)
            PayloadKind.PORTABLE -> {
                if (plan.download.canonicalFile != plan.destination.canonicalFile) {
                    copyTree(plan.download, plan.destination)
                }
                finish(plan.destination, GameInstaller.inspect(plan.destination))
            }
            PayloadKind.ARCHIVE -> extractStaged(plan, cancelled, removeArchives)
        }
    }

    fun beginInteractive(folder: File): InstallInspection {
        val inspection = GameInstaller.inspect(folder)
        val installer = inspection.executables.firstOrNull { installerName.containsMatchIn(it) }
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
        val record = InstallJournal.read(folder)
        if (record != null && record.phase != InstallPhase.READY && record.phase != InstallPhase.FAILED) {
            return GameInstaller.inspect(folder).copy(state = InstallState.INSTALLING, message = record.message)
        }
        val state = readState(folder)
        if (state == InstallState.INSTALLING.name) {
            writeState(folder, InstallState.FAILED.name, "Installation was interrupted")
            return failed(folder, "Installation was interrupted")
        }
        return GameInstaller.inspect(folder)
    }

    private fun extractStaged(plan: InstallPlan, cancelled: () -> Boolean, removeArchives: Boolean): InstallInspection {
        val archive = plan.archive ?: return failed(plan.destination, "The archive is missing")
        if (!plan.destination.mkdirs() && !plan.destination.isDirectory) {
            return failed(plan.destination, "The destination cannot be created")
        }
        val staging = File(plan.destination, STAGING)
        staging.deleteRecursively()
        writeState(plan.destination, InstallState.INSTALLING.name, "Extracting")
        val extracted = ArchiveExtractor.extract(archive, staging, plan.availableBytes, cancelled)
        if (extracted.state == InstallState.FAILED || cancelled()) {
            staging.deleteRecursively()
            writeState(plan.destination, InstallState.FAILED.name, extracted.message)
            return extracted.copy(folder = plan.destination.absolutePath, state = InstallState.FAILED)
        }
        staging.listFiles().orEmpty().forEach { child ->
            val target = File(plan.destination, child.name)
            if (target.exists()) target.deleteRecursively()
            if (!child.renameTo(target)) child.copyRecursively(target, overwrite = true)
        }
        staging.deleteRecursively()
        if (removeArchives) plan.archive?.delete()
        return finish(plan.destination, GameInstaller.inspect(plan.destination))
    }

    private fun finish(folder: File, inspection: InstallInspection): InstallInspection {
        val installersOnly = inspection.executables.isNotEmpty() &&
            inspection.executables.all { installerName.containsMatchIn(it) }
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
        writeState(plan.destination, InstallState.AWAITING_SESSION.name, "Run the Windows installer")
        return InstallInspection(
            state = InstallState.AWAITING_SESSION,
            folder = plan.destination.absolutePath,
            executable = null,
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

    private fun isArchive(file: File): Boolean {
        val name = file.name.lowercase()
        return file.isFile && (name.endsWith(".zip") || name.endsWith(".7z") || name.endsWith(".rar"))
    }

    private fun writeState(folder: File, state: String, message: String) {
        if (!folder.mkdirs() && !folder.isDirectory) return
        File(folder, STATE_FILE).writeText("state=$state\nmessage=$message\n")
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
