package app.gamenative.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.gamenative.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TorrentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var engine: TorrentEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        when (intent?.action) {
            ACTION_PAUSE -> intent.getLongExtra(EXTRA_ID, -1L).takeIf { it >= 0 }?.let { id ->
                scope.launch { engine?.pause(id) }
            }
            ACTION_CANCEL -> intent.getLongExtra(EXTRA_ID, -1L).takeIf { it >= 0 }?.let { id ->
                scope.launch { engine?.cancel(id, deleteFiles = true) }
            }
            else -> scope.launch {
                val current = engine ?: TorrentEngine.create(
                    applicationContext,
                    JlibtorrentSession(
                        onProgress = { hash, downloaded, total, down, up, peers ->
                            scope.launch {
                                engine?.onProgress(hash, downloaded, total, down, up, peers)
                                refreshNotification()
                            }
                        },
                        onDiskFull = { hash -> scope.launch { engine?.onDiskFull(hash) } },
                    ),
                ).also { engine = it }
                current.restore()
                refreshNotification()
            }
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Cerberus downloads", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = notification("Cerberus", getString(R.string.sources_title))
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun refreshNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification("Cerberus", "downloads"))
    }

    private fun notification(title: String, text: String): Notification {
        val pause = PendingIntent.getService(
            this,
            1,
            Intent(this, TorrentService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(
            this,
            2,
            Intent(this, TorrentService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .addAction(0, "Pause", pause)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    companion object {
        const val CHANNEL = "cerberus-downloads"
        const val NOTIFICATION_ID = 41
        const val ACTION_PAUSE = "app.cerberus.torrent.PAUSE"
        const val ACTION_CANCEL = "app.cerberus.torrent.CANCEL"
        const val EXTRA_ID = "id"

        fun start(context: Context) {
            val intent = Intent(context, TorrentService::class.java)
            context.startForegroundService(intent)
        }
    }
}
