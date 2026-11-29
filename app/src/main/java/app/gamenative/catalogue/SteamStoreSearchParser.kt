package app.gamenative.catalogue

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One public store-search response. It carries names and AppIDs, not the full sheet.
 * GET /api/storesearch does not use an API key.
 */
internal data class StoreSearchPage(
    val games: List<CatalogueGame>,
    val rawCount: Int,
)

internal object SteamStoreSearchParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String, fetchedAt: Long, sourceUrl: String): StoreSearchPage {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw CatalogueException.Incomplete(0)
        }
        val items = root["items"]?.jsonArray ?: return StoreSearchPage(emptyList(), 0)
        val games = items.mapNotNull { element ->
            val item = element.jsonObject
            val type = item["type"]?.jsonPrimitive?.contentOrNull
            if (!CatalogueProducts.acceptsStoreType(type)) return@mapNotNull null
            val appId = item["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!CatalogueProducts.acceptsTitle(name)) return@mapNotNull null
            CatalogueGame(
                appId = appId,
                name = name,
                searchName = CatalogueText.fold(name),
                shortDescription = "",
                description = "",
                headerUrl = item["tiny_image"]?.jsonPrimitive?.contentOrNull,
                capsuleUrl = null,
                backgroundUrl = null,
                genres = emptyList(),
                screenshots = emptyList(),
                trailers = emptyList(),
                requirements = "",
                sourceUrl = sourceUrl,
                fetchedAt = fetchedAt,
                detailsFetched = false,
            )
        }
        return StoreSearchPage(games, items.size)
    }
}
