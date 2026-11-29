package app.gamenative.torrent

import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionParams
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.alerts.AddTorrentAlert
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.FileErrorAlert
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert
import app.gamenative.download.DownloadProtocol
import com.frostwire.jlibtorrent.alerts.StateUpdateAlert
import java.io.File

/**
 * Real libtorrent session. Pause clears auto-managed before pausing the handle.
 * Disk I/O is the pread backend. Resume bytes come from save_resume_data alerts.
 */
class JlibtorrentSession(
    private val onProgress: (infoHash: String, downloaded: Long, total: Long, down: Int, up: Int, peers: Int) -> Unit = { _, _, _, _, _, _ -> },
    private val onDiskFull: (infoHash: String) -> Unit = {},
) : TorrentSession {
    private val manager = SessionManager()

    override fun start() {
        if (manager.isRunning) return
        val params = SessionParams()
        params.setPreadDiskIO()
        manager.start(params)
        manager.addListener(object : AlertListener {
            override fun types(): IntArray? = null
            override fun alert(alert: Alert<*>) {
                when (alert) {
                    is StateUpdateAlert -> alert.status().forEach { status ->
                        val hash = status.infoHash().toHex()
                        onProgress(
                            hash,
                            (status.totalDone()).toLong(),
                            status.totalWanted().toLong(),
                            status.downloadRate(),
                            status.uploadRate(),
                            status.numPeers(),
                        )
                    }
                    is SaveResumeDataAlert -> {
                        val bytes = com.frostwire.jlibtorrent.AddTorrentParams.writeResumeData(alert.params()).bencode()
                        File(alert.handle().savePath(), "resume.data").writeBytes(bytes)
                    }
                    is FileErrorAlert -> {
                        val text = alert.error().message().lowercase()
                        if (text.contains("space") || text.contains("enospc") || text.contains("disk")) {
                            onDiskFull(alert.handle().infoHash().toHex())
                        }
                    }
                    is AddTorrentAlert -> alert.handle().saveResumeData()
                }
            }
        })
    }

    override fun add(job: TorrentJob) {
        if (!manager.isRunning) throw TorrentException.SessionDead()
        val save = File(job.saveDir)
        save.mkdirs()
        val resume = File(job.resumePath).takeIf { it.exists() && it.length() > 0 }
        if (TorrentUri.isTorrentFile(job.uri)) {
            val info = TorrentInfo(File(job.uri))
            manager.download(info, save, resume, priorities(job, info.numFiles()), null, com.frostwire.jlibtorrent.swig.torrent_flags_t())
        } else {
            manager.download(job.uri, save, com.frostwire.jlibtorrent.swig.torrent_flags_t())
        }
    }

    override fun pause(infoHash: String) {
        val handle = manager.find(Sha1Hash(infoHash)) ?: return
        handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
        handle.pause()
        handle.saveResumeData()
    }

    override fun resume(infoHash: String) {
        val handle = manager.find(Sha1Hash(infoHash)) ?: return
        handle.resume()
    }

    override fun cancel(infoHash: String, deleteFiles: Boolean) {
        val handle = manager.find(Sha1Hash(infoHash)) ?: return
        if (deleteFiles) manager.remove(handle, SessionHandle.DELETE_FILES) else manager.remove(handle)
    }

    override fun fetchMetadata(magnet: String, saveDir: File, timeoutMs: Long): List<TorrentFileEntry>? {
        if (!DownloadProtocol.isMagnet(magnet)) return null
        start()
        if (!manager.isRunning) throw TorrentException.SessionDead()
        saveDir.mkdirs()
        manager.download(magnet, saveDir, TorrentFlags.UPLOAD_MODE)
        val hash = TorrentUri.infoHash(magnet)
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(0)
        try {
            while (System.currentTimeMillis() < deadline) {
                val handle = manager.find(Sha1Hash(hash))
                if (handle != null) {
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    handle.setFlags(TorrentFlags.UPLOAD_MODE)
                    if (handle.status().hasMetadata()) {
                        val info = handle.torrentFile() ?: break
                        return (0 until info.numFiles()).map { index ->
                            TorrentFileEntry(index, info.files().filePath(index), info.files().fileSize(index))
                        }
                    }
                }
                Thread.sleep(250)
            }
            return null
        } finally {
            manager.find(Sha1Hash(hash))?.let { manager.remove(it) }
        }
    }

    override fun applyIgnoredFiles(infoHash: String, ignored: Set<Int>, fileCount: Int) {
        val handle = manager.find(Sha1Hash(infoHash)) ?: return
        val priorities = Array(fileCount) { index -> if (index in ignored) Priority.IGNORE else Priority.NORMAL }
        handle.prioritizeFiles(priorities)
    }

    private fun priorities(job: TorrentJob, fileCount: Int): Array<Priority> {
        val ignored = job.ignoredFiles.split(',').filter { it.isNotBlank() }.map { it.toInt() }.toSet()
        return Array(fileCount) { index -> if (index in ignored) Priority.IGNORE else Priority.NORMAL }
    }
}
