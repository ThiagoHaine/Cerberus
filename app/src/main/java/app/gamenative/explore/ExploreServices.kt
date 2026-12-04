package app.gamenative.explore

import android.content.Context
import app.gamenative.catalogue.CatalogueRepository
import app.gamenative.install.CompatibilityState
import app.gamenative.install.InstallJournal
import app.gamenative.install.InstallState
import app.gamenative.library.LibraryGame
import app.gamenative.sources.SourceRepository
import app.gamenative.sources.db.SourceSteamLink
import java.io.File

internal class ExploreServices(
    val catalogue: CatalogueRepository,
    val sources: SourceRepository,
    val cache: ExploreCacheRepository,
    val engine: ExploreSearchEngine,
    val discovery: SteamDiscovery,
    val tags: SteamTagCatalog,
) {
    companion object {
        fun get(context: Context): ExploreServices {
            val catalogue = CatalogueRepository.get(context)
            val sources = SourceRepository.create(context)
            val cache = ExploreCacheRepository.get(context)
            val fetch: suspend (String) -> String = { url -> catalogue.fetchStoreDocument(url) }
            val search = SteamAdvancedSearch(fetch = fetch, cache = cache)
            val engine = ExploreSearchEngine(
                simpleSearch = { query, cursor -> catalogue.search(query, cursor) },
                remotePage = { filters, start -> search.page(filters, start) },
                linksFor = { ids -> sources.steamLinks(ids).mapNotNull { it.toLink() } },
                cachedGame = { appId -> catalogue.peek(appId) },
            )
            val discovery = SteamDiscovery(
                fetch = fetch,
                mostPlayed = { cursor -> catalogue.mostPlayed(cursor) },
                search = search,
                cache = cache,
            )
            return ExploreServices(catalogue, sources, cache, engine, discovery, SteamTagCatalog(fetch, cache))
        }
    }
}

internal fun SourceSteamLink.toLink(): SourceLink? {
    val appId = catalogueIdentity.removePrefix("steam:").toIntOrNull() ?: return null
    return SourceLink(
        appId = appId,
        title = title,
        sizeBytes = ByteSizes.parse(fileSize),
        publishedAt = ByteSizes.publishedAt(uploadDate),
    )
}

internal fun libraryFacts(games: List<LibraryGame>): List<LibraryFact> = games.mapNotNull { game ->
    val identity = game.catalogueIdentity ?: game.id
    val appId = identity.removePrefix("steam:").toIntOrNull() ?: return@mapNotNull null
    val folder = game.folder?.let(::File)?.takeIf { it.isDirectory }
    val compatibility = folder?.let { InstallJournal.read(it)?.compatibility }
    LibraryFact(
        appId = appId,
        title = game.title,
        installed = game.installState == InstallState.READY.name,
        compatibility = compatibility ?: if (folder != null) CompatibilityState.UNTESTED else null,
    )
}
