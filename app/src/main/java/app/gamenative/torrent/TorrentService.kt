package app.gamenative.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import timber.log.Timber
import androidx.core.app.NotificationCompat
import app.gamenative.MainActivity
import app.gamenative.R
import app.gamenative.ui.screen.cerberus.CerberusNavigation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TorrentService : Service() {
    private var jobId: Long = -1L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var engine: TorrentEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        jobId = intent?.getLongExtra(EXTRA_ID, jobId) ?: jobId
        startAsForeground()
        scope.launch {
            val current = ensureEngine()
            when (intent?.action) {
                ACTION_PAUSE -> intent.getLongExtra(EXTRA_ID, jobId).takeIf { it >= 0 }?.let { current.pause(it) }
                ACTION_RESUME -> intent.getLongExtra(EXTRA_ID, jobId).takeIf { it >= 0 }?.let { current.resume(it) }
                ACTION_CANCEL -> intent.getLongExtra(EXTRA_ID, jobId).takeIf { it >= 0 }?.let { current.cancel(it, deleteFiles = false) }
                ACTION_DISMISS -> {
                    val deleteFiles = intent.getBooleanExtra(EXTRA_DELETE_FILES, false)
                    val ids = intent.getLongArrayExtra(EXTRA_IDS) ?: longArrayOf()
                    for (id in ids) current.dismiss(id, deleteFiles)
                }
                ACTION_RELEASE -> intent.getLongExtra(EXTRA_ID, jobId).takeIf { it >= 0 }?.let { current.stopSeeding(it) }
                ACTION_IGNORE -> {
                    val id = intent.getLongExtra(EXTRA_ID, jobId)
                    val fileIndex = intent.getIntExtra(EXTRA_INDEX, -1)
                    val fileCount = intent.getIntExtra(EXTRA_COUNT, -1)
                    if (id >= 0 && fileIndex >= 0 && fileCount > 0) current.ignoreFile(id, fileIndex, fileCount)
                }
                ACTION_ENQUEUE -> {
                    val uri = intent.getStringExtra(EXTRA_URI) ?: return@launch
                    val ignored = intent.getStringExtra(EXTRA_IGNORED).orEmpty()
                        .split(',')
                        .mapNotNull { it.toIntOrNull() }
                        .toSet()
                    val job = current.enqueue(
                        uri = uri,
                        name = intent.getStringExtra(EXTRA_NAME) ?: uri,
                        catalogueIdentity = intent.getStringExtra(EXTRA_IDENTITY),
                        ignored = ignored,
                    )
                    jobId = job.id
                }
                ACTION_PREVIEW -> {
                    val uri = intent.getStringExtra(EXTRA_URI) ?: return@launch
                    app.gamenative.download.DownloadMetadataBus.publish(current.preview(uri))
                }
            }
            refreshNotification(force = true)
        }
        return START_STICKY
    }

    private var restored = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android kills the whole process, including a running game, if dataSync does not stop.
        Timber.tag("CerberusTorrent").w("foreground dataSync timeout startId=%s type=%s", startId, fgsType)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    @Deprecated("Use onTimeout(startId, fgsType)")
    override fun onTimeout(startId: Int) {
        onTimeout(startId, 0)
    }

    override fun onDestroy() {
        networkCallback?.let { callback ->
            runCatching {
                getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(callback)
            }
        }
        networkCallback = null
        super.onDestroy()
    }

    private suspend fun ensureEngine(): TorrentEngine {
        engine?.let { return it }
        val created = TorrentEngine.create(
            applicationContext,
            JlibtorrentSession(
                onProgress = { hash, downloaded, total, down, up, peers ->
                    scope.launch {
                        engine?.onProgress(hash, downloaded, total, down, up, peers)
                        refreshNotification(force = false)
                    }
                },
                onDiskFull = { hash -> scope.launch { engine?.onDiskFull(hash) } },
            ),
        )
        engine = created
        if (!restored) {
            restored = true
            created.restore()
            watchNetwork(created)
        }
        return created
    }

    private fun watchNetwork(engine: TorrentEngine) {
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch { runCatching { engine.onNetworkRestored() } }
            }
        }
        runCatching {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Cerberus downloads", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = notification(emptyList())
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private var lastNotificationAt = 0L

    private suspend fun refreshNotification(force: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastNotificationAt < 1_000L) return
        lastNotificationAt = now
        val jobs = engine?.jobs().orEmpty()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(jobs))
    }

    private fun notification(jobs: List<TorrentJob>): Notification {
        val active = jobs.filter {
            it.state == TorrentState.DOWNLOADING ||
                it.state == TorrentState.QUEUED ||
                it.state == TorrentState.PAUSED
        }
        val inbox = NotificationCompat.InboxStyle()
        val lines = active.map { job ->
            val percent = if (job.totalBytes > 0L) {
                ((job.downloadedBytes * 100L) / job.totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
            "${job.name} · $percent%"
        }
        lines.take(5).forEach { inbox.addLine(it) }
        val summary = lines.firstOrNull() ?: getString(R.string.cerberus_downloads)
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java)
                .setAction(CerberusNavigation.ACTION_OPEN_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.cerberus_downloads))
            .setContentText(summary)
            .setStyle(inbox)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val CHANNEL = "cerberus-downloads"
        const val NOTIFICATION_ID = 41
        const val ACTION_PAUSE = "app.cerberus.torrent.PAUSE"
        const val ACTION_RESUME = "app.cerberus.torrent.RESUME"
        const val ACTION_CANCEL = "app.cerberus.torrent.CANCEL"
        const val ACTION_DISMISS = "app.cerberus.torrent.DISMISS"
        const val EXTRA_DELETE_FILES = "delete_files"
        const val EXTRA_IDS = "ids"
        const val ACTION_RELEASE = "app.cerberus.torrent.RELEASE"
        const val ACTION_ENQUEUE = "app.cerberus.torrent.ENQUEUE"
        const val ACTION_PREVIEW = "app.cerberus.torrent.PREVIEW"
        const val ACTION_IGNORE = "app.cerberus.torrent.IGNORE"
        const val EXTRA_ID = "id"
        const val EXTRA_INDEX = "index"
        const val EXTRA_COUNT = "count"
        const val EXTRA_URI = "uri"
        const val EXTRA_NAME = "name"
        const val EXTRA_IDENTITY = "identity"
        const val EXTRA_IGNORED = "ignored"

        fun start(context: Context, jobId: Long = -1L) {
            val intent = Intent(context, TorrentService::class.java).putExtra(EXTRA_ID, jobId)
            context.startForegroundService(intent)
        }

        fun enqueue(
            context: Context,
            uri: String,
            name: String,
            catalogueIdentity: String?,
            ignored: Set<Int> = emptySet(),
        ) {
            val intent = Intent(context, TorrentService::class.java)
                .setAction(ACTION_ENQUEUE)
                .putExtra(EXTRA_URI, uri)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_IDENTITY, catalogueIdentity)
                .putExtra(EXTRA_IGNORED, ignored.sorted().joinToString(","))
            context.startForegroundService(intent)
        }

        fun preview(context: Context, uri: String) {
            val intent = Intent(context, TorrentService::class.java)
                .setAction(ACTION_PREVIEW)
                .putExtra(EXTRA_URI, uri)
            context.startForegroundService(intent)
        }

        fun dismiss(context: Context, ids: LongArray, deleteFiles: Boolean) {
            if (ids.isEmpty()) return
            val intent = Intent(context, TorrentService::class.java)
                .setAction(ACTION_DISMISS)
                .putExtra(EXTRA_IDS, ids)
                .putExtra(EXTRA_DELETE_FILES, deleteFiles)
            context.startForegroundService(intent)
        }

        fun command(context: Context, action: String, jobId: Long) {
            val intent = Intent(context, TorrentService::class.java).setAction(action).putExtra(EXTRA_ID, jobId)
            context.startForegroundService(intent)
        }

        fun ignore(context: Context, jobId: Long, fileIndex: Int, fileCount: Int) {
            val intent = Intent(context, TorrentService::class.java)
                .setAction(ACTION_IGNORE)
                .putExtra(EXTRA_ID, jobId)
                .putExtra(EXTRA_INDEX, fileIndex)
                .putExtra(EXTRA_COUNT, fileCount)
            context.startForegroundService(intent)
        }
    }
}
