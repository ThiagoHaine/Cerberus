package app.gamenative.download

/**
 * Nesta versão o conteúdo do jogo só entra por BitTorrent.
 * Um HTTP que termina em `.torrent` continua válido. Link direto, hospedagem
 * de arquivos e outros esquemas não são entregues ao motor.
 */
object DownloadProtocol {
    private val magnet = Regex("^magnet:\\?xt=urn:btih:[a-fA-F0-9]{40}(?:&.*)?$", RegexOption.IGNORE_CASE)
    private val remoteTorrent = Regex("^https?://\\S+\\.torrent(?:\\?\\S*)?$", RegexOption.IGNORE_CASE)

    fun isBitTorrent(uri: String): Boolean {
        val value = uri.trim()
        if (magnet.matches(value) || remoteTorrent.matches(value)) return true
        val path = value.substringBefore('?').substringAfterLast('/')
        return path.endsWith(".torrent", ignoreCase = true) && !value.startsWith("http", ignoreCase = true)
    }

    fun isRemoteTorrent(uri: String): Boolean = remoteTorrent.matches(uri.trim())

    fun isMagnet(uri: String): Boolean = magnet.matches(uri.trim())
}
