package app.gamenative.install

import com.github.junrar.Archive as RarArchive
import com.github.junrar.UnrarCallback
import com.github.junrar.exception.RarException
import com.github.junrar.volume.Volume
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
        password: String? = null,
        fraction: (Float) -> Unit = {},
    ): InstallInspection {
        val name = archive.name.lowercase()
        val supplied = password?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            name.endsWith(".rar") && supplied != null ->
                extractRar(archive, destination, availableBytes, cancelled, progress, supplied, fraction)
            name.endsWith(".zip") && supplied == null ->
                extractZip(archive, destination, availableBytes, cancelled, progress, fraction)
            else -> extractNative(archive, destination, availableBytes, cancelled, progress, supplied, fraction)
        }
    }

    fun extractZip(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (Long) -> Unit = {},
        fraction: (Float) -> Unit = {},
    ): InstallInspection {
        if (!archive.isFile) {
            return failed(destination, "The archive is missing")
        }
        if (!destination.mkdirs() && !destination.isDirectory) {
            return failed(destination, "The destination cannot be created")
        }
        if (encryptedZip(archive)) {
            destination.deleteRecursively()
            return failed(destination, DownloadInstallBridge.PASSWORD_REQUIRED)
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
                            if (declared > 0L) fraction(byteFraction(written, declared))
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
        password: String? = null,
        fraction: (Float) -> Unit = {},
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
            if (!password.isNullOrEmpty()) {
                Archive.readAddPassphrase(handle, password.toByteArray(Charsets.UTF_8))
            }
            Archive.readOpenFileName(handle, archive.absolutePath.toByteArray(Charsets.UTF_8), 1024L * 1024L)
            // Bytes read from the archive, including sibling volumes. Output size is larger
            // than the compressed file, so written/length reaches the ceiling at the start.
            val span = archiveByteSpan(archive)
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
                        val consumed = runCatching { Archive.filterBytes(handle, -1) }.getOrDefault(0L)
                        if (consumed > 0L) fraction(byteFraction(consumed, span))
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

    /**
     * RAR5 com senha. O libarchive desta versão responde "Encryption is not supported"
     * e não chega a testar a senha. junrar é o UnRAR de Alexander Roshal: só extrai.
     */
    fun extractRar(
        archive: File,
        destination: File,
        availableBytes: Long,
        cancelled: () -> Boolean = { false },
        progress: (Long) -> Unit = {},
        password: String,
        fraction: (Float) -> Unit = {},
    ): InstallInspection {
        if (!archive.isFile) return failed(destination, "The archive is missing")
        if (!destination.mkdirs() && !destination.isDirectory) {
            return failed(destination, "The destination cannot be created")
        }
        var volumeFraction = 0f
        val callback = object : UnrarCallback {
            override fun isNextVolumeReady(nextVolume: Volume): Boolean = !cancelled()
            override fun volumeProgressChanged(current: Long, total: Long) {
                val span = if (total > 0L) total else archiveByteSpan(archive)
                volumeFraction = byteFraction(current, span)
                fraction(volumeFraction)
            }
        }
        try {
            RarArchive(archive, callback, password).use { rar ->
                val headers = rar.fileHeaders
                val totalUnpack = headers
                    .filter { !it.isDirectory }
                    .sumOf { it.fullUnpackSize.coerceAtLeast(0L) }
                    .coerceAtLeast(1L)
                var written = 0L
                for (header in headers) {
                    if (cancelled()) {
                        destination.deleteRecursively()
                        return failed(destination, "Extraction was cancelled")
                    }
                    val name = header.fileName
                    if (header.isDirectory) {
                        safeChild(destination, name)?.mkdirs()
                        continue
                    }
                    val target = safeChild(destination, name) ?: run {
                        destination.deleteRecursively()
                        return failed(destination, "The archive contains an unsafe path")
                    }
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        rar.extractFile(header, output)
                    }
                    written += target.length()
                    if (written > availableBytes) {
                        destination.deleteRecursively()
                        return failed(destination, "Not enough free space")
                    }
                    progress(written)
                    val unpackFraction = byteFraction(written, totalUnpack)
                    fraction(maxOf(volumeFraction, unpackFraction))
                }
            }
        } catch (error: RarException) {
            destination.deleteRecursively()
            return failed(destination, rarFailure(error))
        } catch (error: Exception) {
            destination.deleteRecursively()
            return failed(destination, rarFailure(error))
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

    /** Share of [total] already done. Zero when the total is unknown, never a ceiling short of the end. */
    fun byteFraction(done: Long, total: Long): Float {
        if (done <= 0L || total <= 0L) return 0f
        return (done.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Compressed bytes libarchive will read. Split archives keep the rest of the
     * set beside the first volume; the first file alone would finish the bar early.
     */
    fun archiveByteSpan(archive: File): Long {
        val sum = archivePeers(archive).sumOf { file -> if (file.isFile) file.length() else 0L }
        return sum.coerceAtLeast(archive.length()).coerceAtLeast(1L)
    }

    fun archivePeers(archive: File): List<File> {
        val folder = archive.parentFile ?: return listOf(archive)
        val name = archive.name
        val partRar = Regex("""(?i)^(.+)\.part\d+\.rar$""").matchEntire(name)
        if (partRar != null) {
            val stem = Regex.escape(partRar.groupValues[1])
            return peers(folder, archive, Regex("(?i)^$stem\\.part\\d+\\.rar$"))
        }
        val split7z = Regex("""(?i)^(.+\.7z)\.\d{3}$""").matchEntire(name)
        if (split7z != null) {
            val stem = Regex.escape(split7z.groupValues[1])
            return peers(folder, archive, Regex("(?i)^$stem\\.\\d{3}$"))
        }
        val rar = Regex("""(?i)^(.+)\.(?:rar|r\d{2})$""").matchEntire(name)
        if (rar != null) {
            val stem = Regex.escape(rar.groupValues[1])
            return peers(folder, archive, Regex("(?i)^$stem\\.(?:rar|r\\d{2})$"))
        }
        val zip = Regex("""(?i)^(.+)\.(?:zip|z\d{2})$""").matchEntire(name)
        if (zip != null) {
            val stem = Regex.escape(zip.groupValues[1])
            return peers(folder, archive, Regex("(?i)^$stem\\.(?:zip|z\\d{2})$"))
        }
        return listOf(archive)
    }

    private fun peers(folder: File, archive: File, pattern: Regex): List<File> {
        val found = folder.listFiles()
            ?.filter { it.isFile && pattern.matches(it.name) }
            .orEmpty()
            .sortedBy { it.name.lowercase() }
        return found.ifEmpty { listOf(archive) }
    }

    fun safeChild(root: File, entryName: String): File? {
        val normalized = entryName.replace('\\', '/').trim()
        if (normalized.isEmpty() || normalized.startsWith("/") || normalized.contains(":")) return null
        // Directory entries are stored as "folder/". An empty segment there is the
        // trailing slash, not a traversal. ".." and "." stay rejected.
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == "." || it == ".." }) return null
        val target = parts.fold(root) { parent, part -> File(parent, part) }
        val rootPath = root.canonicalFile.path
        val targetPath = target.canonicalFile.path
        val inside = targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
        return if (inside) target else null
    }

    private fun rarFailure(error: Exception): String {
        val message = generateSequence<Throwable>(error) { it.cause }
            .mapNotNull { it.message ?: it.javaClass.simpleName }
            .joinToString(" ")
        val kind = error.javaClass.simpleName
        if (
            kind.contains("Crc", ignoreCase = true) ||
            message.contains("crc", ignoreCase = true) ||
            message.contains("password", ignoreCase = true) ||
            message.contains("encrypt", ignoreCase = true)
        ) {
            return DownloadInstallBridge.PASSWORD_REQUIRED
        }
        return message.ifBlank { "The archive could not be read" }
    }

    private fun archiveFailure(error: ArchiveException): String {
        val message = error.message.orEmpty()
        if (
            message.contains("encrypt", ignoreCase = true) ||
            message.contains("password", ignoreCase = true) ||
            message.contains("passphrase", ignoreCase = true)
        ) {
            return DownloadInstallBridge.PASSWORD_REQUIRED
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
