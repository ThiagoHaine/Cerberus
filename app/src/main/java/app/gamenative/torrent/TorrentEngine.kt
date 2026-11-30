package app.gamenative.torrent

import android.content.Context
import android.os.StatFs
import androidx.room.Room
import app.gamenative.download.ContentFile
import app.gamenative.download.DownloadMetadataAnalyzer
import app.gamenative.download.DownloadProtocol
import app.gamenative.download.MetadataLoad
import app.gamenative.torrent.db.TorrentDatabase
import app.gamenative.torrent.db.TorrentJobEntity
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class TorrentEngine internal constructor(
    private val dao: app.gamenative.torrent.db.TorrentDao,
    private val session: TorrentSession,
    private val directories: (String) -> Pair<String, String>,
    private val availableBytes: () -> Long,
) {
    private val attempts = AtomicLong()

    suspend fun enqueue(
        uri: String,
        name: String,
        catalogueIdentity: String? = null,
        totalBytes: Long = 0,
        ignored: Set<Int> = emptySet(),
    ): TorrentJob {
        if (!DownloadProtocol.isBitTorrent(uri)) throw TorrentException.InvalidUri(uri)
        val localUri = try {
            if (uri.startsWith("http://") || uri.startsWith("https://")) {
                val (incoming, _) = directories("incoming")
                TorrentFiles.materialize(uri, java.io.File(incoming))
            } else {
                uri
            }
        } catch (error: Exception) {
            throw TorrentException.InvalidUri(uri)
        }
        val hash = TorrentUri.infoHash(localUri)
        TorrentUri.requireSpace(totalBytes, availableBytes())
        dao.byHash(hash)?.toModel()?.let { existing ->
            if (existing.state == TorrentState.DOWNLOADING || existing.state == TorrentState.QUEUED) {
                val refreshed = existing.copy(
                    uri = localUri,
                    ignoredFiles = ignored.sorted().joinToString(","),
                )
                session.add(refreshed)
                dao.upsert(TorrentJobEntity.from(refreshed))
                return refreshed
            }
            if (existing.state != TorrentState.CANCELLED && existing.state != TorrentState.FAILED) return existing
        }
        val (saveDir, resumePath) = directories(DownloadFolders.key(hash, attempts.incrementAndGet()))
        val job = TorrentJob(
            id = 0,
            infoHash = hash,
            name = name,
            uri = localUri,
            saveDir = saveDir,
            resumePath = resumePath,
            state = TorrentState.QUEUED,
            totalBytes = totalBytes,
            downloadedBytes = 0,
            downloadRate = 0,
            uploadRate = 0,
            peers = 0,
            ignoredFiles = ignored.sorted().joinToString(","),
            catalogueIdentity = catalogueIdentity,
            error = null,
        )
        val id = dao.upsert(TorrentJobEntity.from(job))
        val stored = job.copy(id = id, state = TorrentState.DOWNLOADING)
        session.add(stored)
        dao.upsert(TorrentJobEntity.from(stored))
        return stored
    }

    suspend fun pause(id: Long): TorrentJob = transition(id, TorrentState.PAUSED) { session.pause(it.infoHash) }

    suspend fun resume(id: Long): TorrentJob {
        val job = requireJob(id)
        TorrentUri.requireSpace(job.totalBytes - job.downloadedBytes, availableBytes())
        return transition(id, TorrentState.DOWNLOADING) { session.resume(it.infoHash) }
    }

    suspend fun cancel(id: Long, deleteFiles: Boolean = true): TorrentJob =
        transition(id, TorrentState.CANCELLED) { session.cancel(it.infoHash, deleteFiles) }

    /**
     * Tira da lista um download que não está ativo. Os arquivos só saem do disco
     * quando [deleteFiles] é verdadeiro e nenhuma outra tentativa usa a mesma pasta.
     */
    suspend fun dismiss(id: Long, deleteFiles: Boolean) {
        val job = dao.get(id)?.toModel() ?: return
        if (job.state == TorrentState.DOWNLOADING || job.state == TorrentState.QUEUED || job.state == TorrentState.PAUSED) {
            return
        }
        val others = dao.forHash(job.infoHash).filter { it.id != job.id }
        val sessionNeeded = others.any {
            it.state == TorrentState.DOWNLOADING.name ||
                it.state == TorrentState.QUEUED.name ||
                it.state == TorrentState.PAUSED.name ||
                it.state == TorrentState.COMPLETED.name
        }
        if (!sessionNeeded) session.cancel(job.infoHash, deleteFiles = false)
        if (deleteFiles && DownloadFolders.canDelete(job.saveDir, others.map { it.saveDir })) {
            File(job.saveDir).deleteRecursively()
            if (others.isEmpty()) {
                File(job.saveDir).parentFile?.let { parent ->
                    File(parent, "metadata/${job.infoHash.lowercase()}.torrent").delete()
                }
            }
        }
        dao.delete(id)
    }

    fun onNetworkRestored() = session.onNetworkRestored()

    /** Tira o torrent da sessão sem apagar o jogo e sem marcar o histórico como cancelado. */
    suspend fun stopSeeding(id: Long) {
        val job = requireJob(id)
        session.cancel(job.infoHash, deleteFiles = false)
    }

    fun preview(uri: String, timeoutMs: Long = 20_000): MetadataLoad {
        if (!DownloadProtocol.isBitTorrent(uri)) return MetadataLoad.Failed("unsupported")
        val bytes = when {
            DownloadProtocol.isMagnet(uri) -> {
                val (incoming, _) = directories("metadata")
                val files = session.fetchMetadata(uri, File(incoming), timeoutMs)
                    ?: return MetadataLoad.WaitingForPeers
                return MetadataLoad.Ready(
                    DownloadMetadataAnalyzer.analyze(files.map { ContentFile(it.index, it.path, it.length) }),
                )
            }
            DownloadProtocol.isRemoteTorrent(uri) -> {
                val (incoming, _) = directories("metadata")
                val path = try {
                    TorrentFiles.materialize(uri, File(incoming))
                } catch (_: Exception) {
                    return MetadataLoad.Failed("torrent")
                }
                File(path).readBytes()
            }
            else -> {
                val file = File(uri)
                if (!file.isFile) return MetadataLoad.Failed("torrent")
                file.readBytes()
            }
        }
        val files = try {
            TorrentFiles.listFiles(bytes)
        } catch (_: Exception) {
            return MetadataLoad.Failed("torrent")
        }
        return MetadataLoad.Ready(
            DownloadMetadataAnalyzer.analyze(files.map { ContentFile(it.index, it.path, it.length) }),
        )
    }

    suspend fun ignoreFile(id: Long, fileIndex: Int, fileCount: Int) {
        val job = requireJob(id)
        val ignored = job.ignoredFiles.split(',').filter { it.isNotBlank() }.map { it.toInt() }.toMutableSet()
        ignored += fileIndex
        session.applyIgnoredFiles(job.infoHash, ignored, fileCount)
        dao.upsert(TorrentJobEntity.from(job.copy(ignoredFiles = ignored.sorted().joinToString(","))))
    }

    suspend fun onProgress(
        infoHash: String,
        downloaded: Long,
        total: Long,
        downloadRate: Int,
        uploadRate: Int,
        peers: Int,
    ) {
        val current = dao.byHash(infoHash.lowercase())?.toModel() ?: return
        if (current.state == TorrentState.PAUSED || current.state == TorrentState.CANCELLED) return
        val completed = total > 0 && downloaded >= total
        if (current.state == TorrentState.COMPLETED) {
            if (!completed) return
            dao.upsert(
                TorrentJobEntity.from(
                    current.copy(
                        downloadedBytes = maxOf(current.downloadedBytes, downloaded),
                        totalBytes = total,
                        downloadRate = downloadRate,
                        uploadRate = uploadRate,
                        peers = peers,
                        state = TorrentState.COMPLETED,
                        error = null,
                    ),
                ),
            )
            return
        }
        dao.upsert(
            TorrentJobEntity.from(
                current.copy(
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    downloadRate = downloadRate,
                    uploadRate = uploadRate,
                    peers = peers,
                    state = if (completed) TorrentState.COMPLETED else TorrentState.DOWNLOADING,
                    error = null,
                ),
            ),
        )
    }

    suspend fun onDiskFull(infoHash: String) {
        val current = dao.byHash(infoHash.lowercase())?.toModel() ?: return
        session.pause(infoHash.lowercase())
        dao.upsert(TorrentJobEntity.from(current.copy(state = TorrentState.FAILED, error = "disk full")))
    }

    suspend fun restore() {
        session.start()
        dao.active().map { it.toModel() }.forEach { job ->
            if (job.totalBytes > 0 && job.downloadedBytes >= job.totalBytes) {
                dao.upsert(TorrentJobEntity.from(job.copy(state = TorrentState.COMPLETED, downloadRate = 0, uploadRate = 0)))
                return@forEach
            }
            val resume = File(job.resumePath)
            if (resume.exists() && resume.length() == 0L) {
                dao.upsert(TorrentJobEntity.from(job.copy(state = TorrentState.FAILED, error = "resume unreadable")))
            } else {
                session.add(job)
            }
        }
    }

    suspend fun jobs(): List<TorrentJob> = dao.all().map { it.toModel() }

    private suspend fun transition(id: Long, state: TorrentState, action: (TorrentJob) -> Unit): TorrentJob {
        val job = requireJob(id)
        action(job)
        val updated = job.copy(state = state, downloadRate = 0, uploadRate = 0)
        dao.upsert(TorrentJobEntity.from(updated))
        return updated
    }

    private suspend fun requireJob(id: Long) = dao.get(id)?.toModel() ?: throw TorrentException.SessionDead()

    companion object {
        suspend fun snapshot(context: Context): List<TorrentJob> {
            val database = Room.databaseBuilder(context, TorrentDatabase::class.java, "cerberus-torrents.db").build()
            return database.torrentDao().all().map { it.toModel() }
        }

        fun create(context: Context, session: TorrentSession = JlibtorrentSession()): TorrentEngine {
            val database = Room.databaseBuilder(context, TorrentDatabase::class.java, "cerberus-torrents.db").build()
            val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "torrents")
            return TorrentEngine(
                dao = database.torrentDao(),
                session = session,
                directories = { hash ->
                    val dir = File(root, hash)
                    dir.mkdirs()
                    dir.absolutePath to File(dir, "resume.data").absolutePath
                },
                availableBytes = {
                    val path = root.apply { mkdirs() }
                    StatFs(path.absolutePath).availableBytes
                },
            )
        }
    }
}
