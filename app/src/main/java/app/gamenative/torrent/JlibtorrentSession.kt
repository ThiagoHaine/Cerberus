package app.gamenative.torrent

import android.os.SystemClock
import app.gamenative.download.DownloadProtocol
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionParams
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.TorrentStatus
import com.frostwire.jlibtorrent.alerts.AddTorrentAlert
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import com.frostwire.jlibtorrent.alerts.DhtErrorAlert
import com.frostwire.jlibtorrent.alerts.FileErrorAlert
import com.frostwire.jlibtorrent.alerts.ListenFailedAlert
import com.frostwire.jlibtorrent.alerts.ListenSucceededAlert
import com.frostwire.jlibtorrent.alerts.MetadataFailedAlert
import com.frostwire.jlibtorrent.alerts.MetadataReceivedAlert
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert
import com.frostwire.jlibtorrent.alerts.SaveResumeDataFailedAlert
import com.frostwire.jlibtorrent.alerts.StateChangedAlert
import com.frostwire.jlibtorrent.alerts.StateUpdateAlert
import com.frostwire.jlibtorrent.alerts.TorrentAlert
import com.frostwire.jlibtorrent.alerts.TorrentErrorAlert
import com.frostwire.jlibtorrent.alerts.TorrentRemovedAlert
import com.frostwire.jlibtorrent.alerts.TrackerErrorAlert
import com.frostwire.jlibtorrent.alerts.TrackerReplyAlert
import com.frostwire.jlibtorrent.alerts.TrackerWarningAlert
import com.frostwire.jlibtorrent.alerts.UdpErrorAlert
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import timber.log.Timber

/**
 * A sessão trata um info-hash de cada vez. `remove_torrent` só termina no
 * alerta `torrent_removed`; adicionar o mesmo hash antes disso reencontra o
 * handle da sonda de metadados, que fica em upload mode e pausado.
 */
class JlibtorrentSession(
    private val onProgress: (infoHash: String, downloaded: Long, total: Long, down: Int, up: Int, peers: Int) -> Unit = { _, _, _, _, _, _ -> },
    private val onDiskFull: (infoHash: String) -> Unit = {},
) : TorrentSession {
    private val manager = SessionManager()
    private val gates = ConcurrentHashMap<String, ReentrantLock>()
    private val live = ConcurrentHashMap<String, Live>()
    private val removals = ConcurrentHashMap<String, CountDownLatch>()
    private val attempts = AtomicLong()
    private val lastLog = ConcurrentHashMap<String, String>()

    override fun start() {
        if (manager.isRunning) return
        val params = SessionParams()
        params.setPreadDiskIO()
        val settings = params.settings
        settings.activeDownloads(8)
        settings.activeSeeds(8)
        settings.connectionsLimit(400)
        params.setSettings(settings)
        manager.start(params)
        manager.startDht()
        manager.addListener(object : AlertListener {
            override fun types(): IntArray = ALERT_TYPES
            override fun alert(alert: Alert<*>) {
                onAlert(alert)
            }
        })
        Timber.tag(TAG).i(
            "session started source=native dht=%s downloads=%d connections=%d",
            manager.isDhtRunning,
            settings.activeDownloads(),
            settings.connectionsLimit(),
        )
    }

    override fun add(job: TorrentJob) {
        if (!manager.isRunning) throw TorrentException.SessionDead()
        val hash = job.infoHash.lowercase()
        val gate = gate(hash)
        gate.lock()
        try {
            val tracked = job.copy(infoHash = hash)
            val record = Live(attempts.incrementAndGet(), tracked)
            record.wantsDownload = tracked.state != TorrentState.PAUSED
            live[hash] = record
            val existing = find(hash)
            when (TorrentTransferPolicy.disposition(existing?.savePath(), tracked.saveDir)) {
                TorrentTransferPolicy.Disposition.ADD -> addFresh(record)
                TorrentTransferPolicy.Disposition.ADOPT -> activate(existing!!, record, "adopt")
                TorrentTransferPolicy.Disposition.REMOVE_THEN_ADD -> {
                    Timber.tag(TAG).i(
                        "attempt=%d hash=%s remove stale handle save=%s",
                        record.attempt,
                        hash,
                        existing?.savePath(),
                    )
                    removeAndAwait(hash, existing!!, deleteFiles = false)
                    val again = find(hash)
                    if (again == null) addFresh(record) else activate(again, record, "adopt-after-remove")
                }
            }
        } finally {
            gate.unlock()
        }
    }

    override fun pause(infoHash: String) {
        val hash = infoHash.lowercase()
        val gate = gate(hash)
        gate.lock()
        try {
            live[hash]?.wantsDownload = false
            val handle = find(hash) ?: return
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            handle.saveResumeData()
            logSnapshot("pause", handle)
        } finally {
            gate.unlock()
        }
    }

    override fun resume(infoHash: String) {
        val hash = infoHash.lowercase()
        val gate = gate(hash)
        gate.lock()
        try {
            val record = live[hash]
            if (record != null) {
                record.wantsDownload = true
                record.corrections = 0
            }
            val handle = find(hash) ?: return
            if (record != null) activate(handle, record, "resume") else {
                handle.unsetFlags(TorrentFlags.UPLOAD_MODE)
                handle.unsetFlags(TorrentFlags.STOP_WHEN_READY)
                handle.unsetFlags(TorrentFlags.SHARE_MODE)
                handle.resume()
                handle.forceReannounce()
                handle.forceDHTAnnounce()
                logSnapshot("resume", handle)
            }
        } finally {
            gate.unlock()
        }
    }

    override fun cancel(infoHash: String, deleteFiles: Boolean) {
        val hash = infoHash.lowercase()
        val gate = gate(hash)
        gate.lock()
        try {
            val record = live.remove(hash)
            val handle = find(hash)
            if (handle != null) removeAndAwait(hash, handle, deleteFiles)
            if (deleteFiles) record?.job?.let { File(it.resumePath).delete() }
            Timber.tag(TAG).i(
                "attempt=%d cancel hash=%s deleteFiles=%s source=native",
                record?.attempt ?: -1,
                hash,
                deleteFiles,
            )
        } finally {
            gate.unlock()
        }
    }

    override fun fetchMetadata(magnet: String, saveDir: File, timeoutMs: Long): List<TorrentFileEntry>? {
        if (!DownloadProtocol.isMagnet(magnet)) return null
        start()
        if (!manager.isRunning) throw TorrentException.SessionDead()
        val hash = TorrentUri.infoHash(magnet)
        val gate = gate(hash)
        gate.lock()
        try {
            saveDir.mkdirs()
            val seconds = (timeoutMs / 1000L).toInt().coerceIn(5, 60)
            val bytes = manager.fetchMagnet(magnet, seconds, saveDir) ?: return null
            runCatching { File(saveDir, "$hash.torrent").writeBytes(bytes) }
                .onFailure { Timber.tag(TAG).w(it, "metadata cache failed hash=%s", hash) }
            val leftover = find(hash)
            if (leftover != null && leftover.savePath().startsWith(saveDir.absolutePath)) {
                Timber.tag(TAG).i("hash=%s waiting for metadata probe removal", hash)
                removeAndAwait(hash, leftover, deleteFiles = false)
            }
            return runCatching { TorrentFiles.listFiles(bytes) }.getOrNull()
        } finally {
            gate.unlock()
        }
    }

    override fun applyIgnoredFiles(infoHash: String, ignored: Set<Int>, fileCount: Int) {
        val hash = infoHash.lowercase()
        val gate = gate(hash)
        gate.lock()
        try {
            val handle = find(hash) ?: return
            handle.prioritizeFiles(prioritiesFor(ignored, fileCount))
            logSnapshot("priorities", handle)
        } finally {
            gate.unlock()
        }
    }

    override fun onNetworkRestored() {
        if (!manager.isRunning) return
        Timber.tag(TAG).i("network restored source=native dht=%s", manager.isDhtRunning)
        live.values.forEach { it.networkChanged = true }
        manager.postTorrentUpdates()
    }

    private fun addFresh(record: Live) {
        val job = record.job
        val save = File(job.saveDir)
        save.mkdirs()
        val resume = reusableResume(File(job.resumePath))
        val cached = cachedMetadata(job)
        val info = cached?.let { runCatching { TorrentInfo(it) }.getOrNull() }
        val cachedHash = info?.let { runCatching { it.infoHashV1().toHex().lowercase() }.getOrNull() }
        Timber.tag(TAG).i(
            "attempt=%d add hash=%s resume=%s cached=%s save=%s source=native",
            record.attempt,
            job.infoHash,
            resume != null,
            cachedHash == job.infoHash,
            save.absolutePath,
        )
        if (info != null && cachedHash == job.infoHash) {
            manager.download(info, save, resume, priorities(job, info.numFiles()), null, torrent_flags_t())
        } else if (DownloadProtocol.isMagnet(job.uri) || !TorrentUri.isTorrentFile(job.uri)) {
            manager.download(job.uri, save, torrent_flags_t())
        } else {
            val fileInfo = TorrentInfo(File(job.uri))
            manager.download(fileInfo, save, resume, priorities(job, fileInfo.numFiles()), null, torrent_flags_t())
        }
    }

    private fun removeAndAwait(hash: String, handle: TorrentHandle, deleteFiles: Boolean) {
        val latch = CountDownLatch(1)
        removals[hash] = latch
        if (handle.isValid) {
            if (deleteFiles) manager.remove(handle, SessionHandle.DELETE_FILES) else manager.remove(handle)
        }
        if (find(hash) == null) latch.countDown()
        val finished = latch.await(REMOVAL_WAIT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            Timber.tag(TAG).w("hash=%s removal alert timed out source=native", hash)
        }
    }

    private fun onAlert(alert: Alert<*>) {
        when (alert) {
            is StateUpdateAlert -> alert.status().forEach { status -> publish(status) }
            is AddTorrentAlert -> onAdded(alert)
            is TorrentRemovedAlert -> onRemoved(alert)
            is MetadataReceivedAlert -> onMetadata(alert.handle(), "metadata-received")
            is MetadataFailedAlert -> Timber.tag(TAG).w(
                "metadata failed hash=%s error=%s source=native",
                hashOf(alert),
                alert.getError().message(),
            )
            is StateChangedAlert -> Timber.tag(TAG).i(
                "state hash=%s %s -> %s source=native",
                hashOf(alert),
                alert.prevState,
                alert.state,
            )
            is SaveResumeDataAlert -> writeResume(alert)
            is SaveResumeDataFailedAlert -> Timber.tag(TAG).w("resume save failed hash=%s", hashOf(alert))
            is FileErrorAlert -> onFileError(alert)
            is TorrentErrorAlert -> Timber.tag(TAG).e(
                "torrent error hash=%s file=%s error=%s source=native",
                hashOf(alert),
                alert.filename(),
                alert.error().message(),
            )
            is TrackerReplyAlert -> onTrackerReply(alert)
            is TrackerErrorAlert -> Timber.tag(TAG).w(
                "tracker error hash=%s url=%s times=%d error=%s source=native",
                hashOf(alert),
                alert.trackerUrl(),
                alert.timesInRow(),
                alert.errorMessage(),
            )
            is TrackerWarningAlert -> Timber.tag(TAG).w(
                "tracker warning hash=%s url=%s %s",
                hashOf(alert),
                alert.trackerUrl(),
                alert.message(),
            )
            is ListenSucceededAlert -> Timber.tag(TAG).i(
                "listen %s:%d %s source=native",
                alert.address(),
                alert.port(),
                alert.socketType(),
            )
            is ListenFailedAlert -> Timber.tag(TAG).e(
                "listen failed iface=%s error=%s source=native",
                alert.listenInterface(),
                alert.error().message(),
            )
            is UdpErrorAlert -> Timber.tag(TAG).w("udp error %s source=native", alert.message())
            is DhtErrorAlert -> Timber.tag(TAG).w("dht error %s source=native", alert.message())
            else -> Unit
        }
    }

    private fun onRemoved(alert: TorrentRemovedAlert) {
        val hash = runCatching { alert.infoHash().toHex().lowercase() }.getOrDefault("")
        removals.remove(hash)?.countDown()
        Timber.tag(TAG).i("handle removed hash=%s attempt=%d source=native", hash, live[hash]?.attempt ?: -1)
    }

    private fun onAdded(alert: AddTorrentAlert) {
        val hash = hashOf(alert)
        if (alert.error().isError()) {
            Timber.tag(TAG).e("add failed hash=%s error=%s source=native", hash, alert.error().message())
            return
        }
        val record = live[hash] ?: run {
            Timber.tag(TAG).i("add ignored hash=%s source=native", hash)
            return
        }
        val handle = alert.handle()
        if (!handle.isValid || isProbePath(handle.savePath())) return
        activate(handle, record, "add-alert")
    }

    private fun onMetadata(handle: TorrentHandle, reason: String) {
        if (!handle.isValid || isProbePath(handle.savePath())) return
        val hash = runCatching { handle.infoHash().toHex().lowercase() }.getOrDefault("")
        val record = live[hash] ?: return
        if (!record.wantsDownload) return
        activate(handle, record, reason)
    }

    private fun onTrackerReply(alert: TrackerReplyAlert) {
        val hash = hashOf(alert)
        live[hash]?.trackerPeers = alert.numPeers()
        Timber.tag(TAG).i(
            "tracker reply hash=%s attempt=%d url=%s peers=%d source=native",
            hash,
            live[hash]?.attempt ?: -1,
            alert.trackerUrl(),
            alert.numPeers(),
        )
    }

    private fun activate(handle: TorrentHandle, record: Live, reason: String) {
        if (!handle.isValid) {
            Timber.tag(TAG).w("activate invalid attempt=%d reason=%s", record.attempt, reason)
            return
        }
        val job = record.job
        handle.unsetFlags(TorrentFlags.UPLOAD_MODE)
        handle.unsetFlags(TorrentFlags.STOP_WHEN_READY)
        handle.unsetFlags(TorrentFlags.SHARE_MODE)
        handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
        handle.setFlags(TorrentFlags.UPDATE_SUBSCRIBE)
        val save = File(job.saveDir)
        save.mkdirs()
        if (handle.savePath() != save.absolutePath) {
            runCatching { handle.moveStorage(save.absolutePath) }
                .onFailure { Timber.tag(TAG).w(it, "move storage failed hash=%s", job.infoHash) }
        }
        val status = runCatching { handle.status() }.getOrNull()
        if (status?.hasMetadata() == true) {
            val count = runCatching { handle.torrentFile()?.numFiles() ?: 0 }.getOrDefault(0)
            if (count > 0) {
                val files = priorities(job, count)
                runCatching { handle.prioritizeFiles(files) }
                releaseIgnoredPieces(handle, files)
            }
        }
        if (!record.wantsDownload) {
            handle.pause()
            logSnapshot(reason, handle)
            return
        }
        handle.resume()
        runCatching { handle.forceReannounce() }
        runCatching { handle.forceDHTAnnounce() }
        record.lastAnnounceAt = SystemClock.elapsedRealtime()
        logSnapshot(reason, handle)
        manager.postTorrentUpdates()
    }

    private fun publish(status: TorrentStatus) {
        val hash = runCatching { status.infoHash().toHex().lowercase() }.getOrDefault("")
        if (hash.isEmpty() || hash.all { it == '0' }) return
        onProgress(
            hash,
            status.totalWantedDone(),
            status.totalWanted(),
            status.downloadPayloadRate(),
            status.uploadPayloadRate(),
            status.numPeers(),
        )
        val record = live[hash] ?: return
        logSnapshot("status", status)
        recoverIfNeeded(record, status)
    }

    private fun recoverIfNeeded(record: Live, status: TorrentStatus) {
        val flags = runCatching { status.flags() }.getOrNull()
        val since = if (record.lastAnnounceAt == 0L) {
            Long.MAX_VALUE
        } else {
            SystemClock.elapsedRealtime() - record.lastAnnounceAt
        }
        val step = TorrentTransferPolicy.recover(
            wantsDownload = record.wantsDownload,
            blockedByFlags = flags?.let(::blocksDownload) == true,
            corrections = record.corrections,
            peers = status.numPeers(),
            payloadBytes = status.totalPayloadDownload(),
            trackerPeers = record.trackerPeers,
            millisSinceAnnounce = since,
            announces = record.announces,
            networkChanged = record.networkChanged,
        )
        val handle = find(record.job.infoHash) ?: return
        when (step) {
            TorrentTransferPolicy.Step.NONE -> Unit
            TorrentTransferPolicy.Step.CORRECT_FLAGS -> {
                record.corrections += 1
                record.networkChanged = false
                Timber.tag(TAG).w(
                    "attempt=%d hash=%s correcting flags correction=%d source=native",
                    record.attempt,
                    record.job.infoHash,
                    record.corrections,
                )
                activate(handle, record, "recover-flags")
            }
            TorrentTransferPolicy.Step.ANNOUNCE -> {
                record.announces += 1
                record.networkChanged = false
                record.lastAnnounceAt = SystemClock.elapsedRealtime()
                Timber.tag(TAG).i(
                    "attempt=%d hash=%s reannounce %d/%d peers=%d trackerPeers=%s source=native",
                    record.attempt,
                    record.job.infoHash,
                    record.announces,
                    TorrentTransferPolicy.MAX_ANNOUNCES,
                    status.numPeers(),
                    record.trackerPeers?.toString() ?: "unknown",
                )
                runCatching { handle.forceReannounce() }
                runCatching { handle.forceDHTAnnounce() }
            }
        }
    }

    private fun writeResume(alert: SaveResumeDataAlert) {
        val hash = hashOf(alert)
        val record = live[hash] ?: return
        if (!record.wantsDownload) return
        val handle = alert.handle()
        if (!handle.isValid || isProbePath(handle.savePath())) return
        val flags = runCatching { handle.status().flags() }.getOrNull()
        if (flags != null && blocksDownload(flags)) {
            Timber.tag(TAG).w("attempt=%d hash=%s skip resume while flags block download", record.attempt, hash)
            return
        }
        val bytes = runCatching {
            com.frostwire.jlibtorrent.AddTorrentParams.writeResumeData(alert.params()).bencode()
        }.getOrNull() ?: return
        if (!TorrentTransferPolicy.resumeIsReusable(bytes)) return
        val dir = runCatching { File(handle.savePath()) }.getOrNull() ?: return
        runCatching { File(dir, "resume.data").writeBytes(bytes) }
            .onFailure { Timber.tag(TAG).w(it, "resume write failed hash=%s", hash) }
    }

    private fun onFileError(alert: FileErrorAlert) {
        val text = alert.error().message().lowercase()
        Timber.tag(TAG).e("disk error hash=%s error=%s source=native", hashOf(alert), alert.error().message())
        if (text.contains("space") || text.contains("enospc") || text.contains("disk")) {
            onDiskFull(hashOf(alert))
        }
    }

    private fun releaseIgnoredPieces(handle: TorrentHandle, files: Array<Priority>) {
        if (files.all { it == Priority.IGNORE }) return
        val pieces = runCatching { handle.piecePriorities() }.getOrNull() ?: return
        if (pieces.isEmpty() || pieces.size > MAX_PIECE_RESET) return
        val stuck = pieces.take(PIECE_SAMPLE).all { it == Priority.IGNORE }
        if (!stuck) return
        runCatching { handle.prioritizePieces(Array(pieces.size) { Priority.NORMAL }) }
            .onFailure { Timber.tag(TAG).w(it, "piece priority reset failed") }
    }

    private fun reusableResume(file: File): File? {
        if (!file.isFile || file.length() == 0L) return null
        val slice = ByteArray(minOf(file.length(), RESUME_SCAN_BYTES).toInt())
        val reusable = runCatching {
            file.inputStream().use { input -> input.read(slice) }
            TorrentTransferPolicy.resumeIsReusable(slice)
        }.getOrDefault(false)
        if (!reusable) {
            file.delete()
            Timber.tag(TAG).w("discarded probe resume %s", file.absolutePath)
            return null
        }
        return file
    }

    private fun logSnapshot(reason: String, handle: TorrentHandle) {
        val status = runCatching { handle.status() }.getOrNull() ?: return
        logSnapshot(reason, status, handle)
    }

    private fun logSnapshot(reason: String, status: TorrentStatus, handle: TorrentHandle? = null) {
        val hash = runCatching { status.infoHash().toHex().lowercase() }.getOrDefault("")
        if (hash.isEmpty()) return
        val record = live[hash]
        val flags = runCatching { status.flags() }.getOrNull()
        val resolved = handle ?: find(hash)
        val priorities = if (status.hasMetadata() && resolved != null) {
            runCatching { resolved.filePriorities() }.getOrNull()
        } else {
            null
        }
        val pieces = if (status.hasMetadata() && resolved != null) {
            runCatching { resolved.piecePriorities() }.getOrNull()
        } else {
            null
        }
        val ignored = priorities?.count { it == Priority.IGNORE } ?: -1
        val zeroPieces = pieces?.count { it == Priority.IGNORE } ?: -1
        val trackers = resolved?.let { runCatching { it.trackers().size }.getOrNull() } ?: -1
        val line = buildString {
            append("source=native")
            append(" attempt=").append(record?.attempt ?: -1)
            append(" hash=").append(hash)
            append(" reason=").append(reason)
            append(" state=").append(status.state())
            append(" valid=").append(resolved?.isValid ?: false)
            append(" flags=").append(flags?.let(::flagNames) ?: "unknown")
            append(" peers=").append(status.numPeers())
            append(" seeds=").append(status.numSeeds())
            append(" knownSeeds=").append(status.listSeeds())
            append(" payload=").append(status.totalPayloadDownload())
            append(" wantedDone=").append(status.totalWantedDone())
            append(" wanted=").append(status.totalWanted())
            append(" downBps=").append(status.downloadPayloadRate())
            append(" files=").append(priorities?.size ?: 0)
            append(" ignored=").append(ignored)
            append(" pieces=").append(pieces?.size ?: 0)
            append(" piecesIgnored=").append(zeroPieces)
            append(" trackers=").append(trackers)
            append(" trackerPeers=").append(record?.trackerPeers?.toString() ?: "unknown")
            append(" dht=").append(status.announcingToDht())
            append(" pex=").append(!flagOn(flags, TorrentFlags.DISABLE_PEX))
            append(" lsd=").append(status.announcingToLsd())
            append(" corrections=").append(record?.corrections ?: 0)
            append(" save=").append(resolved?.savePath() ?: "")
            append(" disk=").append(status.errorCode().message())
        }
        val now = SystemClock.elapsedRealtime()
        val previous = lastLog[hash]
        val stale = previous == null || now - previous.substringAfterLast(" at=").toLongOrNull().orZero() > 5_000L
        if (reason == "status" && !stale && previous?.substringBefore(" at=") == line) return
        lastLog[hash] = "$line at=$now"
        Timber.tag(TAG).i(line)
    }

    private fun find(infoHash: String): TorrentHandle? {
        val handle = runCatching { manager.find(Sha1Hash(infoHash.lowercase())) }.getOrNull() ?: return null
        return handle.takeIf { it.isValid }
    }

    private fun cachedMetadata(job: TorrentJob): File? {
        val root = File(job.saveDir).parentFile ?: return null
        val file = File(root, "metadata/${job.infoHash.lowercase()}.torrent")
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    private fun priorities(job: TorrentJob, fileCount: Int): Array<Priority> {
        val ignored = job.ignoredFiles.split(',').mapNotNull { it.toIntOrNull() }.toSet()
        return prioritiesFor(ignored, fileCount)
    }

    private fun prioritiesFor(ignored: Set<Int>, fileCount: Int): Array<Priority> =
        Array(fileCount) { index -> if (index in ignored) Priority.IGNORE else Priority.NORMAL }

    private fun hashOf(alert: TorrentAlert<*>): String =
        runCatching { alert.handle().infoHash().toHex().lowercase() }.getOrDefault("")

    private fun gate(hash: String): ReentrantLock = gates.computeIfAbsent(hash) { ReentrantLock() }

    private fun isProbePath(path: String): Boolean = File(path).name == "metadata"

    private fun blocksDownload(flags: torrent_flags_t): Boolean =
        flagOn(flags, TorrentFlags.UPLOAD_MODE) ||
            flagOn(flags, TorrentFlags.STOP_WHEN_READY) ||
            flagOn(flags, TorrentFlags.SHARE_MODE) ||
            flagOn(flags, TorrentFlags.PAUSED)

    private fun Long?.orZero(): Long = this ?: 0L

    private fun flagOn(flags: torrent_flags_t?, flag: torrent_flags_t): Boolean =
        flags?.and_(flag)?.nonZero() == true

    private fun flagNames(flags: torrent_flags_t): String {
        val names = listOf(
            "upload_mode" to TorrentFlags.UPLOAD_MODE,
            "stop_when_ready" to TorrentFlags.STOP_WHEN_READY,
            "paused" to TorrentFlags.PAUSED,
            "auto_managed" to TorrentFlags.AUTO_MANAGED,
            "share_mode" to TorrentFlags.SHARE_MODE,
            "sequential" to TorrentFlags.SEQUENTIAL_DOWNLOAD,
            "disable_dht" to TorrentFlags.DISABLE_DHT,
            "disable_lsd" to TorrentFlags.DISABLE_LSD,
            "disable_pex" to TorrentFlags.DISABLE_PEX,
        )
        return names.filter { flags.and_(it.second).nonZero() }.joinToString("+") { it.first }.ifEmpty { "none" }
    }

    private class Live(val attempt: Long, val job: TorrentJob) {
        @Volatile var wantsDownload: Boolean = true
        var corrections: Int = 0
        var announces: Int = 0
        var lastAnnounceAt: Long = 0
        var trackerPeers: Int? = null
        @Volatile var networkChanged: Boolean = false
    }

    companion object {
        private const val TAG = "CerberusTorrent"
        private const val REMOVAL_WAIT_SECONDS = 20L
        private const val RESUME_SCAN_BYTES = 256L * 1024L
        private const val MAX_PIECE_RESET = 20_000
        private const val PIECE_SAMPLE = 32

        private val ALERT_TYPES = intArrayOf(
            AlertType.STATE_UPDATE.swig(),
            AlertType.ADD_TORRENT.swig(),
            AlertType.TORRENT_REMOVED.swig(),
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.METADATA_FAILED.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.SAVE_RESUME_DATA_FAILED.swig(),
            AlertType.FILE_ERROR.swig(),
            AlertType.TORRENT_ERROR.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.STATE_CHANGED.swig(),
            AlertType.TRACKER_REPLY.swig(),
            AlertType.TRACKER_ERROR.swig(),
            AlertType.TRACKER_WARNING.swig(),
            AlertType.FASTRESUME_REJECTED.swig(),
            AlertType.LISTEN_SUCCEEDED.swig(),
            AlertType.LISTEN_FAILED.swig(),
            AlertType.UDP_ERROR.swig(),
            AlertType.DHT_ERROR.swig(),
            AlertType.DHT_BOOTSTRAP.swig(),
        )
    }
}
