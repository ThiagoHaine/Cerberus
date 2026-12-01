package app.gamenative.install

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import timber.log.Timber

/**
 * Ships [pisek/fitgirl-extractor](https://github.com/pisek/fitgirl-extractor) v0.2.1 (GPL-3.0).
 * The PE is copied from APK assets into app storage and verified by SHA-256 before use.
 */
object FitGirlExtractorTool {
    const val VERSION = "0.2.1"
    const val EXE_NAME = "fitgirl-extractor.exe"
    const val ASSET_PATH = "tools/$EXE_NAME"
    const val SHA256 = "d4dbe676ee1b9eb23b9dc416ec69654da717c59aa89cb125557b11af59d98054"
    private const val TOOLS_DIR = "tools"

    fun cachedFile(context: Context): File = File(File(context.filesDir, TOOLS_DIR), EXE_NAME)

    /**
     * @return the verified exe in app storage, or null when the asset is missing or corrupt.
     */
    fun ensure(context: Context): File? {
        val target = cachedFile(context)
        if (target.isFile && target.length() > 0L && sha256(target).equals(SHA256, ignoreCase = true)) {
            return target
        }
        target.parentFile?.mkdirs()
        return try {
            context.assets.open(ASSET_PATH).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            val digest = sha256(target)
            if (!digest.equals(SHA256, ignoreCase = true)) {
                Timber.tag("CerberusInstall").e(
                    "fitgirl-extractor sha mismatch expected=%s got=%s",
                    SHA256,
                    digest,
                )
                target.delete()
                null
            } else {
                Timber.tag("CerberusInstall").i(
                    "fitgirl-extractor ready version=%s bytes=%d",
                    VERSION,
                    target.length(),
                )
                target
            }
        } catch (error: Exception) {
            Timber.tag("CerberusInstall").e(error, "fitgirl-extractor asset missing")
            target.delete()
            null
        }
    }

    fun placeInFolder(context: Context, folder: File): File? {
        val source = ensure(context) ?: return null
        val dest = File(folder, EXE_NAME)
        if (dest.isFile && dest.length() == source.length() && sha256(dest).equals(SHA256, ignoreCase = true)) {
            return dest
        }
        source.copyTo(dest, overwrite = true)
        return dest.takeIf { it.isFile }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
