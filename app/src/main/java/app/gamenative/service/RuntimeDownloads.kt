package app.gamenative.service

import android.content.Context
import app.gamenative.utils.Net
import app.gamenative.utils.asyncIsolated
import com.winlator.container.Container
import com.winlator.xenvironment.ImageFs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Protocol
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/**
 * Downloads Wine, Proton, imagefs and driver archives used to launch a local Windows game.
 * These files are runtime components, not store libraries.
 */
object RuntimeDownloads {
    private val http by lazy {
        Net.http.newBuilder()
            .readTimeout(5, TimeUnit.MINUTES)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    fun isImageFsInstalled(context: Context): Boolean =
        ImageFs.find(context).rootDir.exists()

    fun isImageFsInstallable(context: Context, variant: String): Boolean {
        val imageFs = ImageFs.find(context)
        return if (variant == Container.BIONIC) {
            File(imageFs.filesDir, "imagefs_bionic.txz").exists() ||
                context.assets.list("")?.contains("imagefs_bionic.txz") == true
        } else {
            File(imageFs.filesDir, "imagefs_gamenative.txz").exists() ||
                context.assets.list("")?.contains("imagefs_gamenative.txz") == true
        }
    }

    fun isFileInstallable(context: Context, filename: String): Boolean {
        val imageFs = ImageFs.find(context)
        return File(imageFs.filesDir, filename).exists()
    }

    suspend fun fetchFile(
        url: String,
        dest: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val tmp = File(dest.absolutePath + ".part")
        try {
            val req = Request.Builder().url(url).build()
            http.newCall(req).execute().use { rsp ->
                check(rsp.isSuccessful) { "HTTP ${rsp.code}" }
                val body = rsp.body ?: error("empty body")
                val total = body.contentLength()
                tmp.outputStream().use { out ->
                    body.byteStream().copyTo(out, 8 * 1024) { read ->
                        if (total > 0) onProgress(read.toFloat() / total)
                    }
                }
                if (total > 0 && tmp.length() != total) {
                    tmp.delete()
                    error("incomplete download")
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    suspend fun fetchFileWithFallback(
        fileName: String,
        dest: File,
        context: Context,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val primaryUrl = "https://downloads.gamenative.app/$fileName"
        val fallbackUrl = "https://pub-9fcd5294bd0d4b85a9d73615bf98f3b5.r2.dev/$fileName"
        try {
            fetchFile(primaryUrl, dest, onProgress)
        } catch (e: Exception) {
            Timber.w(e, "Primary download failed; retrying with fallback URL")
            try {
                fetchFile(fallbackUrl, dest, onProgress)
            } catch (e2: Exception) {
                dest.delete()
                throw IOException(
                    "Failed to download $fileName. Please check your network connection or try a VPN.",
                    e2,
                )
            }
        }
    }

    private inline fun InputStream.copyTo(
        out: OutputStream,
        bufferSize: Int = DEFAULT_BUFFER_SIZE,
        progress: (Long) -> Unit,
    ) {
        val buf = ByteArray(bufferSize)
        var bytesRead: Int
        var total = 0L
        while (read(buf).also { bytesRead = it } >= 0) {
            if (bytesRead == 0) continue
            out.write(buf, 0, bytesRead)
            total += bytesRead
            progress(total)
        }
    }

    fun downloadImageFs(
        onDownloadProgress: (Float) -> Unit,
        parentScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
        variant: String,
        context: Context,
    ) = parentScope.asyncIsolated {
        Timber.i("imagefs will be downloaded")
        if (variant == Container.BIONIC) {
            val dest = File(context.filesDir, "imagefs_bionic.txz")
            Timber.d("Downloading imagefs_bionic to $dest")
            fetchFileWithFallback("imagefs_bionic.txz", dest, context, onDownloadProgress)
        } else {
            val dest = File(context.filesDir, "imagefs_gamenative.txz")
            Timber.d("Downloading imagefs_gamenative to $dest")
            fetchFileWithFallback("imagefs_gamenative.txz", dest, context, onDownloadProgress)
        }
    }

    fun downloadImageFsPatches(
        onDownloadProgress: (Float) -> Unit,
        parentScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
        context: Context,
    ) = parentScope.asyncIsolated {
        val dest = File(context.filesDir, "imagefs_patches_gamenative.tzst")
        Timber.d("Downloading imagefs_patches_gamenative.tzst to $dest")
        fetchFileWithFallback("imagefs_patches_gamenative.tzst", dest, context, onDownloadProgress)
    }

    fun downloadFile(
        onDownloadProgress: (Float) -> Unit,
        parentScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
        context: Context,
        fileName: String,
    ) = parentScope.asyncIsolated {
        Timber.i("$fileName will be downloaded")
        val dest = File(context.filesDir, fileName)
        Timber.d("Downloading $fileName to $dest")
        fetchFileWithFallback(fileName, dest, context, onDownloadProgress)
    }
}
