package app.gamenative.install

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import uk.co.armedpineapple.innoextract.service.Configuration
import uk.co.armedpineapple.innoextract.service.ExtractCallback
import uk.co.armedpineapple.innoextract.service.ExtractService

/**
 * Unpacks an Inno Setup installer without starting it in Wine.
 * The extractor is innoextract by Daniel Scharrer, built for Android by Alan Woolley.
 */
object InnoSetupExtractor {
    private val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
    private const val SCAN_BYTES = 1024 * 1024
    private const val STAGING = ".cerberus-inno"

    fun isInno(file: File): Boolean {
        if (!file.isFile || file.length() < signature.size.toLong()) return false
        FileInputStream(file).use { input ->
            val buffer = ByteArray(SCAN_BYTES)
            val read = input.read(buffer)
            if (read < signature.size) return false
            return indexOf(buffer, read, signature) >= 0
        }
    }

    /**
     * @return null when the files were unpacked, or a short failure reason.
     */
    /**
     * Unpacks the base Inno installer in [folder] on the device.
     * FitGirl and FreeArc packs stay on their own unpackers. A plain GOG setup
     * returns the inspection after extract. Null means this folder is not that case.
     */
    suspend fun unpackInstaller(
        context: Context,
        folder: File,
        onProgress: (Int) -> Unit = {},
    ): InstallInspection? {
        if (!folder.isDirectory) return null
        if (FitGirlRepackDetector.matches(folder) || FreeArcRepackDetector.matches(folder)) return null
        val relative = PayloadLocator.primaryInstaller(GameInstaller.scanExecutables(folder)) ?: return null
        val installer = File(folder, relative.replace('/', File.separatorChar))
        if (!isInno(installer)) return null
        val failure = extract(context, installer, folder, onProgress)
        if (failure != null) {
            return GameInstaller.inspect(folder).copy(state = InstallState.FAILED, message = failure)
        }
        forgetInstallerMarker(folder)
        val inspected = GameInstaller.inspect(folder)
        val games = inspected.executables.filter { PayloadLocator.isGameExecutable(it) }
        return when {
            games.size == 1 -> GameInstaller.choose(folder, games.single(), source = "INNO", confirmed = true)
            games.isEmpty() -> inspected.copy(
                state = InstallState.FAILED,
                executable = null,
                message = "No Windows executable was found",
            )
            else -> inspected.copy(
                state = InstallState.PENDING,
                executable = null,
                message = "Choose the executable",
            )
        }
    }

    private fun forgetInstallerMarker(folder: File) {
        val marker = File(folder, GameInstaller.MARKER)
        if (!marker.isFile) return
        val executable = marker.readLines().firstOrNull { it.startsWith("executable=") }
            ?.substringAfter("executable=")
            ?.trim()
            .orEmpty()
        if (PayloadLocator.isInstaller(executable)) marker.delete()
    }

    suspend fun extract(
        context: Context,
        installer: File,
        destination: File,
        onProgress: (Int) -> Unit = {},
    ): String? {
        if (!isInno(installer)) return "Not an Inno Setup installer"
        if (!destination.mkdirs() && !destination.isDirectory) return "The destination cannot be created"
        val staging = File(destination, STAGING)
        staging.deleteRecursively()
        staging.mkdirs()
        val failure = runExtract(context.applicationContext, installer, staging, onProgress)
        if (failure != null) {
            staging.deleteRecursively()
            return failure
        }
        promote(staging, destination)
        val kept = GameInstaller.scanExecutables(destination).any { path ->
            PayloadLocator.isGameExecutable(path) && !path.contains("$STAGING/")
        }
        if (kept) staging.deleteRecursively()
        return null
    }

    private suspend fun runExtract(
        app: Context,
        installer: File,
        staging: File,
        onProgress: (Int) -> Unit,
    ): String? =
        suspendCancellableCoroutine { continuation ->
            var lastPercent = -1
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", installer)
            var boundOk = false
            var unbound = false
            var connection: ServiceConnection? = null
            fun finish(message: String?) {
                val linked = connection
                if (boundOk && !unbound && linked != null) {
                    unbound = true
                    runCatching { app.unbindService(linked) }
                }
                if (continuation.isActive) continuation.resume(message)
            }
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    val service = (binder as ExtractService.ServiceBinder).service
                    service.extract(
                        uri,
                        staging,
                        object : ExtractCallback {
                            override fun onProgress(value: Long, max: Long, file: String) {
                                if (max <= 0L) return
                                val percent = ((value * 100L) / max).toInt().coerceIn(0, 100)
                                if (percent == lastPercent) return
                                lastPercent = percent
                                onProgress(percent)
                            }

                            override fun onSuccess() {
                                Timber.tag("CerberusInstall").i("innoextract finished installer=%s", installer.name)
                                finish(null)
                            }

                            override fun onFailure(e: Exception) {
                                Timber.tag("CerberusInstall").e(e, "innoextract failed installer=%s", installer.name)
                                finish(e.message ?: "Inno Setup extraction failed")
                            }
                        },
                        Configuration(showOngoingNotification = false, showFinalNotification = false),
                    )
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    finish("Inno Setup extractor disconnected")
                }
            }
            boundOk = app.bindService(
                Intent(app, ExtractService::class.java),
                connection!!,
                Context.BIND_AUTO_CREATE,
            )
            if (!boundOk) finish("Inno Setup extractor is unavailable")
            continuation.invokeOnCancellation { finish("Installation was interrupted") }
        }

    private fun promote(staging: File, destination: File) {
        val appDir = File(staging, "app")
        val rootGames = staging.listFiles().orEmpty().any { child ->
            child.isFile && PayloadLocator.isGameExecutable(child.name)
        }
        // A GOG setup extracts the game next to a non-empty app/ directory.
        // Keeping only app/ deletes the game when the staging folder is removed.
        val source = if (!rootGames && appDir.isDirectory && appDir.list().orEmpty().isNotEmpty()) appDir else staging
        source.listFiles().orEmpty().forEach { child ->
            if (child.name == "tmp" || child.name.startsWith(".")) return@forEach
            val target = File(destination, child.name)
            if (target.absolutePath == child.absolutePath) return@forEach
            if (!child.renameTo(target)) {
                child.copyRecursively(target, overwrite = true)
                if (target.exists()) child.deleteRecursively()
            }
        }
    }

    private fun indexOf(data: ByteArray, length: Int, needle: ByteArray): Int {
        val last = length - needle.size
        for (start in 0..last) {
            var matches = true
            for (index in needle.indices) {
                if (data[start + index] != needle[index]) {
                    matches = false
                    break
                }
            }
            if (matches) return start
        }
        return -1
    }
}
