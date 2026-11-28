package app.gamenative.catalogue

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Lê o JSON público de `store.steampowered.com/api/appdetails`.
 * O corpo fica na memória da chamada. A ficha persistida é o texto já limpo.
 */
internal object SteamAppDetailsParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(appId: Int, body: String, fetchedAt: Long, sourceUrl: String): CatalogueGame {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw CatalogueException.Incomplete(appId)
        }
        val sheet = root[appId.toString()]?.asObject() ?: throw CatalogueException.Unknown(appId)
        if (sheet["success"]?.jsonPrimitive?.booleanOrNull != true) {
            throw CatalogueException.Unknown(appId)
        }
        val data = sheet["data"]?.asObject() ?: throw CatalogueException.Incomplete(appId)
        val reportedId = data["steam_appid"]?.jsonPrimitive?.intOrNull
        if (reportedId != null && reportedId != appId) {
            throw CatalogueException.Incomplete(appId)
        }
        val name = data.string("name")?.takeIf { it.isNotBlank() }
            ?: throw CatalogueException.Incomplete(appId)
        val screenshots = data["screenshots"].asArray().mapNotNull { shot ->
            shot.asObject()?.string("path_full") ?: shot.asObject()?.string("path_thumbnail")
        }
        val trailers = data["movies"].asArray().mapNotNull { movie ->
            val node = movie.asObject() ?: return@mapNotNull null
            node["mp4"].asObject()?.string("max")
                ?: node["webm"].asObject()?.string("max")
                ?: node["mp4"].asObject()?.string("480")
        }
        val requirements = listOf("minimum", "recommended").mapNotNull { key ->
            data["pc_requirements"].asObject()?.string(key)?.let(CatalogueText::stripHtml)?.takeIf { it.isNotEmpty() }
        }.joinToString("\n\n")
        return CatalogueGame(
            appId = appId,
            name = name,
            searchName = CatalogueText.fold(name),
            shortDescription = CatalogueText.stripHtml(data.string("short_description").orEmpty()),
            description = CatalogueText.stripHtml(data.string("detailed_description").orEmpty()),
            headerUrl = data.string("header_image"),
            capsuleUrl = data.string("capsule_imagev5") ?: data.string("capsule_image"),
            backgroundUrl = data.string("background_raw") ?: data.string("background"),
            genres = data["genres"].asArray().mapNotNull { it.asObject()?.string("description") },
            screenshots = screenshots,
            trailers = trailers,
            requirements = requirements,
            sourceUrl = sourceUrl,
            fetchedAt = fetchedAt,
        )
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun kotlinx.serialization.json.JsonElement?.asObject(): JsonObject? = this as? JsonObject

    private fun kotlinx.serialization.json.JsonElement?.asArray(): JsonArray =
        this as? JsonArray ?: JsonArray(emptyList())
}
