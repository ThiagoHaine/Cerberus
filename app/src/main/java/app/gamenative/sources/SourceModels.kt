package app.gamenative.sources

data class DownloadSource(
    val id: Long,
    val name: String,
    val location: String?,
    val revision: Long,
    val updatedAt: Long,
    val enabled: Boolean = true,
    val indexedCount: Int = 0,
    val lastSkipped: Int = 0,
    val lastError: String? = null,
    val syncState: String = SYNC_IDLE,
) {
    val syncing: Boolean
        get() = syncState == SYNC_DOWNLOADING || syncState == SYNC_PROCESSING || syncState == SYNC_INDEXING

    companion object {
        const val SYNC_IDLE = "IDLE"
        const val SYNC_DOWNLOADING = "DOWNLOADING"
        const val SYNC_PROCESSING = "PROCESSING"
        const val SYNC_INDEXING = "INDEXING"
        const val SYNC_FAILED = "FAILED"
        const val SYNC_CANCELLED = "CANCELLED"
    }
}

data class SourceCandidate(
    val id: Long,
    val sourceId: Long,
    val title: String,
    val fileSize: String?,
    val uploadDate: String?,
    val uris: List<String>,
    val catalogueIdentity: String?,
    val ambiguous: Boolean,
    val revision: Long,
    val sourceName: String = "",
)

data class SourceSelection(
    val candidateId: Long,
    val sourceId: Long,
    val sourceName: String,
    val revision: Long,
    val uri: String,
    val handedToTorrent: Boolean,
)

data class SourceSyncProgress(
    val sourceId: Long,
    val phase: String,
    val bytesRead: Long,
    val bytesTotal: Long?,
    val accepted: Int,
    val skipped: Int,
)

sealed class SourceException(message: String, val code: String) : Exception(message) {
    class InvalidSchema(detail: String) : SourceException(detail, "INVALID")
    class NoTorrents(val entries: Int) : SourceException(
        "Source document has $entries entries and no magnet or torrent links",
        "NO_TORRENTS",
    )
    class TooLarge(val bytes: Long) : SourceException("Source document is $bytes bytes", "TOO_LARGE")
    class Network(cause: Throwable) : SourceException(cause.message ?: "Source download failed", "NETWORK") {
        init {
            initCause(cause)
        }
    }
    class Forbidden(val url: String) : SourceException(
        "Source download was forbidden for $url",
        "FORBIDDEN",
    )
    class Blocked(val host: String) : SourceException("Blocked address $host", "BLOCKED")
    class Removed(val sourceId: Long) : SourceException("Source $sourceId was removed", "REMOVED")
    class NotFound(val sourceId: Long) : SourceException("Source $sourceId does not exist", "NOT_FOUND")
}
