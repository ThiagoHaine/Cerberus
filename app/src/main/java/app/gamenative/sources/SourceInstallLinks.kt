package app.gamenative.sources

import android.net.Uri
import java.net.URLDecoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Links de instalação de fonte. O Cerberus aceita o mesmo caminho usado pelos
 * índices compatíveis (`install-source?urls=`) nos esquemas `cerberus` e
 * `hydralauncher`, sem se anunciar como outro aplicativo.
 *
 * `urls` pode ser uma URL, um array JSON (o formato dos botões públicos),
 * várias ocorrências do parâmetro, ou uma lista separada por vírgula.
 * O Android já decodifica o parâmetro uma vez; um segundo decode só entra
 * quando o valor ainda está percent-encoded.
 */
object SourceInstallLinks {
    private val pendingState = MutableStateFlow<List<String>?>(null)
    val pending: StateFlow<List<String>?> = pendingState.asStateFlow()

    fun offer(urls: List<String>) {
        pendingState.value = urls
    }

    fun clear() {
        pendingState.value = null
    }

    fun from(uri: Uri?): List<String>? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "cerberus" && scheme != "hydralauncher") return null
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path?.trim('/')?.lowercase().orEmpty()
        if (host != "install-source" && path != "install-source") return null
        val params = uri.getQueryParameters("urls")
        if (params.isEmpty()) return emptyList()
        return params.flatMap(::decodeEntry).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun decodeEntry(raw: String): List<String> {
        val decodedAgain = runCatching { URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
        val candidates = listOf(raw.trim(), decodedAgain.trim()).distinct()
        for (value in candidates) {
            if (!value.startsWith("[")) continue
            val array = runCatching { Json.parseToJsonElement(value) as? JsonArray }.getOrNull() ?: continue
            return array.mapNotNull { element ->
                runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()
            }
        }
        val single = candidates.first()
        val pieces = single.split(',')
        if (pieces.size > 1 && pieces.all { piece ->
                val trimmed = piece.trim()
                trimmed.startsWith("https://") || trimmed.startsWith("http://")
            }
        ) {
            return pieces.map { it.trim() }
        }
        return listOf(single)
    }
}
