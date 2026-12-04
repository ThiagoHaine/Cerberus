package app.gamenative.explore

import okhttp3.HttpUrl.Companion.toHttpUrl

data class SteamSearchQuery(
    val term: String = "",
    val tags: Set<Int> = emptySet(),
    val category3: Set<Int> = emptySet(),
    val controllerSupport: Int? = null,
    val supportedLanguage: String? = null,
    val freeOnly: Boolean = false,
    val sort: ExploreSort = ExploreSort.RELEVANCE,
    val filter: String? = null,
    val start: Int = 0,
    val language: String = "english",
    val country: String = "US",
) {
    fun url(): String {
        val builder = "$STORE/search/results/".toHttpUrl().newBuilder()
            .addQueryParameter("json", "1")
            .addQueryParameter("infinite", "1")
            .addQueryParameter("ndl", "1")
            .addQueryParameter("category1", "998")
            .addQueryParameter("os", "win")
            .addQueryParameter("l", language)
            .addQueryParameter("cc", country)
            .addQueryParameter("start", start.coerceAtLeast(0).toString())
            .addQueryParameter("count", PAGE.toString())
        if (term.isNotBlank()) builder.addQueryParameter("term", term.trim())
        if (tags.isNotEmpty()) builder.addQueryParameter("tags", tags.sorted().joinToString(","))
        if (category3.isNotEmpty()) builder.addQueryParameter("category3", category3.sorted().joinToString(","))
        controllerSupport?.let { builder.addQueryParameter("controllersupport", it.toString()) }
        supportedLanguage?.let { builder.addQueryParameter("supportedlang", it) }
        if (freeOnly) builder.addQueryParameter("maxprice", "free")
        filter?.let { builder.addQueryParameter("filter", it) }
        when (sort) {
            ExploreSort.TOP_SELLERS -> builder.addQueryParameter("filter", "topsellers")
            ExploreSort.TOP_RATED -> builder.addQueryParameter("sort_by", "Reviews_DESC")
            ExploreSort.RELEASE_DATE_DESC -> builder.addQueryParameter("sort_by", "Released_DESC")
            ExploreSort.NAME_ASC -> builder.addQueryParameter("sort_by", "Name_ASC")
            else -> Unit
        }
        return builder.build().toString()
    }

    companion object {
        const val STORE = "https://store.steampowered.com"
        const val PAGE = 25

        fun from(filters: ExploreFilters, start: Int, language: String, country: String): SteamSearchQuery {
            val selected = filters.optionKeys.mapNotNull { ExploreCatalog.find(it) }
            val tags = selected.flatMap { it.tags }.toSet() + filters.extraTagIds
            val categories = selected.flatMap { it.category3 }.toSet()
            val controller = selected.mapNotNull { it.controllerSupport }.minOrNull()
            val languageCode = selected.mapNotNull { it.language }.firstOrNull()
            return SteamSearchQuery(
                term = filters.query,
                tags = tags,
                category3 = categories,
                controllerSupport = controller,
                supportedLanguage = languageCode,
                freeOnly = filters.price == PriceTypeFilter.FREE || selected.any { it.price == PriceTypeFilter.FREE },
                sort = filters.sort,
                start = start,
                language = language,
                country = country,
            )
        }
    }
}
