package app.gamenative.catalogue

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Cliente da ficha pública da loja Steam.
 *
 * Termos consultados em https://steamcommunity.com/dev/apiterms (Steam Web API Terms of Use):
 * a chave de API, quando existe, é pessoal e não pode ser compartilhada; o uso não pode
 * prejudicar a Valve nem os assinantes. `appdetails`, `storesearch`, charts e GetItems
 * usados aqui não exigem chave. O Cerberus guarda a ficha no aparelho para a busca do
 * próprio usuário e não republica um catálogo. O intervalo mínimo entre chamadas evita
 * rajadas. Não há chave no código.
 */
internal class SteamStoreClient(
    private val http: OkHttpClient = defaultClient(),
    private val baseUrl: String = DEFAULT_BASE,
    private val apiBaseUrl: String = DEFAULT_API_BASE,
    private val minIntervalMs: Long = 1_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val gate = Mutex()
    private var lastRequestAt = 0L

    fun sourceUrl(appId: Int, language: String = SteamLanguages.code()): String =
        "$baseUrl/api/appdetails?appids=$appId&l=$language"

    fun searchUrl(term: String, start: Int, language: String = SteamLanguages.code()): String {
        val encoded = java.net.URLEncoder.encode(term, Charsets.UTF_8.name())
        return "$baseUrl/api/storesearch/?term=$encoded&l=$language&cc=US&start=$start"
    }

    fun mostPlayedUrl(): String = "$apiBaseUrl/ISteamChartsService/GetMostPlayedGames/v1/"

    fun storeItemsUrl(appIds: List<Int>, language: String = SteamLanguages.code()): String {
        val input = buildJsonObject {
            putJsonArray("ids") {
                appIds.forEach { id ->
                    add(buildJsonObject { put("appid", id) })
                }
            }
            putJsonObject("context") {
                put("language", language)
                put("country_code", "US")
            }
            putJsonObject("data_request") {
                put("include_basic_info", true)
                put("include_assets", true)
            }
        }.toString()
        return apiBaseUrl.toHttpUrl()
            .newBuilder()
            .addPathSegments("IStoreBrowseService/GetItems/v1/")
            .addQueryParameter("input_json", input)
            .build()
            .toString()
    }

    suspend fun fetchAppDetails(appId: Int, language: String = SteamLanguages.code()): String =
        get(sourceUrl(appId, language))

    suspend fun fetchStoreSearch(term: String, start: Int): String = get(searchUrl(term, start))

    suspend fun fetchMostPlayed(): String = get(mostPlayedUrl())

    suspend fun fetchStoreItems(appIds: List<Int>, language: String = SteamLanguages.code()): String {
        if (appIds.isEmpty()) return """{"response":{"store_items":[]}}"""
        return get(storeItemsUrl(appIds, language))
    }

    /** Documento público já montado pelo Explorar. O intervalo mínimo continua valendo. */
    internal suspend fun fetch(url: String): String = get(url)

    private suspend fun get(url: String): String {
        gate.withLock {
            val wait = minIntervalMs - (clock() - lastRequestAt)
            if (wait > 0) delay(wait)
            lastRequestAt = clock()
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        return withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    when (response.code) {
                        429 -> throw CatalogueException.RateLimited(retryAfterMillis(response.header("Retry-After")))
                        in 200..299 -> response.body?.string().orEmpty()
                        else -> throw CatalogueException.Http(response.code)
                    }
                }
            } catch (cancelled: CatalogueException) {
                throw cancelled
            } catch (io: IOException) {
                throw io
            }
        }
    }

    private fun retryAfterMillis(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        return seconds.coerceAtLeast(0) * 1_000
    }

    companion object {
        const val DEFAULT_BASE = "https://store.steampowered.com"
        const val DEFAULT_API_BASE = "https://api.steampowered.com"
        const val USER_AGENT = "Cerberus/0.1.0"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
