package app.gamenative.explore

import app.gamenative.catalogue.CatalogueGame
import app.gamenative.install.CompatibilityState

enum class SourceFilterMode {
    ALL_CATALOG,
    ANY_ACTIVE_SOURCE,
    SELECTED_SOURCES,
}

enum class InstallationStatusFilter {
    ALL,
    INSTALLED,
    NOT_INSTALLED,
}

enum class LibraryStatusFilter {
    ALL,
    IN_LIBRARY,
    NOT_IN_LIBRARY,
}

enum class CompatibilityFilter {
    ALL,
    VERIFIED,
    UNTESTED,
    FAILED,
}

enum class PriceTypeFilter {
    ALL,
    FREE,
}

/**
 * Ordenações que a loja pública honra de verdade, mais as que só existem
 * quando o conjunto candidato já está inteiro no aparelho.
 */
enum class ExploreSort {
    RELEVANCE,
    TOP_SELLERS,
    TOP_RATED,
    RELEASE_DATE_DESC,
    NAME_ASC,
    NAME_DESC,
    DOWNLOAD_SIZE_ASC,
    DOWNLOAD_SIZE_DESC,
    SOURCE_ADDED_DESC,
}

enum class DiscoveryLane {
    TRENDING,
    TOP_SELLERS,
    MOST_PLAYED,
    NEW_RELEASES,
    TOP_RATED,
}

enum class ExploreStrategy {
    DISCOVERY,
    SIMPLE_TEXT,
    LOCAL,
    REMOTE,
    HYBRID,
}

data class ExploreFilters(
    val query: String = "",
    val optionKeys: Set<String> = emptySet(),
    val extraTagIds: Set<Int> = emptySet(),
    val sourceMode: SourceFilterMode = SourceFilterMode.ALL_CATALOG,
    val sourceIds: Set<Long> = emptySet(),
    val installationStatus: InstallationStatusFilter = InstallationStatusFilter.ALL,
    val libraryStatus: LibraryStatusFilter = LibraryStatusFilter.ALL,
    val compatibility: CompatibilityFilter = CompatibilityFilter.ALL,
    val maxDownloadSizeBytes: Long? = null,
    val price: PriceTypeFilter = PriceTypeFilter.ALL,
    val sort: ExploreSort = ExploreSort.RELEVANCE,
) {
    fun activeCount(): Int {
        var count = optionKeys.size + extraTagIds.size
        if (sourceMode == SourceFilterMode.ANY_ACTIVE_SOURCE) count += 1
        if (sourceMode == SourceFilterMode.SELECTED_SOURCES) count += sourceIds.size
        if (installationStatus != InstallationStatusFilter.ALL) count += 1
        if (libraryStatus != LibraryStatusFilter.ALL) count += 1
        if (compatibility != CompatibilityFilter.ALL) count += 1
        if (maxDownloadSizeBytes != null) count += 1
        if (price != PriceTypeFilter.ALL) count += 1
        return count
    }

    fun hasSteamFacet(): Boolean = optionKeys.isNotEmpty() || extraTagIds.isNotEmpty() || price != PriceTypeFilter.ALL

    fun hasLocalFacet(): Boolean =
        sourceMode != SourceFilterMode.ALL_CATALOG ||
            installationStatus != InstallationStatusFilter.ALL ||
            libraryStatus != LibraryStatusFilter.ALL ||
            compatibility != CompatibilityFilter.ALL ||
            maxDownloadSizeBytes != null

    fun encode(): String = listOf(
        optionKeys.sorted().joinToString(","),
        extraTagIds.sorted().joinToString(","),
        sourceMode.name,
        sourceIds.sorted().joinToString(","),
        installationStatus.name,
        libraryStatus.name,
        compatibility.name,
        maxDownloadSizeBytes?.toString().orEmpty(),
        price.name,
        sort.name,
    ).joinToString("|")

    companion object {
        fun decode(raw: String): ExploreFilters {
            val parts = raw.split("|")
            if (parts.size != 10) return ExploreFilters()
            return ExploreFilters(
                optionKeys = parts[0].csv().toSet(),
                extraTagIds = parts[1].csv().mapNotNull { it.toIntOrNull() }.toSet(),
                sourceMode = enumOr(parts[2], SourceFilterMode.ALL_CATALOG),
                sourceIds = parts[3].csv().mapNotNull { it.toLongOrNull() }.toSet(),
                installationStatus = enumOr(parts[4], InstallationStatusFilter.ALL),
                libraryStatus = enumOr(parts[5], LibraryStatusFilter.ALL),
                compatibility = enumOr(parts[6], CompatibilityFilter.ALL),
                maxDownloadSizeBytes = parts[7].toLongOrNull(),
                price = enumOr(parts[8], PriceTypeFilter.ALL),
                sort = enumOr(parts[9], ExploreSort.RELEVANCE),
            )
        }

        private fun String.csv(): List<String> = if (isEmpty()) emptyList() else split(",")

        private inline fun <reified T : Enum<T>> enumOr(raw: String, fallback: T): T =
            enumValues<T>().firstOrNull { it.name == raw } ?: fallback
    }
}

/** Entrada compacta já associada por AppID. Várias fontes do mesmo jogo viram uma linha. */
data class SourceLink(
    val appId: Int,
    val title: String,
    val sizeBytes: Long?,
    val publishedAt: Long?,
)

data class LibraryFact(
    val appId: Int,
    val title: String,
    val installed: Boolean,
    val compatibility: CompatibilityState?,
)

data class DiscoverySection(
    val lane: DiscoveryLane,
    val games: List<CatalogueGame>,
)

data class ExploreSession(
    val seen: MutableSet<Int> = linkedSetOf(),
    val pending: ArrayDeque<CatalogueGame> = ArrayDeque(),
    var remoteStart: Int = 0,
    var remoteExhausted: Boolean = false,
    var simpleCursor: String? = null,
    var localOffset: Int = 0,
    var localRanked: List<SourceLink>? = null,
    var announcedTotal: Int? = null,
) {
    fun clear() {
        seen.clear()
        pending.clear()
        remoteStart = 0
        remoteExhausted = false
        simpleCursor = null
        localOffset = 0
        localRanked = null
        announcedTotal = null
    }
}

data class ExploreOutcome(
    val games: List<CatalogueGame>,
    val hasMore: Boolean,
    val partial: Boolean,
    val offline: Boolean,
    val sourcesMissing: Boolean,
    val total: Int?,
    val strategy: ExploreStrategy,
)

sealed class ExploreChip {
    data class Option(val key: String) : ExploreChip()
    data class Tag(val id: Int) : ExploreChip()
    data class Source(val id: Long) : ExploreChip()
    data object AnySource : ExploreChip()
    data object Install : ExploreChip()
    data object Library : ExploreChip()
    data object Compatibility : ExploreChip()
    data object Size : ExploreChip()
    data object Price : ExploreChip()
}
