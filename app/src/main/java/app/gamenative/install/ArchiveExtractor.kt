package app.gamenative.install

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipFile
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException

internal object ArchiveExtractor {
    fun extract(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (Long) -> Unit = {},
    ): InstallInspection {
        val name = archive.name.lowercase()
        return if (name.endsWith(".zip")) {
            extractZip(archive, destination, availableBytes, cancelled, progress)
        } else {
            extractNative(archive, destination, availableBytes, cancelled, progress)
        }
    }

    fun extractZip(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (Long) -> Unit = {},
    ): InstallInspection {
        if (!archive.isFile) {
            return failed(destination, "The archive is missing")
        }
        if (!destination.mkdirs() && !destination.isDirectory) {
            return failed(destination, "The destination cannot be created")
        }
        if (encryptedZip(archive)) {
            destination.deleteRecursively()
            return failed(destination, "The archive is password protected")
        }
        ZipFile(archive).use { zip ->
            val entries = zip.entries().toList()
            val declared = entries.filter { !it.isDirectory }.sumOf { if (it.size >= 0) it.size else 0L }
            if (declared > archive.length() * MAX_EXPANSION && declared > MAX_EXPANSION_FLOOR) {
                destination.deleteRecursively()
                return failed(destination, "The archive expands too far")
            }
            if (declared > availableBytes) {
                destination.deleteRecursively()
                return failed(destination, "Not enough free space")
            }
            var written = 0L
            for (entry in entries) {
                if (cancelled()) {
                    destination.deleteRecursively()
                    return failed(destination, "Extraction was cancelled")
                }
                val target = safeChild(destination, entry.name) ?: run {
                    destination.deleteRecursively()
                    return failed(destination, "The archive contains an unsafe path")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read
                            if (written > availableBytes) {
                                destination.deleteRecursively()
                                return failed(destination, "Not enough free space")
                            }
                            output.write(buffer, 0, read)
                            progress(written)
                        }
                    }
                }
            }
        }
        return extracted(destination)
    }

    fun extractNative(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (Long) -> Unit = {},
    ): InstallInspection {
        if (!archive.isFile) return failed(destination, "The archive is missing")
        if (!destination.mkdirs() && !destination.isDirectory) return failed(destination, "The destination cannot be created")
        val handle = try {
            Archive.readNew()
        } catch (error: LinkageError) {
            return failed(destination, "7z and rar extraction is not available on this device")
        }
        try {
            Archive.readSupportFilterAll(handle)
            Archive.readSupportFormatAll(handle)
            Archive.readOpenFileName(handle, archive.absolutePath.toByteArray(Charsets.UTF_8), 1024L * 1024L)
            var written = 0L
            while (true) {
                if (cancelled()) {
                    destination.deleteRecursively()
                    return failed(destination, "Extraction was cancelled")
                }
                val entry = try {
                    Archive.readNextHeader(handle)
                } catch (error: ArchiveException) {
                    if (error.code == Archive.ERRNO_EOF) break else throw error
                }
                if (entry == 0L) break
                val name = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8).orEmpty()
                val kind = ArchiveEntry.filetype(entry)
                if (kind == ArchiveEntry.AE_IFLNK) {
                    destination.deleteRecursively()
                    return failed(destination, "The archive contains an unsafe path")
                }
                val target = safeChild(destination, name) ?: run {
                    destination.deleteRecursively()
                    return failed(destination, "The archive contains an unsafe path")
                }
                if (kind == ArchiveEntry.AE_IFDIR) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                val buffer = ByteBuffer.allocateDirect(8192)
                FileOutputStream(target).use { output ->
                    while (true) {
                        buffer.clear()
                        try {
                            Archive.readData(handle, buffer)
                        } catch (error: ArchiveException) {
                            if (error.code == Archive.ERRNO_EOF) break else throw error
                        }
                        if (buffer.position() <= 0) break
                        written += buffer.position()
                        if (written > availableBytes) {
                            destination.deleteRecursively()
                            return failed(destination, "Not enough free space")
                        }
                        buffer.flip()
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        output.write(bytes)
                        progress(written)
                    }
                }
            }
        } catch (error: ArchiveException) {
            destination.deleteRecursively()
            return failed(destination, archiveFailure(error))
        } finally {
            runCatching { Archive.readClose(handle) }
            runCatching { Archive.readFree(handle) }
        }
        return extracted(destination)
    }

    /** A volume can unpack without an .exe. The merged tree is inspected later. */
    private fun extracted(destination: File): InstallInspection {
        val inspection = GameInstaller.inspect(destination)
        if (inspection.state == InstallState.FAILED && inspection.message == "No Windows executable was found") {
            return inspection.copy(state = InstallState.INSTALLING, message = "Extracted")
        }
        return inspection
    }

    fun safeChild(root: File, entryName: String): File? {
        val normalized = entryName.replace('\\', '/').trim()
        if (normalized.isEmpty() || normalized.startsWith("/") || normalized.contains(":")) return null
        val parts = normalized.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val target = parts.fold(root) { parent, part -> File(parent, part) }
        val rootPath = root.canonicalFile.path
        val targetPath = target.canonicalFile.path
        val inside = targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
        return if (inside) target else null
    }

    private fun archiveFailure(error: ArchiveException): String {
        val message = error.message.orEmpty()
        if (message.contains("encrypt", ignoreCase = true) || message.contains("password", ignoreCase = true)) {
            return "The archive is password protected"
        }
        return message.ifBlank { "The archive could not be read" }
    }

    private fun encryptedZip(archive: File): Boolean {
        archive.inputStream().use { input ->
            val header = ByteArray(30)
            if (input.read(header) < 30) return false
            val flags = (header[6].toInt() and 0xff) or ((header[7].toInt() and 0xff) shl 8)
            return flags and 1 != 0
        }
    }

    private const val MAX_EXPANSION = 100L
    private const val MAX_EXPANSION_FLOOR = 64L * 1024L * 1024L

    private fun failed(destination: File, message: String) = InstallInspection(
        state = InstallState.FAILED,
        folder = destination.absolutePath,
        executable = null,
        executables = emptyList(),
        message = message,
    )
}
