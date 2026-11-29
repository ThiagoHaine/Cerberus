package app.gamenative.sources

import android.util.JsonReader
import android.util.JsonToken
import app.gamenative.catalogue.CatalogueText
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.coroutines.cancellation.CancellationException

internal data class ParsedCandidate(
    val title: String,
    val titleFold: String,
    val uris: List<String>,
    val uriKey: String,
    val fileSize: String?,
    val uploadDate: String?,
    val steamAppId: Int?,
)

internal data class SourceParseResult(
    val documentName: String?,
    val seen: Int,
    val accepted: Int,
    val skipped: Int,
    val bytesRead: Long,
)

/**
 * Índice local no formato usado pelas fontes do ecossistema Hydra:
 * `{ "name": "...", "downloads": [ ... ] }` ou um array.
 * Cada item útil tem `title` e ao menos um magnet `xt=urn:btih:` de 40 hex
 * ou um `http(s)` terminado em `.torrent`. `uriGroups` pode trazer outros
 * links; esses são ignorados. `steamAppId` opcional liga `steam:<id>`.
 * A leitura é um pull parser: um objeto por vez, sem materializar o documento.
 */
internal object SourceDocumentParser {
    const val MAX_BYTES: Long = SourceLimits.DEFAULT_MAX_BYTES

    private val magnet = Regex("^magnet:\\?xt=urn:btih:([a-fA-F0-9]{40})(?:&.*)?$", RegexOption.IGNORE_CASE)
    private val torrentUrl = Regex("^https?://\\S+\\.torrent(?:\\?\\S*)?$", RegexOption.IGNORE_CASE)

    suspend fun parse(body: String, limits: SourceLimits = SourceLimits()): List<ParsedCandidate> {
        val accepted = mutableListOf<ParsedCandidate>()
        body.byteInputStream(Charsets.UTF_8).use { input ->
            parse(input, limits, onRecord = { accepted += it })
        }
        return accepted
    }

    suspend fun parse(
        input: InputStream,
        limits: SourceLimits = SourceLimits(),
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, accepted: Int) -> Unit = { _, _ -> },
        onRecord: suspend (ParsedCandidate) -> Unit,
    ): SourceParseResult {
        if (isCancelled()) throw CancellationException("Source import cancelled")
        val counting = CountingInputStream(input, limits.maxDocumentBytes)
        val reader = JsonReader(InputStreamReader(counting, Charsets.UTF_8))
        val seenUris = HashSet<String>()
        var documentName: String? = null
        var seen = 0
        var accepted = 0
        var skipped = 0
        try {
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    val stats = readEntries(reader, limits, counting, seenUris, isCancelled, onProgress, onRecord)
                    seen = stats.seen
                    accepted = stats.accepted
                    skipped = stats.skipped
                }
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    var downloads = false
                    while (reader.hasNext()) {
                        if (isCancelled()) throw CancellationException("Source import cancelled")
                        when (reader.nextName()) {
                            "name" -> documentName = reader.scalarText(limits.maxTitleChars)
                            "downloads" -> {
                                downloads = true
                                if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                                    throw SourceException.InvalidSchema("Source document has no downloads array")
                                }
                                val stats = readEntries(reader, limits, counting, seenUris, isCancelled, onProgress, onRecord)
                                seen = stats.seen
                                accepted = stats.accepted
                                skipped = stats.skipped
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (!downloads) throw SourceException.InvalidSchema("Source document has no downloads array")
                }
                else -> throw SourceException.InvalidSchema("Source document has an unexpected root")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (bounded: BoundedStreamException) {
            throw SourceException.TooLarge(bounded.bytes)
        } catch (schema: SourceException) {
            throw schema
        } catch (_: Exception) {
            throw SourceException.InvalidSchema("Source document is not JSON")
        } finally {
            runCatching { reader.close() }
        }
        onProgress(counting.count, accepted)
        return SourceParseResult(documentName, seen, accepted, skipped, counting.count)
    }

    private data class EntryStats(val seen: Int, val accepted: Int, val skipped: Int)

    private suspend fun readEntries(
        reader: JsonReader,
        limits: SourceLimits,
        counting: CountingInputStream,
        seenUris: HashSet<String>,
        isCancelled: () -> Boolean,
        onProgress: (Long, Int) -> Unit,
        onRecord: suspend (ParsedCandidate) -> Unit,
    ): EntryStats {
        var seen = 0
        var accepted = 0
        var skipped = 0
        reader.beginArray()
        while (reader.hasNext()) {
            if (isCancelled()) throw CancellationException("Source import cancelled")
            seen++
            if (seen > limits.maxRecords) throw SourceException.TooLarge(counting.count)
            val candidate = if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                readRecord(reader, limits)
            } else {
                reader.skipValue()
                null
            }
            if (candidate == null) {
                skipped++
            } else if (!seenUris.add(candidate.uriKey)) {
                skipped++
            } else {
                accepted++
                onRecord(candidate)
            }
            if (seen % 32 == 0) onProgress(counting.count, accepted)
        }
        reader.endArray()
        return EntryStats(seen, accepted, skipped)
    }

    private fun readRecord(reader: JsonReader, limits: SourceLimits): ParsedCandidate? {
        var title = ""
        var fileSize: String? = null
        var uploadDate: String? = null
        var steamAppId: Int? = null
        val uris = mutableListOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "title" -> title = reader.scalarText(limits.maxTitleChars).orEmpty().trim()
                "fileSize" -> fileSize = reader.scalarText(64)
                "uploadDate" -> uploadDate = reader.scalarText(64)
                "steamAppId" -> steamAppId = reader.positiveInt()
                "uris" -> readUris(reader, limits, uris)
                "uriGroups" -> readUriGroups(reader, limits, uris)
                else -> reader.skipValue()
            }
            if (uris.size > limits.maxUrisPerRecord) break
        }
        while (reader.hasNext()) reader.skipValue()
        reader.endObject()
        if (title.isEmpty() || uris.isEmpty()) return null
        val kept = uris.take(limits.maxUrisPerRecord)
        val key = dedupKey(kept.first())
        return ParsedCandidate(
            title = title,
            titleFold = CatalogueText.fold(title),
            uris = kept,
            uriKey = key,
            fileSize = fileSize,
            uploadDate = uploadDate,
            steamAppId = steamAppId,
        )
    }

    private fun readUriGroups(reader: JsonReader, limits: SourceLimits, into: MutableList<String>) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        reader.beginArray()
        while (reader.hasNext() && into.size < limits.maxUrisPerRecord) {
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> readUris(reader, limits, into)
                JsonToken.STRING -> considerUri(reader.nextString(), limits, into)
                else -> reader.skipValue()
            }
        }
        while (reader.hasNext()) reader.skipValue()
        reader.endArray()
    }

    private fun readUris(reader: JsonReader, limits: SourceLimits, into: MutableList<String>) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        reader.beginArray()
        while (reader.hasNext() && into.size < limits.maxUrisPerRecord) {
            if (reader.peek() == JsonToken.STRING) {
                considerUri(reader.nextString(), limits, into)
            } else {
                reader.skipValue()
            }
        }
        while (reader.hasNext()) reader.skipValue()
        reader.endArray()
    }

    private fun considerUri(raw: String, limits: SourceLimits, into: MutableList<String>) {
        if (into.size >= limits.maxUrisPerRecord) return
        val uri = raw.trim()
        if (uri.isEmpty() || uri.length > limits.maxUriChars) return
        if (!magnet.matches(uri) && !torrentUrl.matches(uri)) return
        if (uri.startsWith("http", ignoreCase = true) && torrentHostBlocked(uri)) return
        into += uri
    }

    /** Só literais e nomes locais. Não resolve DNS no meio do parse. */
    private fun torrentHostBlocked(uri: String): Boolean {
        val host = runCatching { java.net.URI(uri).host }.getOrNull()?.lowercase() ?: return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        val numeric = host.all { it.isDigit() || it == '.' } || host.contains(':')
        if (!numeric) return false
        val address = runCatching { java.net.InetAddress.getByName(host) }.getOrNull() ?: return true
        return SourceUrlPolicy.isBlockedAddress(address)
    }

    private fun dedupKey(uri: String): String {
        val hash = magnet.matchEntire(uri)?.groupValues?.getOrNull(1)
        return hash?.lowercase() ?: uri
    }

    private fun JsonReader.scalarText(maxChars: Int): String? {
        return when (peek()) {
            JsonToken.NULL -> {
                nextNull()
                null
            }
            JsonToken.STRING -> nextString().take(maxChars).trim().ifEmpty { null }
            JsonToken.NUMBER -> nextDouble().toString().take(maxChars)
            JsonToken.BOOLEAN -> {
                nextBoolean()
                null
            }
            else -> {
                skipValue()
                null
            }
        }
    }

    private fun JsonReader.positiveInt(): Int? {
        return when (peek()) {
            JsonToken.NULL -> {
                nextNull()
                null
            }
            JsonToken.NUMBER -> {
                val value = nextDouble()
                val id = value.toInt()
                if (id > 0 && value == id.toDouble()) id else null
            }
            JsonToken.STRING -> nextString().trim().toIntOrNull()?.takeIf { it > 0 }
            else -> {
                skipValue()
                null
            }
        }
    }
}

internal class BoundedStreamException(val bytes: Long) : IOException("Source document is $bytes bytes")

private class CountingInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long,
) : InputStream() {
    var count: Long = 0
        private set

    override fun read(): Int {
        val value = delegate.read()
        if (value >= 0) note(1)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = delegate.read(buffer, offset, length)
        if (read > 0) note(read.toLong())
        return read
    }

    private fun note(bytes: Long) {
        count += bytes
        if (count > maxBytes) throw BoundedStreamException(count)
    }
}
