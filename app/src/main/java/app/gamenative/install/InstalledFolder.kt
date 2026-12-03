package app.gamenative.install

import android.content.Context
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.container.ContainerManager
import java.io.File

/**
 * The library row can still point at the torrent save directory after the game
 * was unpacked into CustomGames and the container's A: drive. Play and the
 * executable picker have to use the folder that actually holds the game.
 */
object InstalledFolder {
    data class KnownContainer(val folder: File, val executable: String)

    fun resolve(context: Context, title: String, recorded: File?): File? {
        val containers = runCatching { ContainerManager(context).containers }
            .getOrDefault(emptyList())
            .mapNotNull { container ->
                val path = ContainerUtils.getADrivePath(container.drives) ?: return@mapNotNull null
                KnownContainer(File(path), container.executablePath.orEmpty())
            }
        val roots = runCatching { CustomGameScanner.scanRootPaths.map { File(it) } }
            .getOrDefault(emptyList())
        return resolve(title, recorded, roots, containers)
    }

    fun resolve(
        title: String,
        recorded: File?,
        roots: List<File>,
        containers: List<KnownContainer> = emptyList(),
    ): File? {
        val recordedDir = recorded?.takeIf { it.isDirectory }
        if (recordedDir != null && hasPickerExecutable(recordedDir)) return recordedDir
        containers.mapNotNull { known ->
            val folder = known.folder.takeIf { it.isDirectory } ?: return@mapNotNull null
            val score = score(title, recordedDir, folder)
            if (score <= 0) return@mapNotNull null
            val executable = known.executable.replace('\\', '/')
            val selected = GameInstaller.isExplicitLaunchTarget(executable) &&
                GameInstaller.isInside(folder, executable)
            if (!selected && !hasPickerExecutable(folder)) return@mapNotNull null
            score to folder
        }.maxByOrNull { it.first }?.second?.let { return it }
        return roots.asSequence()
            .filter { it.isDirectory }
            .flatMap { root -> root.listFiles()?.asSequence() ?: emptySequence() }
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { folder ->
                val score = score(title, recordedDir, folder)
                if (score <= 0 || !hasPickerExecutable(folder)) null else score to folder
            }
            .maxByOrNull { it.first }
            ?.second
    }

    private fun score(title: String, recorded: File?, folder: File): Int {
        if (recorded != null && same(recorded, folder)) return 100
        return nameScore(title, folder.name)
    }

    internal fun nameScore(title: String, folderName: String): Int {
        if (folderName.equals(title, ignoreCase = true)) return 90
        val tokens = tokens(title)
        if (tokens.isEmpty()) return 0
        val lower = folderName.lowercase()
        val matched = tokens.filter { lower.contains(it) }
        if (matched.isEmpty()) return 0
        val strong = matched.size == tokens.size || matched.any { it.length >= 8 }
        if (!strong) return 0
        return 40 + matched.sumOf { it.length.coerceAtMost(12) }
    }

    private fun tokens(title: String): List<String> =
        title.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in SKIPPED }

    private fun hasPickerExecutable(folder: File): Boolean =
        ExtractCompletion.pickerExecutables(GameInstaller.scanExecutables(folder)).isNotEmpty()

    private fun same(left: File, right: File): Boolean {
        if (left.absolutePath.equals(right.absolutePath, ignoreCase = true)) return true
        return runCatching {
            left.canonicalPath.equals(right.canonicalPath, ignoreCase = true)
        }.getOrDefault(false)
    }

    private val SKIPPED = setOf("fitgirl", "repack", "edition", "deluxe", "complete", "goty")
}
