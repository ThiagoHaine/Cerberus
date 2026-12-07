package app.gamenative.update

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

sealed class DownloadResult {
    data class Success(val file: File) : DownloadResult()
    data class Failed(val failure: DownloadFailure) : DownloadResult()
}

enum class DownloadFailure {
    Download,
    Hash,
}

object AppUpdateClient {
    private const val MAX_REDIRECTS = 5
    private const val BUFFER_BYTES = 64 * 1024
    private const val REPORT_EVERY_BYTES = 256 * 1024

    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun fetchLatest(
        client: OkHttpClient = defaultClient(),
        url: String = AppUpdatePolicy.LATEST_URL,
    ): AppRelease? = withContext(Dispatchers.IO) {
        try {
            val body = getReleaseJson(client, url) ?: return@withContext null
            AppUpdatePolicy.parseRelease(body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.w(error, "Update check failed")
            null
        }
    }

    suspend fun download(
        release: AppRelease,
        dest: File,
        client: OkHttpClient = defaultClient(),
        allowInitial: (String) -> Boolean = AppUpdatePolicy::isAllowedDownloadUrl,
        allowRedirect: (String) -> Boolean = AppUpdatePolicy::isAllowedRedirect,
        onProgress: suspend (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): DownloadResult = withContext(Dispatchers.IO) {
        val partial = File(dest.absolutePath + ".partial")
        val http = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        try {
            if (!allowInitial(release.downloadUrl)) {
                Timber.i("Update download refused: ${release.downloadUrl}")
                partial.delete()
                dest.delete()
                return@withContext DownloadResult.Failed(DownloadFailure.Download)
            }
            partial.parentFile?.mkdirs()
            if (partial.exists()) partial.delete()
            var current = release.downloadUrl
            var redirects = 0
            while (true) {
                ensureActive()
                if (current != release.downloadUrl && !allowRedirect(current)) {
                    Timber.i("Update redirect refused: $current")
                    partial.delete()
                    dest.delete()
                    return@withContext DownloadResult.Failed(DownloadFailure.Download)
                }
                val request = Request.Builder()
                    .url(current)
                    .header("User-Agent", AppUpdatePolicy.USER_AGENT)
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                    .build()
                val call = http.newCall(request)
                coroutineContext[Job]?.invokeOnCompletion { error ->
                    if (error is CancellationException) call.cancel()
                }
                var redirected: String? = null
                var finished: DownloadResult? = null
                call.execute().use { response ->
                    if (response.code in 300..399) {
                        val location = response.header("Location")
                        val next = location?.let { response.request.url.resolve(it)?.toString() }
                        if (next == null) {
                            finished = DownloadResult.Failed(DownloadFailure.Download)
                            return@use
                        }
                        redirects++
                        if (redirects > MAX_REDIRECTS) {
                            finished = DownloadResult.Failed(DownloadFailure.Download)
                            return@use
                        }
                        redirected = next
                        return@use
                    }
                    if (response.code !in 200..299) {
                        Timber.w("Update download HTTP ${response.code}")
                        finished = DownloadResult.Failed(DownloadFailure.Download)
                        return@use
                    }
                    val subtype = response.body?.contentType()?.subtype?.lowercase(Locale.US).orEmpty()
                    if (subtype == "html" || subtype == "json") {
                        finished = DownloadResult.Failed(DownloadFailure.Download)
                        return@use
                    }
                    val body = response.body
                    if (body == null) {
                        finished = DownloadResult.Failed(DownloadFailure.Download)
                        return@use
                    }
                    val announced = body.contentLength().takeIf { it >= 0 } ?: release.sizeBytes.takeIf { it > 0 }
                    onProgress(0L, announced ?: 0L)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var read = 0L
                    var reported = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(partial).use { output ->
                            val buffer = ByteArray(BUFFER_BYTES)
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                read += count
                                if (read - reported >= REPORT_EVERY_BYTES) {
                                    reported = read
                                    onProgress(read, announced ?: 0L)
                                }
                            }
                        }
                    }
                    onProgress(read, announced ?: read)
                    if (read <= 0L) {
                        finished = DownloadResult.Failed(DownloadFailure.Download)
                        return@use
                    }
                    if (announced != null && announced > 0L && read != announced) {
                        Timber.w("Update download size $read does not match $announced")
                        finished = DownloadResult.Failed(DownloadFailure.Download)
                        return@use
                    }
                    val actual = digest.digest().toSha256Hex()
                    val expected = release.sha256
                    if (expected != null && actual != expected) {
                        Timber.w("Update download hash mismatch")
                        finished = DownloadResult.Failed(DownloadFailure.Hash)
                        return@use
                    }
                    if (dest.exists()) dest.delete()
                    if (!partial.renameTo(dest)) {
                        partial.copyTo(dest, overwrite = true)
                        partial.delete()
                    }
                    finished = DownloadResult.Success(dest)
                }
                val failure = finished
                if (failure != null) {
                    if (failure is DownloadResult.Failed) {
                        partial.delete()
                        dest.delete()
                    }
                    return@withContext failure
                }
                current = redirected ?: return@withContext DownloadResult.Failed(DownloadFailure.Download)
            }
            @Suppress("UNREACHABLE_CODE")
            DownloadResult.Failed(DownloadFailure.Download)
        } catch (cancelled: CancellationException) {
            partial.delete()
            dest.delete()
            throw cancelled
        } catch (error: Exception) {
            Timber.w(error, "Update download failed")
            partial.delete()
            dest.delete()
            DownloadResult.Failed(DownloadFailure.Download)
        }
    }

    private fun getReleaseJson(client: OkHttpClient, url: String): String? {
        val http = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        var current = url
        var redirects = 0
        while (true) {
            val request = Request.Builder()
                .url(current)
                .header("User-Agent", AppUpdatePolicy.USER_AGENT)
                .header("Accept", AppUpdatePolicy.GITHUB_ACCEPT)
                .build()
            http.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    val location = response.header("Location") ?: return null
                    val nextUrl = response.request.url.resolve(location) ?: return null
                    if (!AppUpdatePolicy.API_HOST.equals(nextUrl.host, ignoreCase = true)) return null
                    val next = nextUrl.toString()
                    redirects++
                    if (redirects > MAX_REDIRECTS) return null
                    current = next
                    return@use
                }
                if (response.code !in 200..299) {
                    Timber.w("Update check HTTP ${response.code}")
                    return null
                }
                return response.body?.string()
            }
        }
    }
}

internal fun ByteArray.toSha256Hex(): String = joinToString(separator = "") { byte ->
    String.format(Locale.US, "%02x", byte)
}
