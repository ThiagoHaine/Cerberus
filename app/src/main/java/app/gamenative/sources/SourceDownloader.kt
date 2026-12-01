package app.gamenative.sources

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

internal class SourceFetchObserver {
    var onDownload: (read: Long, total: Long?) -> Unit = { _, _ -> }
}

/**
 * Baixa o documento para um arquivo temporário. Redirecionamentos são seguidos
 * à mão para que cada destino passe de novo pela política de endereço.
 * O arquivo só permanece quando o download termina; falha ou cancelamento apaga.
 */
internal object SourceDownloader {
    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun download(
        url: String,
        cacheDir: File,
        limits: SourceLimits = SourceLimits(),
        observer: SourceFetchObserver = SourceFetchObserver(),
        client: OkHttpClient = defaultClient(),
        policy: (String) -> Unit = { SourceUrlPolicy.check(it) },
    ): File = withContext(Dispatchers.IO) {
        cacheDir.mkdirs()
        val dest = File.createTempFile("cerberus-source-", ".json", cacheDir)
        try {
            val http = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
            var current = url.trim()
            var hops = 0
            while (true) {
                ensureActive()
                policy(current)
                val request = Request.Builder()
                    .url(current)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                val call = http.newCall(request)
                coroutineContext[Job]?.invokeOnCompletion { error ->
                    if (error is CancellationException) call.cancel()
                }
                var redirected: String? = null
                call.execute().use { response ->
                    if (response.code in 300..399) {
                        val location = response.header("Location")
                            ?: throw IOException("HTTP ${response.code} without Location")
                        val next = response.request.url.resolve(location)
                            ?: throw IOException("Redirect target is invalid")
                        hops++
                        if (hops > limits.maxRedirects) throw IOException("Too many redirects")
                        redirected = next.toString()
                        return@use
                    }
                    if (response.code == 403) throw SourceException.Forbidden(current)
                    if (response.code !in 200..299) throw IOException("HTTP ${response.code}")
                    val contentType = response.body?.contentType()?.let { type ->
                        "${type.type}/${type.subtype}".lowercase()
                    }.orEmpty()
                    if (contentType.isNotEmpty() && !allowedContent(contentType)) {
                        throw SourceException.InvalidSchema("Source document is not JSON")
                    }
                    val body = response.body ?: throw IOException("Empty source document")
                    val total = body.contentLength().takeIf { it >= 0 }
                    observer.onDownload(0L, total)
                    body.byteStream().use { input ->
                        FileOutputStream(dest).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                read += count
                                if (read > limits.maxDocumentBytes) throw BoundedStreamException(read)
                                output.write(buffer, 0, count)
                                observer.onDownload(read, total)
                            }
                        }
                    }
                }
                val next = redirected
                if (next == null) return@withContext dest
                current = next
            }
            @Suppress("UNREACHABLE_CODE")
            dest
        } catch (throwable: Throwable) {
            dest.delete()
            throw throwable
        }
    }

    private fun allowedContent(contentType: String): Boolean {
        if (contentType.startsWith("image/") ||
            contentType.startsWith("video/") ||
            contentType.startsWith("audio/")
        ) {
            return false
        }
        return when (contentType) {
            "application/json",
            "text/json",
            "text/plain",
            "text/javascript",
            "application/javascript",
            "application/octet-stream",
            "binary/octet-stream",
            -> true
            else -> contentType.endsWith("+json")
        }
    }
}
