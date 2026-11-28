package app.gamenative.torrent

import android.content.Context
import android.os.StatFs
import androidx.room.Room
import app.gamenative.torrent.db.TorrentDatabase
import app.gamenative.torrent.db.TorrentJobEntity
import java.io.File

class TorrentEngine internal constructor(
    private val dao: app.gamenative.torrent.db.TorrentDao,
    private val session: TorrentSession,
    private val directories: (String) -> Pair<String, String>,
    private val availableBytes: () -> Long,
) {
    suspend fun enqueue(
        uri: String,
        name: String,
        catalogueIdentity: String? = null,
        totalBytes: Long = 0,
    ): TorrentJob {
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
            if (existing.state != TorrentState.CANCELLED && existing.state != TorrentState.FAILED) return existing
        }
        val (saveDir, resumePath) = directories(hash)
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
            ignoredFiles = "",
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
        val current = dao.byHash(infoHash)?.toModel() ?: return
        if (current.state == TorrentState.PAUSED || current.state == TorrentState.CANCELLED) return
        val completed = total > 0 && downloaded >= total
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
        val current = dao.byHash(infoHash)?.toModel() ?: return
        session.pause(infoHash)
        dao.upsert(TorrentJobEntity.from(current.copy(state = TorrentState.FAILED, error = "disk full")))
    }

    suspend fun restore() {
        session.start()
        dao.active().map { it.toModel() }.filter { it.state != TorrentState.PAUSED }.forEach { job ->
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
