package app.gamenative.install

import java.io.File
import java.io.FileInputStream

/**
 * Inno Setup next to FreeArc volumes, when the folder is not a FitGirl repack.
 * FitGirl keeps priority: `fg-*.bin` never enters this pipeline.
 * The repacker name is not consulted.
 */
object FreeArcRepackDetector {
    private val magic = byteArrayOf('A'.code.toByte(), 'r'.code.toByte(), 'C'.code.toByte(), 0x01)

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
        if (FitGirlRepackDetector.matchesExact(folder)) return false
        val setup = setupExe(folder) ?: return false
        if (!InnoSetupExtractor.isInno(setup)) return false
        return volumes(folder).isNotEmpty()
    }

    fun setupExe(folder: File): File? {
        return folder.listFiles()?.firstOrNull { file ->
            file.isFile && file.name.equals("setup.exe", ignoreCase = true)
        }
    }

    fun volumes(folder: File): List<File> {
        return folder.listFiles()
            ?.filter { file -> file.isFile && file.name.endsWith(".bin", ignoreCase = true) && isFreeArc(file) }
            .orEmpty()
            .sortedBy { it.name.lowercase() }
    }

    fun isFreeArc(file: File): Boolean {
        if (!file.isFile || file.length() < magic.size) return false
        val header = ByteArray(magic.size)
        FileInputStream(file).use { input ->
            if (input.read(header) != magic.size) return false
        }
        return header.contentEquals(magic)
    }

    fun estimatePackedBytes(folder: File): Long = volumes(folder).sumOf { it.length() }
}
