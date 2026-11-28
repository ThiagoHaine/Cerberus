package app.gamenative.sources

data class DownloadSource(
    val id: Long,
    val name: String,
    val location: String?,
    val revision: Long,
    val updatedAt: Long,
    val enabled: Boolean = true,
)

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
)

data class SourceSelection(
    val candidateId: Long,
    val sourceId: Long,
    val sourceName: String,
    val revision: Long,
    val uri: String,
    val handedToTorrent: Boolean,
)

sealed class SourceException(message: String) : Exception(message) {
    class InvalidSchema(detail: String) : SourceException(detail)
    class TooLarge(val bytes: Int) : SourceException("Source document is $bytes bytes")
    class Network(cause: Throwable) : SourceException(cause.message ?: "Source download failed")
    class Removed(val sourceId: Long) : SourceException("Source $sourceId was removed")
    class NotFound(val sourceId: Long) : SourceException("Source $sourceId does not exist")
}
