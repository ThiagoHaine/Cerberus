package app.gamenative.torrent

import java.io.File

enum class TorrentState {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class TorrentJob(
    val id: Long,
    val infoHash: String,
    val name: String,
    val uri: String,
    val saveDir: String,
    val resumePath: String,
    val state: TorrentState,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val downloadRate: Int,
    val uploadRate: Int,
    val peers: Int,
    val ignoredFiles: String,
    val catalogueIdentity: String?,
    val error: String?,
) {
    val etaSeconds: Long?
        get() {
            val remaining = totalBytes - downloadedBytes
            if (downloadRate <= 0 || remaining <= 0 || totalBytes <= 0) return null
            return remaining / downloadRate
        }
}

sealed class TorrentException(message: String) : Exception(message) {
    class InvalidUri(uri: String) : TorrentException("Not a magnet or torrent: $uri")
    class NoSpace(val required: Long, val available: Long) : TorrentException("Need $required bytes, $available free")
    class BadResume(path: String) : TorrentException("Resume data is unreadable: $path")
    class SessionDead : TorrentException("The torrent session is not running")
}

interface TorrentSession {
    fun start()
    fun add(job: TorrentJob)
    fun pause(infoHash: String)
    fun resume(infoHash: String)
    fun cancel(infoHash: String, deleteFiles: Boolean)
    fun applyIgnoredFiles(infoHash: String, ignored: Set<Int>, fileCount: Int)
    fun onNetworkRestored() {}

    /** Metadados de um magnet, sem baixar o conteúdo. Nulo quando não há peers a tempo. */
    fun fetchMetadata(magnet: String, saveDir: File, timeoutMs: Long): List<TorrentFileEntry>? = null
}
