package app.gamenative.torrent

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object TorrentFiles {
    fun materialize(uri: String, directory: File): String {
        if (!uri.startsWith("http://") && !uri.startsWith("https://")) return uri
        directory.mkdirs()
        val destination = File(directory, "source.torrent")
        val connection = URL(uri).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        connection.inputStream.use { input -> destination.writeBytes(input.readBytes()) }
        return destination.absolutePath
    }

    fun infoHashOf(bytes: ByteArray): String {
        val marker = "4:info".toByteArray(Charsets.US_ASCII)
        val start = indexOf(bytes, marker)
        if (start < 0) throw TorrentException.InvalidUri("torrent without info")
        val value = start + marker.size
        val end = bencodeEnd(bytes, value)
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes.copyOfRange(value, end))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun indexOfByte(data: ByteArray, element: Byte, start: Int): Int {
        for (index in start until data.size) if (data[index] == element) return index
        return -1
    }

    private fun indexOf(data: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || data.size < needle.size) return -1
        for (index in 0..data.size - needle.size) {
            if (needle.indices.all { data[index + it] == needle[it] }) return index
        }
        return -1
    }

    private fun bencodeEnd(bytes: ByteArray, start: Int): Int {
        var index = start
        fun read(): Int {
            if (index >= bytes.size) throw TorrentException.InvalidUri("truncated torrent")
            val kind = bytes[index].toInt().toChar()
            when (kind) {
                'i' -> {
                    val end = indexOfByte(bytes, 'e'.code.toByte(), index)
                    if (end < 0) throw TorrentException.InvalidUri("bad int")
                    index = end + 1
                }
                'l', 'd' -> {
                    index++
                    while (bytes[index].toInt().toChar() != 'e') read()
                    index++
                }
                in '0'..'9' -> {
                    val colon = indexOfByte(bytes, ':'.code.toByte(), index)
                    val length = String(bytes, index, colon - index, Charsets.US_ASCII).toInt()
                    index = colon + 1 + length
                }
                else -> throw TorrentException.InvalidUri("bad bencode")
            }
            return index
        }
        return read()
    }
}
