package app.gamenative.torrent

import java.io.File

/**
 * Cada tentativa de um mesmo info-hash fica numa pasta própria.
 * Apagar uma tentativa cancelada não pode alcançar a pasta de outra.
 */
internal object DownloadFolders {
    fun key(infoHash: String, attempt: Long): String = "${infoHash.lowercase()}-$attempt"

    fun canDelete(saveDir: String, otherSaveDirs: Collection<String>): Boolean {
        if (saveDir.isBlank()) return false
        val path = File(saveDir).path
        return otherSaveDirs.none { other -> other.isNotBlank() && File(other).path.equals(path, ignoreCase = true) }
    }
}
