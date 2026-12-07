package app.gamenative.update

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.gamenative.BuildConfig
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

internal class AppUpdatePrompt {
    var phase by mutableStateOf(Phase.Idle)
    var suppressUntilStop by mutableStateOf(false)
    var gameRunning by mutableStateOf(false)
    var release by mutableStateOf<AppRelease?>(null)
    var bytesRead by mutableStateOf(0L)
    var totalBytes by mutableStateOf(0L)
    var failure by mutableStateOf<DownloadFailure?>(null)
    var checkJob: Job? = null
    var downloadJob: Job? = null

    fun shouldCheck(): Boolean {
        if (gameRunning) return false
        if (suppressUntilStop) return false
        return phase == Phase.Idle
    }

    /** Rotação não conta como fechar o app. Sair para segundo plano libera a próxima consulta. */
    fun onStop(changingConfigurations: Boolean) {
        if (!changingConfigurations) suppressUntilStop = false
    }

    fun dismiss() {
        phase = Phase.Idle
        suppressUntilStop = true
        failure = null
    }

    enum class Phase {
        Idle,
        Checking,
        Offer,
        AwaitingPermission,
        Downloading,
        Failed,
    }
}

internal object AppUpdateSession {
    val prompt = AppUpdatePrompt()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

internal object AppUpdateChecks {
    fun onForeground() {
        val prompt = AppUpdateSession.prompt
        if (prompt.phase == AppUpdatePrompt.Phase.Checking && prompt.checkJob?.isActive != true) {
            prompt.phase = AppUpdatePrompt.Phase.Idle
        }
        if (!prompt.shouldCheck()) return
        prompt.phase = AppUpdatePrompt.Phase.Checking
        prompt.checkJob = AppUpdateSession.scope.launch {
            val release = AppUpdateClient.fetchLatest()
            if (prompt.phase != AppUpdatePrompt.Phase.Checking) return@launch
            val installed = BuildConfig.VERSION_NAME
            if (prompt.gameRunning || release == null || !AppUpdatePolicy.versionsDiffer(installed, release.tagName)) {
                if (release != null) {
                    Timber.i("Update check: installed=$installed remote=${release.tagName} equal")
                }
                prompt.release = null
                prompt.phase = AppUpdatePrompt.Phase.Idle
                return@launch
            }
            Timber.i("Update check: installed=$installed remote=${release.tagName} offer")
            prompt.release = release
            prompt.bytesRead = 0L
            prompt.totalBytes = release.sizeBytes
            prompt.failure = null
            prompt.phase = AppUpdatePrompt.Phase.Offer
        }
    }

    fun onUpdateAccepted(context: Context, requestPermission: () -> Unit) {
        val prompt = AppUpdateSession.prompt
        if (prompt.release == null) return
        if (AppUpdateInstaller.canRequestInstall(context)) {
            startDownload(context)
        } else {
            prompt.phase = AppUpdatePrompt.Phase.AwaitingPermission
            requestPermission()
        }
    }

    fun onPermissionResult(context: Context, granted: Boolean) {
        val prompt = AppUpdateSession.prompt
        if (prompt.phase != AppUpdatePrompt.Phase.AwaitingPermission) return
        if (granted && prompt.release != null) {
            startDownload(context)
        } else {
            prompt.phase = AppUpdatePrompt.Phase.Offer
        }
    }

    fun cancelDownload() {
        val prompt = AppUpdateSession.prompt
        val job = prompt.downloadJob
        prompt.dismiss()
        job?.cancel()
    }

    fun dismiss() {
        AppUpdateSession.prompt.dismiss()
    }

    fun startDownload(context: Context) {
        val prompt = AppUpdateSession.prompt
        val release = prompt.release ?: return
        val appContext = context.applicationContext
        prompt.failure = null
        prompt.bytesRead = 0L
        prompt.totalBytes = release.sizeBytes
        prompt.phase = AppUpdatePrompt.Phase.Downloading
        val dest = File(appContext.cacheDir, apkFileName(release))
        prompt.downloadJob = AppUpdateSession.scope.launch {
            val result = AppUpdateClient.download(release, dest) { read, total ->
                withContext(Dispatchers.Main.immediate) {
                    if (prompt.phase == AppUpdatePrompt.Phase.Downloading) {
                        prompt.bytesRead = read
                        prompt.totalBytes = total
                    }
                }
            }
            if (prompt.phase != AppUpdatePrompt.Phase.Downloading) return@launch
            when (result) {
                is DownloadResult.Success -> {
                    val launched = AppUpdateInstaller.install(appContext, result.file)
                    if (launched) {
                        prompt.suppressUntilStop = true
                        prompt.phase = AppUpdatePrompt.Phase.Idle
                    } else {
                        prompt.failure = DownloadFailure.Download
                        prompt.phase = AppUpdatePrompt.Phase.Failed
                    }
                }
                is DownloadResult.Failed -> {
                    prompt.failure = result.failure
                    prompt.phase = AppUpdatePrompt.Phase.Failed
                }
            }
        }
    }

    fun apkFileName(release: AppRelease): String {
        val safe = release.tagName.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
        val name = safe.ifEmpty { "latest" }
        return "cerberus-update-$name.apk"
    }
}
