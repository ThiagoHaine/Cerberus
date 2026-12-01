package app.gamenative.install

import java.io.File

/**
 * Detects a FitGirl FreeArc repack layout: Inno `setup.exe` plus `fg-*.bin` volumes.
 * Name heuristics never invent a path; only files already on disk decide.
 */
object FitGirlRepackDetector {
    private val volumeName = Regex("(?i)^fg-.+\\.bin$")
    private val selectiveVolume = Regex("(?i)^fg-selective-.*\\.bin$")

    /**
     * Directory that actually holds `setup.exe` + `fg-*.bin`.
     * A torrent save dir often wraps that folder one level deeper.
     */
    fun packRoot(folder: File): File? {
        if (!folder.isDirectory) return null
        if (matchesExact(folder)) return folder
        return folder.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.firstOrNull { matchesExact(it) }
    }

    fun matches(folder: File): Boolean = packRoot(folder) != null

    fun matchesExact(folder: File): Boolean {
        if (!folder.isDirectory) return false
        val setup = setupExe(folder) ?: return false
        if (!InnoSetupExtractor.isInno(setup)) return false
        return volumes(folder).isNotEmpty()
    }

    fun matchesPaths(paths: Iterable<String>): Boolean {
        val normalized = paths.map { it.replace('\\', '/') }
        val hasSetup = normalized.any { path ->
            val name = path.substringAfterLast('/')
            name.equals("setup.exe", ignoreCase = true) && !path.contains("/redist/", ignoreCase = true)
        }
        if (!hasSetup) return false
        return normalized.any { path -> volumeName.matches(path.substringAfterLast('/')) }
    }

    fun setupExe(folder: File): File? {
        val direct = File(folder, "setup.exe")
        if (direct.isFile) return direct
        return folder.listFiles()
            ?.firstOrNull { it.isFile && it.name.equals("setup.exe", ignoreCase = true) }
    }

    fun volumes(folder: File, includeSelective: Boolean = false): List<File> {
        return folder.listFiles()
            ?.filter { file ->
                file.isFile && volumeName.matches(file.name) &&
                    (includeSelective || !selectiveVolume.matches(file.name))
            }
            .orEmpty()
            .sortedBy { it.name.lowercase() }
    }

    fun hasMd5Manifest(folder: File): Boolean {
        val md5 = File(folder, "MD5")
        if (!md5.isDirectory) return false
        return md5.listFiles()?.any { it.isFile && it.name.endsWith(".md5", ignoreCase = true) } == true
    }

    fun estimatePackedBytes(folder: File): Long = volumes(folder).sumOf { it.length() }
}
