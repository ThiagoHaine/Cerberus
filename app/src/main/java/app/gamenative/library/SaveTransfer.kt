package app.gamenative.library

import app.gamenative.install.ArchiveExtractor
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Exports and imports a save directory that already lives inside the game folder.
 * Nothing outside that relative directory is read or written.
 */
object SaveTransfer {
    fun exportToZip(gameFolder: File, relativeDir: String, zipFile: File) {
        val saveDir = directory(gameFolder, relativeDir)
        zipFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            saveDir.walkTopDown().filter { it.isFile }.forEach { file ->
                val name = file.relativeTo(saveDir).path.replace('\\', '/')
                if (ArchiveExtractor.safeChild(saveDir, name) == null) return@forEach
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun importFromZip(gameFolder: File, relativeDir: String, zipFile: File) {
        val saveDir = directory(gameFolder, relativeDir)
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries().toList()
            entries.forEach { entry ->
                if (ArchiveExtractor.safeChild(saveDir, entry.name) == null) {
                    throw IllegalArgumentException("The save archive contains an unsafe path")
                }
            }
            if (!saveDir.mkdirs() && !saveDir.isDirectory) {
                throw IllegalStateException("The save directory cannot be created")
            }
            entries.forEach { entry ->
                val target = ArchiveExtractor.safeChild(saveDir, entry.name) ?: return@forEach
                if (entry.isDirectory) {
                    target.mkdirs()
                    return@forEach
                }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun directory(gameFolder: File, relativeDir: String): File {
        val dir = ArchiveExtractor.safeChild(gameFolder, relativeDir)
            ?: throw IllegalArgumentException("The save path leaves the game folder")
        if (dir.exists() && !dir.isDirectory) {
            throw IllegalArgumentException("The save path is not a directory")
        }
        return dir
    }
}
