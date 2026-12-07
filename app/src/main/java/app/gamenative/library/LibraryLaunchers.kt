package app.gamenative.library

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import app.gamenative.MainActivity
import app.gamenative.R
import app.gamenative.catalogue.CatalogueRepository
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ExeIconExtractor
import app.gamenative.utils.IcoDecoder
import app.gamenative.utils.IntentLaunchManager
import app.gamenative.utils.createAdaptiveIconBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Pinned shortcuts for Cerberus library games. A Steam game uses the client
 * icon from steamcmd. Anything else, or a failed download, uses the icon
 * embedded in the recorded executable. A failed extraction still pins, using
 * the Cerberus icon.
 */
internal object LibraryLaunchers {
    suspend fun onBecameReady(context: Context, game: LibraryGame) {
        if (LauncherSuppressionStore.isSuppressed(context, game.id)) return
        if (isEnabled(context, game.id)) return
        if (!GameLauncherPolicy.shouldAutoPin(
                previousState = null,
                newState = game.installState,
                hasExecutable = !game.executable.isNullOrBlank(),
                suppressed = false,
                pinEnabled = false,
            )
        ) {
            return
        }
        publish(context, game, manual = false)
    }

    suspend fun create(context: Context, game: LibraryGame) {
        LauncherSuppressionStore.allow(context, game.id)
        publish(context, game, manual = true)
    }

    suspend fun remove(context: Context, libraryId: String) {
        LauncherSuppressionStore.suppress(context, libraryId)
        disable(context, libraryId, announce = true)
    }

    suspend fun disableQuietly(context: Context, libraryId: String) {
        disable(context, libraryId, announce = false)
    }

    suspend fun isEnabled(context: Context, libraryId: String): Boolean = withContext(Dispatchers.Main) {
        val id = GameLauncherPolicy.shortcutId(libraryId)
        pinned(context).any { it.id == id && it.isEnabled }
    }

    fun launchIntent(context: Context, libraryId: String): Intent =
        Intent(IntentLaunchManager.ACTION_LAUNCH_GAME).apply {
            setClass(context.applicationContext, MainActivity::class.java)
            putExtra(IntentLaunchManager.EXTRA_LIBRARY_ID, libraryId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    private suspend fun publish(context: Context, game: LibraryGame, manual: Boolean) {
        val shortcut = withContext(Dispatchers.IO) {
            runCatching { buildShortcut(context, game) }.getOrElse { error ->
                Timber.w(error, "Game launcher icon was not built for %s", game.id)
                null
            }
        }
        withContext(Dispatchers.Main) {
            if (shortcut == null) {
                if (manual) SnackbarManager.show(context.getString(R.string.cerberus_launcher_failed))
                return@withContext
            }
            val manager = manager(context)
            if (manager == null || !manager.isRequestPinShortcutSupported) {
                if (manual) SnackbarManager.show(context.getString(R.string.cerberus_launcher_unsupported))
                return@withContext
            }
            runCatching {
                val existing = manager.pinnedShortcuts.firstOrNull { it.id == shortcut.id }
                when (GameLauncherPolicy.pinAction(existing != null, existing?.isEnabled == true)) {
                    GameLauncherPolicy.PinAction.Request -> manager.requestPinShortcut(shortcut, null)
                    GameLauncherPolicy.PinAction.EnableAndUpdate -> {
                        manager.enableShortcuts(listOf(shortcut.id))
                        manager.updateShortcuts(listOf(shortcut))
                    }
                    GameLauncherPolicy.PinAction.Update -> manager.updateShortcuts(listOf(shortcut))
                }
            }.onFailure { error ->
                Timber.w(error, "Game launcher was not published for %s", game.id)
                if (manual) SnackbarManager.show(context.getString(R.string.cerberus_launcher_failed))
            }
        }
    }

    private suspend fun disable(context: Context, libraryId: String, announce: Boolean) {
        withContext(Dispatchers.Main) {
            val manager = manager(context) ?: return@withContext
            val id = GameLauncherPolicy.shortcutId(libraryId)
            val exists = manager.pinnedShortcuts.any { it.id == id }
            if (!exists) return@withContext
            manager.disableShortcuts(listOf(id), context.getString(R.string.cerberus_launcher_disabled_tap))
            if (announce) SnackbarManager.show(context.getString(R.string.cerberus_launcher_removed))
        }
    }

    private suspend fun buildShortcut(context: Context, game: LibraryGame): ShortcutInfo? {
        val appContext = context.applicationContext
        val steam = SteamClientIconLoader.load(appContext, game.catalogueIdentity, game.id)
        val steamBitmap = steam.bitmap
        val executableBitmap = if (steamBitmap == null) {
            executableIconFile(game.folder, game.executable)?.let { decodeLauncherBitmap(it) }
        } else {
            null
        }
        val bitmap = steamBitmap ?: executableBitmap
        val icon = if (bitmap != null &&
            GameLauncherPolicy.iconFor(steamBitmap != null, executableBitmap != null) != GameLauncherPolicy.Icon.App
        ) {
            Icon.createWithAdaptiveBitmap(createAdaptiveIconBitmap(appContext, bitmap))
        } else {
            Icon.createWithResource(appContext, R.mipmap.ic_launcher)
        }
        val official = steam.name?.takeIf { it.isNotBlank() } ?: catalogueName(appContext, game)
        val label = GameLauncherPolicy.shortcutLabel(game.title, official)
            .ifBlank { appContext.getString(R.string.cerberus_launcher_fallback_name) }
        return ShortcutInfo.Builder(appContext, GameLauncherPolicy.shortcutId(game.id))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setIntent(launchIntent(appContext, game.id))
            .build()
    }

    private suspend fun catalogueName(context: Context, game: LibraryGame): String? {
        val appId = GameLauncherPolicy.steamAppId(game.catalogueIdentity, game.id) ?: return null
        if (appId > Int.MAX_VALUE) return null
        return runCatching { CatalogueRepository.get(context).peek(appId.toInt())?.name }.getOrNull()
    }

    private fun manager(context: Context): ShortcutManager? =
        context.applicationContext.getSystemService(ShortcutManager::class.java)

    private fun pinned(context: Context) =
        manager(context)?.pinnedShortcuts.orEmpty()
}

internal fun executableIconFile(folder: String?, executable: String?): File? {
    if (folder.isNullOrBlank() || executable.isNullOrBlank()) return null
    val exe = File(folder, executable.replace('\\', File.separatorChar).replace('/', File.separatorChar))
    if (!exe.isFile) return null
    val out = File(exe.parentFile, exe.nameWithoutExtension + ".extracted.ico")
    if (out.isFile && out.lastModified() >= exe.lastModified()) return out
    return if (ExeIconExtractor.tryExtractMainIcon(exe, out)) out else null
}

internal fun decodeLauncherBitmap(file: File): Bitmap? = runCatching {
    val image = IcoDecoder.largestImage(file.readBytes()) ?: return null
    val encoded = if (image.isPng) image.bytes else IcoDecoder.bmpFile(image.bytes)
    BitmapFactory.decodeByteArray(encoded, 0, encoded.size)
}.getOrNull()
