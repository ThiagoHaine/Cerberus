package app.gamenative.sources

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class ParsedCandidate(
    val title: String,
    val uris: List<String>,
    val fileSize: String?,
    val uploadDate: String?,
    val steamAppId: Int?,
)

/**
 * Esquema local das fontes. Não é o formato de rede do Hydra.
 * Um documento é um objeto `{ "downloads": [ ... ] }` ou um array.
 * Cada item exige `title` e `uris`. Cada URI é `magnet:?xt=urn:btih:` de 40 hex
 * ou um `http(s)` que termina em `.torrent`. `steamAppId` opcional liga `steam:<id>`.
 */
internal object SourceDocumentParser {
    const val MAX_BYTES = 2 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }
    private val magnet = Regex("^magnet:\\?xt=urn:btih:([a-fA-F0-9]{40})(?:&.*)?$")
    private val torrentUrl = Regex("^https?://[^\\s]+\\.torrent(?:\\?.*)?$", RegexOption.IGNORE_CASE)

    fun parse(body: String): List<ParsedCandidate> {
        val bytes = body.toByteArray(Charsets.UTF_8).size
        if (bytes > MAX_BYTES) throw SourceException.TooLarge(bytes)
        val root = try {
            json.parseToJsonElement(body)
        } catch (_: Exception) {
            throw SourceException.InvalidSchema("Source document is not JSON")
        }
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> root["downloads"] as? JsonArray
                ?: throw SourceException.InvalidSchema("Source document has no downloads array")
            else -> throw SourceException.InvalidSchema("Source document has an unexpected root")
        }
        val seen = linkedSetOf<String>()
        return items.mapNotNull { element ->
            val item = element as? JsonObject
                ?: throw SourceException.InvalidSchema("A download entry is not an object")
            val title = item.string("title")?.trim().orEmpty()
            if (title.isEmpty()) throw SourceException.InvalidSchema("A download has no title")
            val grouped = item["uriGroups"] as? JsonArray
            val rawUris = buildList {
                (item["uris"] as? JsonArray)?.forEach { add(it) }
                grouped?.forEach { group ->
                    (group as? JsonArray)?.forEach { add(it) }
                }
            }
            if (rawUris.isEmpty()) throw SourceException.InvalidSchema("A download has no URIs")
            val uris = rawUris.map { uriElement ->
                val uri = uriElement.jsonPrimitive.contentOrNull?.trim().orEmpty()
                if (!magnet.matches(uri) && !torrentUrl.matches(uri)) {
                    throw SourceException.InvalidSchema("URI is not a magnet or a torrent URL")
                }
                uri
            }.filter { seen.add(it) }
            if (uris.isEmpty()) return@mapNotNull null
            val steamAppId = item["steamAppId"]?.jsonPrimitive?.intOrNull
            if (item.containsKey("steamAppId") && (steamAppId == null || steamAppId <= 0)) {
                throw SourceException.InvalidSchema("steamAppId is not a positive integer")
            }
            ParsedCandidate(
                title = title,
                uris = uris,
                fileSize = item.string("fileSize"),
                uploadDate = item.string("uploadDate"),
                steamAppId = steamAppId,
            )
        }
    }

    private fun JsonObject.string(key: String): String? {
        val value = this[key] ?: return null
        return value.jsonPrimitive.contentOrNull
    }
}
