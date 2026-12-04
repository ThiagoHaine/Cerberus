package app.gamenative.catalogue

/**
 * Identidade de catálogo. Não é uma instalação e não abre a conta Steam.
 * O formato fica em [identity]: `steam:<appid>`.
 */
data class CatalogueGame(
    val appId: Int,
    val name: String,
    val searchName: String,
    val shortDescription: String,
    val description: String,
    val headerUrl: String?,
    val capsuleUrl: String?,
    val backgroundUrl: String?,
    val genres: List<String>,
    val screenshots: List<String>,
    val trailers: List<String>,
    val requirements: String,
    val sourceUrl: String,
    val fetchedAt: Long,
    val detailsFetched: Boolean = false,
) {
    val identity: String get() = "steam:$appId"
}

data class CataloguePage(
    val games: List<CatalogueGame>,
    val nextCursor: String?,
)

sealed class CatalogueException(message: String) : Exception(message) {
    class Unknown(val appId: Int) : CatalogueException("Steam has no public sheet for $appId")
    class Incomplete(val appId: Int) : CatalogueException("Steam sheet for $appId has no name")
    class Offline : CatalogueException("Catalogue is offline and this sheet is not cached")
    class RateLimited(val retryAfterMs: Long? = null) : CatalogueException("Steam asked the catalogue to slow down")
    class Http(val code: Int) : CatalogueException("Steam store returned HTTP $code")
}
