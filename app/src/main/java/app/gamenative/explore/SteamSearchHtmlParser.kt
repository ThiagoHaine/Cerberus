package app.gamenative.explore

import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CatalogueProducts
import app.gamenative.catalogue.CatalogueText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

data class SteamSearchPage(
    val games: List<CatalogueGame>,
    val total: Int,
    val start: Int,
)

/**
 * A pesquisa avançada devolve JSON com um fragmento HTML.
 * O parser fica isolado: o restante do app só vê [CatalogueGame].
 */
internal object SteamSearchHtmlParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String, fetchedAt: Long, sourceUrl: String): SteamSearchPage {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw CatalogueException.Incomplete(0)
        }
        val success = root["success"]?.jsonPrimitive?.intOrNull
        if (success != 1) throw CatalogueException.Incomplete(0)
        val total = root["total_count"]?.jsonPrimitive?.intOrNull ?: 0
        val start = root["start"]?.jsonPrimitive?.intOrNull ?: 0
        val html = root["results_html"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return SteamSearchPage(games(html, fetchedAt, sourceUrl), total, start)
    }

    fun games(html: String, fetchedAt: Long, sourceUrl: String): List<CatalogueGame> {
        if (html.isBlank()) return emptyList()
        val document = Jsoup.parse(html)
        return document.select("a.search_result_row").mapNotNull { row ->
            val appId = row.attr("data-ds-appid").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val name = row.selectFirst("span.title")?.text()?.trim().orEmpty()
            if (!CatalogueProducts.acceptsTitle(name)) return@mapNotNull null
            val image = row.selectFirst("img")?.attr("src")?.takeIf { it.startsWith("http") }
            CatalogueGame(
                appId = appId,
                name = name,
                searchName = CatalogueText.fold(name),
                shortDescription = "",
                description = "",
                headerUrl = image,
                capsuleUrl = image,
                backgroundUrl = null,
                genres = emptyList(),
                screenshots = emptyList(),
                trailers = emptyList(),
                requirements = "",
                sourceUrl = sourceUrl,
                fetchedAt = fetchedAt,
                detailsFetched = false,
            )
        }.distinctBy { it.appId }
    }
}
