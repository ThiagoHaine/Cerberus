package app.gamenative.catalogue

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Ordered AppIDs from the public most-played charts endpoint (no API key). */
internal object SteamChartsParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseMostPlayed(body: String): List<Int> {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw CatalogueException.Incomplete(0)
        }
        val ranks = root["response"]?.jsonObject?.get("ranks")?.jsonArray.orEmpty()
        return ranks.mapNotNull { element ->
            element.jsonObject["appid"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        }
    }

    fun parseStoreItems(body: String, fetchedAt: Long, sourceUrl: String): List<CatalogueGame> {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw CatalogueException.Incomplete(0)
        }
        val items = root["response"]?.jsonObject?.get("store_items")?.jsonArray.orEmpty()
        return items.mapNotNull { element ->
            val item = element.jsonObject
            if (item["success"]?.jsonPrimitive?.intOrNull != 1) return@mapNotNull null
            val appId = item["appid"]?.jsonPrimitive?.intOrNull
                ?: item["id"]?.jsonPrimitive?.intOrNull
                ?: return@mapNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            if (!CatalogueProducts.acceptsTitle(name)) return@mapNotNull null
            val assets = item["assets"]?.jsonObject
            val format = assets?.get("asset_url_format")?.jsonPrimitive?.contentOrNull
            val header = assetUrl(format, assets?.get("header")?.jsonPrimitive?.contentOrNull)
                ?: cdnHeader(appId)
            val capsule = assetUrl(format, assets?.get("library_capsule")?.jsonPrimitive?.contentOrNull)
                ?: cdnLibrary(appId)
            val short = item["basic_info"]?.jsonObject
                ?.get("short_description")
                ?.jsonPrimitive
                ?.contentOrNull
                .orEmpty()
            CatalogueGame(
                appId = appId,
                name = name,
                searchName = CatalogueText.fold(name),
                shortDescription = short,
                description = "",
                headerUrl = header,
                capsuleUrl = capsule,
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
    }

    private fun assetUrl(format: String?, file: String?): String? {
        if (format.isNullOrBlank() || file.isNullOrBlank()) return null
        val path = format.replace("\${FILENAME}", file)
        return "$ASSET_HOST/$path"
    }

    private fun cdnHeader(appId: Int) =
        "$ASSET_HOST/steam/apps/$appId/header.jpg"

    private fun cdnLibrary(appId: Int) =
        "$ASSET_HOST/steam/apps/$appId/library_600x900.jpg"

    private const val ASSET_HOST = "https://shared.akamai.steamstatic.com/store_item_assets"
}
