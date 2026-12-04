package app.gamenative.explore

import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CataloguePage
import app.gamenative.catalogue.CatalogueProducts
import app.gamenative.catalogue.CatalogueText
import app.gamenative.catalogue.SteamLanguages
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class SteamDiscovery(
    private val fetch: suspend (String) -> String,
    private val mostPlayed: suspend (String?) -> CataloguePage,
    private val search: SteamAdvancedSearch,
    private val cache: ExploreCacheRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val language: () -> String = SteamLanguages::code,
    private val country: () -> String = SteamLanguages::country,
) {
    suspend fun cached(): List<DiscoverySection> = DiscoveryLane.entries.mapNotNull { lane ->
        val body = cache.readStale(key(lane)) ?: return@mapNotNull null
        val games = decode(body)
        if (games.isEmpty()) null else DiscoverySection(lane, games)
    }

    suspend fun refresh(): List<DiscoverySection> {
        val featured = runCatching { featured() }.getOrNull()
        return DiscoveryLane.entries.mapNotNull { lane ->
            val games = runCatching { lane(lane, featured) }.getOrNull().orEmpty()
            if (games.isEmpty()) {
                null
            } else {
                cache.write(key(lane), encode(games))
                DiscoverySection(lane, games)
            }
        }
    }

    suspend fun page(lane: DiscoveryLane, start: Int): SteamSearchPage {
        val filters = when (lane) {
            DiscoveryLane.TRENDING -> ExploreFilters()
            DiscoveryLane.TOP_SELLERS -> ExploreFilters(sort = ExploreSort.TOP_SELLERS)
            DiscoveryLane.NEW_RELEASES -> ExploreFilters(sort = ExploreSort.RELEASE_DATE_DESC)
            DiscoveryLane.TOP_RATED -> ExploreFilters(sort = ExploreSort.TOP_RATED)
            DiscoveryLane.MOST_PLAYED -> return mostPlayedPage(start)
        }
        val query = SteamSearchQuery.from(filters, start, language(), country()).let { built ->
            if (lane == DiscoveryLane.TRENDING) built.copy(filter = "popularnew", sort = ExploreSort.RELEVANCE) else built
        }
        return search.page(query)
    }

    private suspend fun lane(lane: DiscoveryLane, featured: JsonObject?): List<CatalogueGame> = when (lane) {
        DiscoveryLane.TRENDING -> page(lane, 0).games
        DiscoveryLane.TOP_SELLERS -> featuredGames(featured, "top_sellers").ifEmpty { page(lane, 0).games }
        DiscoveryLane.NEW_RELEASES -> featuredGames(featured, "new_releases").ifEmpty { page(lane, 0).games }
        DiscoveryLane.TOP_RATED -> page(lane, 0).games
        DiscoveryLane.MOST_PLAYED -> mostPlayed(null).games
    }

    private suspend fun mostPlayedPage(start: Int): SteamSearchPage {
        val page = mostPlayed(start.toString())
        val next = page.nextCursor?.toIntOrNull()
        return SteamSearchPage(page.games, total = if (next == null) start + page.games.size else next + pageSizeGuess, start = start)
    }

    private suspend fun featured(): JsonObject {
        val languageCode = language()
        val countryCode = country()
        val url = "${SteamSearchQuery.STORE}/api/featuredcategories/?cc=$countryCode&l=$languageCode"
        val cached = cache.read(url, DISCOVERY_TTL_MS)
        val body = cached ?: fetch(url).also { cache.write(url, it) }
        return Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
    }

    private fun featuredGames(root: JsonObject?, name: String): List<CatalogueGame> {
        val items = root?.get(name)?.jsonObject?.get("items")?.jsonArray ?: return emptyList()
        return items.mapNotNull { element ->
            val item = element.jsonObject
            val appId = item["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val title = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf { CatalogueProducts.acceptsTitle(it) }
                ?: return@mapNotNull null
            if (item["windows_available"]?.jsonPrimitive?.contentOrNull == "false") return@mapNotNull null
            val header = item["header_image"]?.jsonPrimitive?.contentOrNull
            CatalogueGame(
                appId = appId,
                name = title,
                searchName = CatalogueText.fold(title),
                shortDescription = "",
                description = "",
                headerUrl = header,
                capsuleUrl = header,
                backgroundUrl = null,
                genres = emptyList(),
                screenshots = emptyList(),
                trailers = emptyList(),
                requirements = "",
                sourceUrl = "featuredcategories:$name",
                fetchedAt = clock(),
                detailsFetched = false,
            )
        }.distinctBy { it.appId }
    }

    private fun key(lane: DiscoveryLane) = "discovery:${lane.name}:${language()}"

    private fun encode(games: List<CatalogueGame>): String = buildJsonArray {
        games.forEach { game ->
            add(buildJsonObject {
                put("appId", game.appId)
                put("name", game.name)
                put("header", game.headerUrl)
            })
        }
    }.toString()

    private fun decode(body: String): List<CatalogueGame> = runCatching {
        val array = Json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
        array.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val appId = item["appId"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            CatalogueGame(
                appId = appId,
                name = name,
                searchName = CatalogueText.fold(name),
                shortDescription = "",
                description = "",
                headerUrl = item["header"]?.jsonPrimitive?.contentOrNull,
                capsuleUrl = null,
                backgroundUrl = null,
                genres = emptyList(),
                screenshots = emptyList(),
                trailers = emptyList(),
                requirements = "",
                sourceUrl = "explore-cache",
                fetchedAt = 0L,
                detailsFetched = false,
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        const val DISCOVERY_TTL_MS = 24L * 60L * 60L * 1000L
        private const val pageSizeGuess = 20
    }
}

internal class SteamTagCatalog(
    private val fetch: suspend (String) -> String,
    private val cache: ExploreCacheRepository,
) {
    suspend fun load(language: String): List<SteamTag> {
        val key = "tags:$language"
        cache.read(key, TAG_TTL_MS)?.let { decode(it) }?.takeIf { it.isNotEmpty() }?.let { return it }
        val fresh = runCatching { fetch(url(language)) }.getOrNull()
            ?: return cache.readStale(key)?.let { decode(it) }.orEmpty()
        val tags = decode(fresh)
        if (tags.isNotEmpty()) cache.write(key, fresh)
        return tags.ifEmpty { cache.readStale(key)?.let { decode(it) }.orEmpty() }
    }

    fun url(language: String): String = "${SteamSearchQuery.STORE}/tagdata/populartags/$language"

    private fun decode(body: String): List<SteamTag> = runCatching {
        Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonArray.mapNotNull { element ->
            val item = element.jsonObject
            val id = item["tagid"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) null else SteamTag(id, name)
        }
    }.getOrDefault(emptyList())

    companion object {
        const val TAG_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
