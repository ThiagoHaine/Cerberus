package app.gamenative.torrent

internal object TorrentUri {
    private val magnet = Regex("xt=urn:btih:([a-fA-F0-9]{40})")

    fun infoHash(uri: String): String {
        val match = magnet.find(uri)
        if (match != null) return match.groupValues[1].lowercase()
        if (uri.endsWith(".torrent", ignoreCase = true)) {
            val file = java.io.File(uri)
            if (file.isFile) return TorrentFiles.infoHashOf(file.readBytes())
            return "file:${uri.hashCode().toUInt().toString(16)}"
        }
        throw TorrentException.InvalidUri(uri)
    }

    fun isTorrentFile(uri: String): Boolean = uri.endsWith(".torrent", ignoreCase = true)

    fun requireSpace(requiredBytes: Long, availableBytes: Long) {
        val required = if (requiredBytes > 0) requiredBytes + MARGIN else MARGIN
        if (availableBytes < required) throw TorrentException.NoSpace(required, availableBytes)
    }

    private const val MARGIN = 64L * 1024L * 1024L
}
