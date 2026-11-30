package app.gamenative.torrent

/**
 * Decide o que fazer com um info-hash que já está na sessão e quando um
 * download sem progresso é falha interna ou só falta de peers.
 * A remoção do libtorrent termina no alerta `torrent_removed`, não no retorno
 * de `remove`. Adicionar de novo antes disso reencontra o handle antigo.
 */
internal object TorrentTransferPolicy {
    const val PROBE_NAME = "fetch_magnet___"
    const val MAX_FLAG_CORRECTIONS = 3
    const val MAX_ANNOUNCES = 3
    val ANNOUNCE_BACKOFF_MS = longArrayOf(15_000L, 30_000L, 60_000L)

    enum class Disposition { ADD, ADOPT, REMOVE_THEN_ADD }

    enum class Step { NONE, CORRECT_FLAGS, ANNOUNCE }

    fun resumeIsReusable(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        return !bytes.toString(Charsets.ISO_8859_1).contains(PROBE_NAME)
    }

    fun disposition(existingSavePath: String?, downloadSavePath: String): Disposition {
        if (existingSavePath.isNullOrBlank()) return Disposition.ADD
        return if (normalize(existingSavePath) == normalize(downloadSavePath)) {
            Disposition.ADOPT
        } else {
            Disposition.REMOVE_THEN_ADD
        }
    }

    fun recover(
        wantsDownload: Boolean,
        blockedByFlags: Boolean,
        corrections: Int,
        peers: Int,
        payloadBytes: Long,
        trackerPeers: Int?,
        millisSinceAnnounce: Long,
        announces: Int,
        networkChanged: Boolean,
    ): Step {
        if (!wantsDownload) return Step.NONE
        if (blockedByFlags && corrections < MAX_FLAG_CORRECTIONS) return Step.CORRECT_FLAGS
        if (announces >= MAX_ANNOUNCES) return Step.NONE
        if (networkChanged) return Step.ANNOUNCE
        val swarmReportedEmpty = trackerPeers == 0
        if (swarmReportedEmpty) return Step.NONE
        if (!blockedByFlags && peers == 0 && payloadBytes == 0L) {
            val wait = ANNOUNCE_BACKOFF_MS[announces.coerceIn(0, ANNOUNCE_BACKOFF_MS.lastIndex)]
            if (millisSinceAnnounce >= wait) return Step.ANNOUNCE
        }
        return Step.NONE
    }

    private fun normalize(path: String): String = path.replace('\\', '/').trimEnd('/')
}
