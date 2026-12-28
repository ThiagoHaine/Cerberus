package app.gamenative.install

import java.io.File
import java.util.zip.ZipFile
import timber.log.Timber

/**
 * Finds the files a finished download actually wrote.
 * A torrent save directory may contain the archive itself, or a root folder
 * that contains it, plus engine files such as resume.data. The game title is
 * not used to invent a path.
 */
internal object PayloadLocator {
    private val secondaryVolume = listOf(
        Regex("(?i)\\.r\\d{2}$"),
        Regex("(?i)\\.z\\d{2}$"),
        Regex("(?i)\\.7z\\.(?!001$)\\d{3}$"),
        Regex("(?i)\\.part(?!0*1\\.rar$)\\d+\\.rar$"),
    )
    private val installerName = Regex("(?i)(^|/)(setup|install|installer)[^/]*\\.(exe|msi)$|\\.msi$")
    private val auxiliaryName = listOf(
        "unins", "uninstall", "crash", "updater", "update", "vcredist", "dxsetup",
        "dxwebsetup", "dotnet", "quicksfv", "verify", "redist", "scriptinterpreter",
        "fitgirl-extractor", "arc-unpack", "cerberus-arc-unpack", "cerberus-console-log",
        "cerberus-freearc", "dispack070", "innoextract", "cls-lolz", "xtool",
    )
    private val auxiliaryFolder = Regex("(?i)(^|/)(_?redist|_commonredist|__support|md5)(/|$)")

    fun isInstaller(relativePath: String): Boolean = installerName.containsMatchIn(relativePath.replace('\\', '/'))

    /**
     * The game installer, not a DLC or a redistributable that happens to be named setup.
     * Paths are sorted by the scanner, so the DLC folder would otherwise win.
     */
    fun primaryInstaller(paths: List<String>): String? {
        val installers = paths.map { it.replace('\\', '/') }.filter { isInstaller(it) && !isAuxiliary(it) }
        if (installers.isEmpty()) return null
        val base = installers.filter { path ->
            val lower = path.lowercase()
            !lower.startsWith("dlc/") && !lower.contains("/dlc/")
        }
        return (base.ifEmpty { installers }).minWithOrNull(
            compareBy<String> { path -> path.count { it == '/' } }.thenBy { it.length },
        )
    }

    fun isAuxiliary(relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/')
        val name = normalized.substringAfterLast('/').lowercase()
        // GOG offline installers drop a small helper next to the game. It is not playable.
        if (name == "handler.exe") return true
        if (auxiliaryFolder.containsMatchIn(normalized) ||
            normalized.contains("_CommonRedist", ignoreCase = true)
        ) {
            return true
        }
        return auxiliaryName.any { name.contains(it) }
    }

    fun isGameExecutable(relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/')
        if (!normalized.endsWith(".exe", ignoreCase = true)) return false
        return !isInstaller(normalized) && !isAuxiliary(normalized)
    }

    fun locate(download: File): Located {
        if (!download.exists()) {
            return missing(download, "The download folder is missing")
        }
        if (download.isFile) {
            return locateFile(download)
        }
        if (!download.isDirectory) {
            return missing(download, "The download folder is missing")
        }
        val files = download.walkTopDown()
            .onEnter { directory -> directory == download || !isIgnoredDirectory(directory) }
            .filter { it.isFile && !isEngineFile(it) }
            .toList()
        val archives = files.filter { isPrimaryArchive(it.name) }
        val executables = GameInstaller.scanExecutables(download)
            .filter { relative -> File(download, relative).let { !isEngineFile(it) } }
        val gameExecutables = executables.filter { isGameExecutable(it) }
        val installers = executables.filter { isInstaller(it) }
        // A soundtrack or manual zip next to setup.exe is not the game. Extracting
        // it first fails the install and never reaches the Windows installer.
        val payloadArchives = if (installers.isNotEmpty()) {
            archives.filter { archive -> !isArchiveWithoutProgram(archive) }
        } else {
            archives
        }
        val kind = when {
            payloadArchives.isNotEmpty() && gameExecutables.isEmpty() -> PayloadKind.ARCHIVE
            installers.isNotEmpty() && gameExecutables.isEmpty() -> PayloadKind.WINDOWS_INSTALLER
            executables.isEmpty() && archives.isEmpty() -> PayloadKind.EMPTY
            else -> PayloadKind.PORTABLE
        }
        val failure = if (kind == PayloadKind.EMPTY) {
            "No installable files were found in ${download.absolutePath}"
        } else {
            null
        }
        val located = Located(
            root = download,
            kind = kind,
            archives = payloadArchives.sortedByDescending { it.length() },
            executables = executables,
            installer = installers.minByOrNull { it.length },
            failure = failure,
        )
        log(download, located, files)
        return located
    }

    private fun locateFile(file: File): Located {
        val parent = file.parentFile ?: return missing(file, "The download folder is missing")
        val name = file.name
        val relative = name
        val archives = if (isPrimaryArchive(name)) listOf(file) else emptyList()
        val executables = if (name.endsWith(".exe", true) || name.endsWith(".msi", true)) listOf(relative) else emptyList()
        val kind = when {
            archives.isNotEmpty() -> PayloadKind.ARCHIVE
            executables.any { isInstaller(it) } -> PayloadKind.WINDOWS_INSTALLER
            executables.any { isGameExecutable(it) } -> PayloadKind.PORTABLE
            else -> PayloadKind.EMPTY
        }
        val located = Located(
            root = parent,
            kind = kind,
            archives = archives,
            executables = executables,
            installer = executables.firstOrNull { isInstaller(it) },
            failure = if (kind == PayloadKind.EMPTY) "No installable files were found in ${file.absolutePath}" else null,
        )
        log(file, located, listOf(file))
        return located
    }

    private fun log(download: File, located: Located, files: List<File>) {
        val sample = files.take(24).joinToString(", ") { file ->
            val relative = runCatching { file.relativeTo(if (download.isDirectory) download else download.parentFile!!).path }
                .getOrDefault(file.name)
            "$relative (${file.length()})"
        }
        Timber.tag(TAG).i(
            "download=%s exists=%s directory=%s kind=%s archives=%d executables=%s installer=%s files=%d sample=[%s] failure=%s",
            download.absolutePath,
            download.exists(),
            download.isDirectory,
            located.kind,
            located.archives.size,
            located.executables,
            located.installer,
            files.size,
            sample,
            located.failure,
        )
    }

    /**
     * True when the zip listing has no Windows program. Those files are extras
     * (soundtrack, manual, art) and must not replace a setup.exe that sits beside them.
     * An unreadable zip stays a payload, so a real archive is not skipped.
     */
    private fun isArchiveWithoutProgram(archive: File): Boolean {
        if (!archive.name.endsWith(".zip", ignoreCase = true) || !archive.isFile) return false
        return try {
            ZipFile(archive).use { zip ->
                zip.entries().asSequence().none { entry ->
                    val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
                    name.endsWith(".exe", ignoreCase = true) || name.endsWith(".msi", ignoreCase = true)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isPrimaryArchive(name: String): Boolean {
        val lower = name.lowercase()
        if (secondaryVolume.any { it.containsMatchIn(lower) }) return false
        return lower.endsWith(".zip") || lower.endsWith(".7z") || lower.endsWith(".rar") ||
            lower.endsWith(".tar") || lower.endsWith(".tgz") || lower.endsWith(".tar.gz") ||
            lower.endsWith(".7z.001") || Regex("(?i)\\.part0*1\\.rar$").containsMatchIn(lower)
    }

    private fun isEngineFile(file: File): Boolean {
        val name = file.name.lowercase()
        return name == "resume.data" || name.endsWith(".torrent") || name.startsWith(".cerberus") || name == ".gamenative"
    }

    private fun isIgnoredDirectory(directory: File): Boolean {
        val name = directory.name.lowercase()
        return name.startsWith(".cerberus") || name == ".gamenative"
    }

    private fun missing(download: File, message: String) = Located(
        root = download,
        kind = PayloadKind.EMPTY,
        archives = emptyList(),
        executables = emptyList(),
        installer = null,
        failure = message,
    )

    data class Located(
        val root: File,
        val kind: PayloadKind,
        val archives: List<File>,
        val executables: List<String>,
        val installer: String?,
        val failure: String?,
    )

    private const val TAG = "CerberusInstall"
}
