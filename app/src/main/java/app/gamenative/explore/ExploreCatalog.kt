package app.gamenative.explore

import androidx.annotation.StringRes
import app.gamenative.R

enum class ExploreGroup {
    GENRE,
    STYLE,
    MODE,
    FEATURE,
}

/**
 * Filtros cujo identificador foi lido da loja pública.
 * Gêneros e características são tags. Modos objetivos são `category3`.
 * Controle completo é `controllersupport`. Idioma é `supportedlang`, sem separar áudio e legendas.
 */
data class ExploreOption(
    val key: String,
    val group: ExploreGroup,
    @StringRes val label: Int,
    val tags: Set<Int> = emptySet(),
    val category3: Set<Int> = emptySet(),
    val controllerSupport: Int? = null,
    val language: String? = null,
    val price: PriceTypeFilter? = null,
)

object ExploreCatalog {
    val options: List<ExploreOption> = listOf(
        option("genre.action", ExploreGroup.GENRE, R.string.genre_action, tags = setOf(19)),
        option("genre.adventure", ExploreGroup.GENRE, R.string.genre_adventure, tags = setOf(21)),
        option("genre.rpg", ExploreGroup.GENRE, R.string.genre_rpg, tags = setOf(122)),
        option("genre.strategy", ExploreGroup.GENRE, R.string.genre_strategy, tags = setOf(9)),
        option("genre.simulation", ExploreGroup.GENRE, R.string.genre_simulation, tags = setOf(599)),
        option("genre.racing", ExploreGroup.GENRE, R.string.genre_racing, tags = setOf(699)),
        option("genre.sports", ExploreGroup.GENRE, R.string.genre_sports, tags = setOf(701)),
        option("genre.horror", ExploreGroup.GENRE, R.string.explore_genre_horror, tags = setOf(1667)),
        option("genre.survival", ExploreGroup.GENRE, R.string.explore_genre_survival, tags = setOf(1662)),
        option("genre.platform", ExploreGroup.GENRE, R.string.explore_genre_platform, tags = setOf(1625)),
        option("genre.metroidvania", ExploreGroup.GENRE, R.string.explore_genre_metroidvania, tags = setOf(1628)),
        option("genre.roguelike", ExploreGroup.GENRE, R.string.explore_genre_roguelike, tags = setOf(1716)),
        option("genre.roguelite", ExploreGroup.GENRE, R.string.explore_genre_roguelite, tags = setOf(3959)),
        option("genre.indie", ExploreGroup.GENRE, R.string.genre_indie, tags = setOf(492)),
        option("genre.casual", ExploreGroup.GENRE, R.string.genre_casual, tags = setOf(597)),
        option("genre.puzzle", ExploreGroup.GENRE, R.string.explore_genre_puzzle, tags = setOf(1664)),
        option("genre.fighting", ExploreGroup.GENRE, R.string.explore_genre_fighting, tags = setOf(1743)),
        option("genre.shooter", ExploreGroup.GENRE, R.string.explore_genre_shooter, tags = setOf(1774)),
        option("genre.sandbox", ExploreGroup.GENRE, R.string.explore_genre_sandbox, tags = setOf(3810)),
        option("style.2d", ExploreGroup.STYLE, R.string.explore_style_2d, tags = setOf(3871)),
        option("style.3d", ExploreGroup.STYLE, R.string.explore_style_3d, tags = setOf(4191)),
        option("style.pixel", ExploreGroup.STYLE, R.string.explore_style_pixel, tags = setOf(3964)),
        option("style.open", ExploreGroup.STYLE, R.string.explore_style_open, tags = setOf(1695)),
        option("style.fps", ExploreGroup.STYLE, R.string.explore_style_first, tags = setOf(3839)),
        option("style.tps", ExploreGroup.STYLE, R.string.explore_style_third, tags = setOf(1697)),
        option("style.iso", ExploreGroup.STYLE, R.string.explore_style_iso, tags = setOf(5851)),
        option("style.top", ExploreGroup.STYLE, R.string.explore_style_top, tags = setOf(4791)),
        option("style.fantasy", ExploreGroup.STYLE, R.string.explore_style_fantasy, tags = setOf(1684)),
        option("style.scifi", ExploreGroup.STYLE, R.string.explore_style_scifi, tags = setOf(3942)),
        option("style.medieval", ExploreGroup.STYLE, R.string.explore_style_medieval, tags = setOf(4172)),
        option("style.anime", ExploreGroup.STYLE, R.string.explore_style_anime, tags = setOf(4085)),
        option("style.base", ExploreGroup.STYLE, R.string.explore_style_base, tags = setOf(7332)),
        option("style.craft", ExploreGroup.STYLE, R.string.explore_style_craft, tags = setOf(1702)),
        option("style.explore", ExploreGroup.STYLE, R.string.explore_style_explore, tags = setOf(3834)),
        option("style.story", ExploreGroup.STYLE, R.string.explore_style_story, tags = setOf(1742)),
        option("style.turn", ExploreGroup.STYLE, R.string.explore_style_turn, tags = setOf(1677)),
        option("style.realtime", ExploreGroup.STYLE, R.string.explore_style_realtime, tags = setOf(4161)),
        option("style.hard", ExploreGroup.STYLE, R.string.explore_style_hard, tags = setOf(4026)),
        option("style.relax", ExploreGroup.STYLE, R.string.explore_style_relax, tags = setOf(1654)),
        option("mode.single", ExploreGroup.MODE, R.string.explore_mode_single, category3 = setOf(2)),
        option("mode.multi", ExploreGroup.MODE, R.string.explore_mode_multi, category3 = setOf(1)),
        option("mode.coop", ExploreGroup.MODE, R.string.explore_mode_coop, category3 = setOf(9)),
        option("mode.coop.local", ExploreGroup.MODE, R.string.explore_mode_coop_local, category3 = setOf(39)),
        option("mode.coop.online", ExploreGroup.MODE, R.string.explore_mode_coop_online, category3 = setOf(38)),
        option("mode.pvp", ExploreGroup.MODE, R.string.explore_mode_pvp, category3 = setOf(49)),
        option("mode.local", ExploreGroup.MODE, R.string.explore_mode_local, tags = setOf(7368)),
        option("mode.split", ExploreGroup.MODE, R.string.explore_mode_split, category3 = setOf(24)),
        option("feature.controller", ExploreGroup.FEATURE, R.string.explore_feature_controller, tags = setOf(7481)),
        option("feature.controller.full", ExploreGroup.FEATURE, R.string.explore_feature_controller_full, controllerSupport = 28),
        option("feature.lang.ptbr", ExploreGroup.FEATURE, R.string.explore_feature_lang_ptbr, language = "brazilian"),
        option("feature.free", ExploreGroup.FEATURE, R.string.explore_feature_free, price = PriceTypeFilter.FREE),
    )

    private val byKey = options.associateBy { it.key }
    val presetTagIds: Set<Int> = options.flatMap { it.tags }.toSet()

    fun find(key: String): ExploreOption? = byKey[key]

    fun of(group: ExploreGroup): List<ExploreOption> = options.filter { it.group == group }

    private fun option(
        key: String,
        group: ExploreGroup,
        label: Int,
        tags: Set<Int> = emptySet(),
        category3: Set<Int> = emptySet(),
        controllerSupport: Int? = null,
        language: String? = null,
        price: PriceTypeFilter? = null,
    ) = ExploreOption(key, group, label, tags, category3, controllerSupport, language, price)
}

data class SteamTag(val id: Int, val name: String)

object ExploreQueryPlanner {
        private val remoteSorts = setOf(
            ExploreSort.TOP_SELLERS,
            ExploreSort.TOP_RATED,
            ExploreSort.RELEASE_DATE_DESC,
        )

    fun plan(filters: ExploreFilters): ExploreStrategy {
        val steam = filters.hasSteamFacet()
        val local = filters.hasLocalFacet()
        val text = filters.query.isNotBlank()
        val remoteSort = filters.sort in remoteSorts
        if (!steam && !local && !text && !remoteSort) return ExploreStrategy.DISCOVERY
        if (!steam && !local && text && filters.sort == ExploreSort.RELEVANCE) return ExploreStrategy.SIMPLE_TEXT
        if (local && !steam && !text && !remoteSort) return ExploreStrategy.LOCAL
        if (local) return ExploreStrategy.HYBRID
        return ExploreStrategy.REMOTE
    }

    fun sorts(filters: ExploreFilters): List<ExploreSort> = when (plan(filters.copy(sort = ExploreSort.RELEVANCE))) {
        ExploreStrategy.LOCAL -> listOf(
            ExploreSort.NAME_ASC,
            ExploreSort.NAME_DESC,
            ExploreSort.DOWNLOAD_SIZE_ASC,
            ExploreSort.DOWNLOAD_SIZE_DESC,
            ExploreSort.SOURCE_ADDED_DESC,
        )
        else -> listOf(
            ExploreSort.RELEVANCE,
            ExploreSort.TOP_SELLERS,
            ExploreSort.TOP_RATED,
            ExploreSort.RELEASE_DATE_DESC,
            ExploreSort.NAME_ASC,
        )
    }

    fun normalized(filters: ExploreFilters): ExploreFilters {
        val allowed = sorts(filters)
        return if (filters.sort in allowed) filters else filters.copy(sort = allowed.first())
    }
}
