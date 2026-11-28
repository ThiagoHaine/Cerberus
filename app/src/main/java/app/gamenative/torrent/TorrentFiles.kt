package app.gamenative.torrent

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class TorrentFileEntry(val index: Int, val path: String, val length: Long)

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

    fun listFiles(bytes: ByteArray): List<TorrentFileEntry> {
        val root = decode(bytes) as? Map<*, *> ?: throw TorrentException.InvalidUri("torrent root is not a dictionary")
        val info = root["info"] as? Map<*, *> ?: throw TorrentException.InvalidUri("torrent without info")
        val name = info["name"] as? String ?: throw TorrentException.InvalidUri("torrent without name")
        val files = info["files"] as? List<*>
        if (files == null) {
            val length = (info["length"] as? Long) ?: throw TorrentException.InvalidUri("torrent without length")
            return listOf(TorrentFileEntry(0, name, length))
        }
        return files.mapIndexed { index, item ->
            val row = item as? Map<*, *> ?: throw TorrentException.InvalidUri("bad file entry")
            val path = (row["path"] as? List<*>)?.joinToString("/") { it.toString() }
                ?: throw TorrentException.InvalidUri("file without path")
            val length = row["length"] as? Long ?: throw TorrentException.InvalidUri("file without length")
            TorrentFileEntry(index, "$name/$path", length)
        }
    }

    private fun decode(bytes: ByteArray): Any? {
        var index = 0
        fun readString(): String {
            val colon = indexOfByte(bytes, ':'.code.toByte(), index)
            if (colon < 0) throw TorrentException.InvalidUri("bad string")
            val length = String(bytes, index, colon - index, Charsets.US_ASCII).toInt()
            val start = colon + 1
            val end = start + length
            if (end > bytes.size) throw TorrentException.InvalidUri("truncated string")
            index = end
            return bytes.copyOfRange(start, end).toString(Charsets.UTF_8)
        }
        fun read(): Any? {
            if (index >= bytes.size) throw TorrentException.InvalidUri("truncated torrent")
            return when (val kind = bytes[index].toInt().toChar()) {
                'i' -> {
                    val end = indexOfByte(bytes, 'e'.code.toByte(), index)
                    if (end < 0) throw TorrentException.InvalidUri("bad int")
                    val value = String(bytes, index + 1, end - index - 1, Charsets.US_ASCII).toLong()
                    index = end + 1
                    value
                }
                'l' -> {
                    index++
                    val list = mutableListOf<Any?>()
                    while (bytes[index].toInt().toChar() != 'e') list += read()
                    index++
                    list
                }
                'd' -> {
                    index++
                    val map = linkedMapOf<String, Any?>()
                    while (bytes[index].toInt().toChar() != 'e') {
                        val key = readString()
                        map[key] = read()
                    }
                    index++
                    map
                }
                in '0'..'9' -> readString()
                else -> throw TorrentException.InvalidUri("bad bencode")
            }
        }
        return read()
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
