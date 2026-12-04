package app.gamenative.explore

import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.SteamLanguages
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

internal class SteamAdvancedSearch(
    private val fetch: suspend (String) -> String,
    private val cache: ExploreCacheRepository? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val language: () -> String = SteamLanguages::code,
    private val country: () -> String = SteamLanguages::country,
) {
    suspend fun page(filters: ExploreFilters, start: Int): SteamSearchPage {
        val query = SteamSearchQuery.from(filters, start, language(), country())
        return page(query)
    }

    suspend fun page(query: SteamSearchQuery): SteamSearchPage {
        val url = query.url()
        cache?.read(url, SEARCH_TTL_MS)?.let { cached ->
            return runCatching { SteamSearchHtmlParser.parse(cached, clock(), url) }.getOrElse {
                cache.delete(url)
                throw it
            }
        }
        val body = fetchResilient(url)
        val parsed = SteamSearchHtmlParser.parse(body, clock(), url)
        cache?.write(url, body)
        return parsed
    }

    private suspend fun fetchResilient(url: String): String {
        var attempt = 0
        while (true) {
            try {
                return fetchRate(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (rate: CatalogueException.RateLimited) {
                throw rate
            } catch (http: CatalogueException.Http) {
                if (http.code in 500..599 && attempt == 0) {
                    attempt++
                    delay(1_000)
                    continue
                }
                throw http
            } catch (io: IOException) {
                if (attempt == 0) {
                    attempt++
                    delay(1_000)
                    continue
                }
                throw io
            }
        }
    }

    private suspend fun fetchRate(url: String): String {
        try {
            return fetch(url)
        } catch (rate: CatalogueException.RateLimited) {
            val wait = rate.retryAfterMs
            if (wait != null && wait in 1..MAX_RETRY_WAIT_MS) {
                delay(wait)
                return fetch(url)
            }
            throw rate
        }
    }

    companion object {
        const val SEARCH_TTL_MS = 30L * 60L * 1000L
        private const val MAX_RETRY_WAIT_MS = 8_000L
    }
}
