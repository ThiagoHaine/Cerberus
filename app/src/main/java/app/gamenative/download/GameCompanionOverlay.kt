package app.gamenative.download

import app.gamenative.install.ArchiveExtractor
import app.gamenative.install.InstallState
import java.io.File
import timber.log.Timber

data class CompanionOverlayResult(
    val sources: List<String> = emptyList(),
    val applied: List<String> = emptyList(),
    val backups: List<String> = emptyList(),
)

/**
 * Merges sibling patch folders/files (and leftover extract debris) onto the
 * chosen game root. Only content already present next to the install is used.
 */
object GameCompanionOverlay {
    private val NAME_BOOST = Regex("(?i)(fix|patch|repair|update|crack|online)")
    private val MARKERS = setOf(
        "dlllist.txt",
        "onlinefix.ini",
        "onlinefix.url",
        "onlinefix64.dll",
        "steamoverlay64.dll",
        "stubdrm64.dll",
        "winmm.dll",
        "custom.dll",
    )
    private val ARCHIVE_SUFFIXES = listOf(".zip", ".7z", ".rar", ".tar", ".tgz", ".tar.gz", ".7z.001")

    fun apply(
        extracted: File,
        gameRoot: File,
        keepBackup: Boolean = true,
    ): CompanionOverlayResult {
        if (!extracted.isDirectory || !gameRoot.isDirectory) return CompanionOverlayResult()
        val extractedCanon = extracted.canonicalFile
        val rootCanon = gameRoot.canonicalFile
        if (extractedCanon.path == rootCanon.path) return CompanionOverlayResult()

        val siblings = extracted.listFiles().orEmpty()
            .filter { child ->
                !child.name.startsWith(".") &&
                    child.canonicalFile.path != rootCanon.path &&
                    !child.name.equals(".cerberus-staging", ignoreCase = true)
            }
        if (siblings.isEmpty()) return CompanionOverlayResult()

        val applied = mutableListOf<String>()
        val backups = mutableListOf<String>()
        val sources = mutableListOf<String>()
        val temps = mutableListOf<File>()

        try {
            for (sibling in siblings) {
                val source = resolveSource(sibling, rootCanon, temps) ?: continue
                val accept = if (sibling.isFile && !isArchive(sibling.name)) {
                    isCompanionFile(sibling, rootCanon)
                } else {
                    isCompanion(source, rootCanon)
                }
                if (!accept) continue
                sources += sibling.name
                if (sibling.isFile && !isArchive(sibling.name)) {
                    overlayFile(sibling, File(rootCanon, sibling.name), rootCanon, keepBackup, applied, backups)
                } else {
                    val targetRoot = directoryOverlayTarget(source, rootCanon)
                    overlayTree(source, targetRoot, keepBackup, applied, backups, pathRoot = rootCanon)
                }
            }
        } finally {
            temps.forEach { it.deleteRecursively() }
        }

        if (applied.isNotEmpty()) {
            Timber.tag("CerberusInstall").i(
                "companion-overlay root=%s sources=%s files=%d",
                rootCanon.absolutePath,
                sources.joinToString(),
                applied.size,
            )
        }
        return CompanionOverlayResult(sources = sources.distinct(), applied = applied, backups = backups)
    }

    internal fun isCompanion(candidate: File, gameRoot: File): Boolean {
        if (!candidate.isDirectory) return false
        if (File(candidate, "dlllist.txt").isFile) return true
        if (NAME_BOOST.containsMatchIn(candidate.name)) return true
        val prefixed = File(gameRoot, candidate.name)
        if (prefixed.isDirectory) {
            val hasFiles = candidate.walkTopDown()
                .onEnter { !it.name.startsWith(".") }
                .any { it.isFile }
            if (hasFiles) return true
        }
        return candidate.walkTopDown()
            .onEnter { !it.name.startsWith(".") }
            .filter { it.isFile }
            .take(400)
            .any { file ->
                val relative = file.relativeTo(candidate).path.replace('\\', '/')
                relative.isNotEmpty() && File(gameRoot, relative).isFile
            }
    }

    /** Patch folders merge onto the game root; same-named trees merge into that child. */
    internal fun directoryOverlayTarget(source: File, gameRoot: File): File {
        if (!source.isDirectory) return gameRoot
        if (File(source, "dlllist.txt").isFile || NAME_BOOST.containsMatchIn(source.name)) return gameRoot
        val prefixed = File(gameRoot, source.name)
        return if (prefixed.isDirectory) prefixed else gameRoot
    }

    internal fun isCompanionFile(file: File, gameRoot: File): Boolean {
        if (!file.isFile) return false
        if (isArchive(file.name)) return true
        val name = file.name.lowercase()
        if (name in MARKERS) return true
        return File(gameRoot, file.name).isFile
    }

    private fun resolveSource(sibling: File, gameRoot: File, temps: MutableList<File>): File? {
        if (sibling.isDirectory) return sibling
        if (!sibling.isFile) return null
        if (!isArchive(sibling.name)) return sibling
        val staging = File(gameRoot.parentFile ?: gameRoot, ".cerberus-companion-${sibling.nameWithoutExtension}")
        staging.deleteRecursively()
        if (!staging.mkdirs() && !staging.isDirectory) return null
        temps += staging
        val available = (gameRoot.usableSpace).coerceAtLeast(sibling.length() * 2)
        val extracted = ArchiveExtractor.extract(sibling, staging, available)
        if (extracted.state == InstallState.FAILED) {
            Timber.tag("CerberusInstall").w(
                "companion archive skipped archive=%s message=%s",
                sibling.name,
                extracted.message,
            )
            return null
        }
        val children = staging.listFiles().orEmpty().filter { !it.name.startsWith(".") }
        return when {
            children.size == 1 && children.single().isDirectory -> children.single()
            children.isNotEmpty() -> staging
            else -> null
        }
    }

    private fun overlayTree(
        source: File,
        targetRoot: File,
        keepBackup: Boolean,
        applied: MutableList<String>,
        backups: MutableList<String>,
        pathRoot: File,
    ) {
        source.walkTopDown()
            .onEnter { !it.name.startsWith(".") }
            .filter { it.isFile }
            .forEach { file ->
                val relative = file.relativeTo(source).path.replace('\\', '/')
                if (relative.isEmpty()) return@forEach
                val target = ArchiveExtractor.safeChild(targetRoot, relative) ?: return@forEach
                overlayFile(file, target, pathRoot, keepBackup, applied, backups)
            }
    }

    private fun overlayFile(
        source: File,
        target: File,
        pathRoot: File,
        keepBackup: Boolean,
        applied: MutableList<String>,
        backups: MutableList<String>,
    ) {
        if (!source.isFile) return
        val relative = runCatching { target.relativeTo(pathRoot).path.replace('\\', '/') }
            .getOrElse { target.name }
        if (keepBackup && target.isFile) {
            val backupRoot = File(pathRoot, ".cerberus-patch-backup/companion-overlay")
            val backup = File(backupRoot, relative)
            backup.parentFile?.mkdirs()
            target.copyTo(backup, overwrite = true)
            backups += relative
        }
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
        applied += relative
    }

    private fun isArchive(name: String): Boolean {
        val lower = name.lowercase()
        return ARCHIVE_SUFFIXES.any { lower.endsWith(it) } ||
            Regex("(?i)\\.part0*1\\.rar$").containsMatchIn(lower)
    }
}
