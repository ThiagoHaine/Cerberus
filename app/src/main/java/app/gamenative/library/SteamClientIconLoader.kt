package app.gamenative.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.gamenative.download.SteamAppInfoParser
import app.gamenative.download.SteamAppInfoProvider
import app.gamenative.download.SteamClientIcon
import app.gamenative.utils.IcoDecoder
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

/**
 * Downloads the Steam client icon advertised by steamcmd and keeps the bytes
 * next to the app cache, keyed by app id and hash. A later recreate with the
 * same hash does not download again. If the feed is down, the last file for
 * that app is used.
 */
internal data class SteamShortcutArt(val bitmap: Bitmap?, val name: String?)

internal object SteamClientIconLoader {
    suspend fun load(context: Context, catalogueIdentity: String?, libraryId: String): SteamShortcutArt {
        val appId = GameLauncherPolicy.steamAppId(catalogueIdentity, libraryId) ?: return SteamShortcutArt(null, null)
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            runCatching { fetch(appContext, appId) }.getOrElse { error ->
                Timber.w(error, "Steam client icon was not loaded for %s", appId)
                SteamShortcutArt(cachedAny(appContext, appId), null)
            }
        }
    }

    private suspend fun fetch(context: Context, appId: Long): SteamShortcutArt {
        val body = runCatching { SteamAppInfoProvider.fetchDocument(appId) }.getOrNull()
        val name = body?.let { SteamAppInfoParser.parse(it, appId)?.name }
        val icon = body?.let { SteamAppInfoParser.clientIcon(it, appId) } ?: return SteamShortcutArt(cachedAny(context, appId), name)
        val file = File(directory(context), "${icon.appId}-${icon.hash}.${icon.extension}")
        if (!file.isFile || file.length() == 0L) {
            val bytes = download(icon) ?: return SteamShortcutArt(cachedAny(context, appId), name)
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
        val bitmap = decodeSteamIcon(file.readBytes(), icon.extension) ?: cachedAny(context, appId)
        return SteamShortcutArt(bitmap, name)
    }

    private fun download(icon: SteamClientIcon): ByteArray? {
        val request = Request.Builder()
            .url(icon.url)
            .header("User-Agent", "Cerberus/0.1.0")
            .build()
        http().newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
            return bytes
        }
    }

    private fun cachedAny(context: Context, appId: Long): Bitmap? {
        val file = directory(context).listFiles()
            ?.filter { it.isFile && it.name.startsWith("$appId-") && it.length() > 0L }
            ?.maxByOrNull { it.lastModified() }
            ?: return null
        return decodeSteamIcon(file.readBytes(), file.extension)
    }

    private fun directory(context: Context) = File(context.cacheDir, "launcher-icons")

    private fun http() = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
}

private const val MAX_BYTES = 2_000_000

internal fun decodeSteamIcon(bytes: ByteArray, extension: String): Bitmap? = runCatching {
    val encoded = if (extension.equals("ico", ignoreCase = true)) {
        val image = IcoDecoder.largestImage(bytes) ?: return null
        if (image.isPng) image.bytes else IcoDecoder.bmpFile(image.bytes)
    } else {
        bytes
    }
    BitmapFactory.decodeByteArray(encoded, 0, encoded.size)
}.getOrNull()
