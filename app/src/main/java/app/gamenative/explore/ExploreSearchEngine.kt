package app.gamenative.explore

import app.gamenative.catalogue.CatalogueException
import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CataloguePage
import app.gamenative.catalogue.CatalogueText
import app.gamenative.install.CompatibilityState
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

internal class ExploreSearchEngine(
    private val simpleSearch: suspend (String, String?) -> CataloguePage,
    private val remotePage: suspend (ExploreFilters, Int) -> SteamSearchPage,
    private val linksFor: suspend (Set<Long>) -> List<SourceLink>,
    private val cachedGame: suspend (Int) -> CatalogueGame?,
    private val pageSize: Int = SteamSearchQuery.PAGE,
    private val remoteBudget: Int = 5,
) {
    suspend fun load(
        filters: ExploreFilters,
        session: ExploreSession,
        reset: Boolean,
        activeSourceIds: Set<Long>,
        facts: List<LibraryFact>,
    ): ExploreOutcome {
        val normalized = ExploreQueryPlanner.normalized(filters)
        val strategy = ExploreQueryPlanner.plan(normalized)
        if (reset) session.clear()
        return when (strategy) {
            ExploreStrategy.DISCOVERY -> ExploreOutcome(emptyList(), false, false, false, false, null, strategy)
            ExploreStrategy.SIMPLE_TEXT -> simple(normalized, session, reset)
            ExploreStrategy.LOCAL -> local(normalized, session, reset, activeSourceIds, facts, offline = false)
            ExploreStrategy.REMOTE, ExploreStrategy.HYBRID -> remote(normalized, session, activeSourceIds, facts, strategy)
        }
    }

    private suspend fun simple(filters: ExploreFilters, session: ExploreSession, reset: Boolean): ExploreOutcome {
        val page = simpleSearch(filters.query, if (reset) null else session.simpleCursor)
        session.simpleCursor = page.nextCursor
        val games = page.games.filter { session.seen.add(it.appId) }
        return ExploreOutcome(
            games = games,
            hasMore = page.nextCursor != null,
            partial = false,
            offline = false,
            sourcesMissing = false,
            total = null,
            strategy = ExploreStrategy.SIMPLE_TEXT,
        )
    }

    private suspend fun local(
        filters: ExploreFilters,
        session: ExploreSession,
        reset: Boolean,
        activeSourceIds: Set<Long>,
        facts: List<LibraryFact>,
        offline: Boolean,
    ): ExploreOutcome {
        val ids = effectiveSourceIds(filters, activeSourceIds)
        if (needsSources(filters) && ids.isEmpty()) {
            return ExploreOutcome(emptyList(), false, false, offline, true, 0, ExploreStrategy.LOCAL)
        }
        if (reset || session.localRanked == null) {
            val factMap = facts.associateBy { it.appId }
            val pool = if (needsLinks(filters)) {
                SourceLinks.merge(linksFor(ids))
            } else {
                facts.map { fact -> SourceLink(fact.appId, fact.title, null, null) }
            }
            session.localRanked = sortLocal(
                pool.filter { link ->
                    val textOk = filters.query.isBlank() || CatalogueText.containsFoldedPhrase(link.title, filters.query)
                    textOk && accepts(link.appId, link, filters, factMap)
                },
                filters.sort,
            )
            session.localOffset = 0
        }
        val ranked = session.localRanked.orEmpty()
        val slice = ranked.drop(session.localOffset).take(pageSize)
        session.localOffset += slice.size
        val games = slice.map { present(it) }
        games.forEach { session.seen.add(it.appId) }
        return ExploreOutcome(
            games = games,
            hasMore = session.localOffset < ranked.size,
            partial = false,
            offline = offline,
            sourcesMissing = false,
            total = ranked.size,
            strategy = ExploreStrategy.LOCAL,
        )
    }

    private suspend fun remote(
        filters: ExploreFilters,
        session: ExploreSession,
        activeSourceIds: Set<Long>,
        facts: List<LibraryFact>,
        strategy: ExploreStrategy,
    ): ExploreOutcome {
        val ids = effectiveSourceIds(filters, activeSourceIds)
        if (needsSources(filters) && ids.isEmpty()) {
            return ExploreOutcome(emptyList(), false, false, false, true, null, strategy)
        }
        val factMap = facts.associateBy { it.appId }
        val links = if (needsLinks(filters)) SourceLinks.merge(linksFor(ids)).associateBy { it.appId } else emptyMap()
        return try {
            val collected = ArrayList<CatalogueGame>(pageSize)
            var fetched = 0
            while (collected.size < pageSize && fetched < remoteBudget && !session.remoteExhausted) {
                coroutineContext.ensureActive()
                drain(session, collected)
                if (collected.size >= pageSize || session.remoteExhausted) break
                val page = remotePage(filters, session.remoteStart)
                fetched++
                if (!filters.hasLocalFacet()) session.announcedTotal = page.total
                if (page.games.isEmpty()) {
                    session.remoteExhausted = true
                    break
                }
                session.remoteStart += SteamSearchQuery.PAGE
                if (page.total in 1..session.remoteStart) session.remoteExhausted = true
                for (game in page.games) {
                    if (!session.seen.add(game.appId)) continue
                    val link = links[game.appId]
                    if (!accepts(game.appId, link, filters, factMap)) continue
                    if (collected.size < pageSize) collected += game else session.pending.addLast(game)
                }
            }
            drain(session, collected)
            val partial = collected.isEmpty() && !session.remoteExhausted
            ExploreOutcome(
                games = collected,
                hasMore = !session.remoteExhausted || session.pending.isNotEmpty(),
                partial = partial,
                offline = false,
                sourcesMissing = false,
                total = if (filters.hasLocalFacet()) null else session.announcedTotal,
                strategy = strategy,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (offline: IOException) {
            if (filters.hasSteamFacet()) throw offline
            local(filters, session, reset = true, activeSourceIds, facts, offline = true)
        } catch (offline: CatalogueException.Offline) {
            if (filters.hasSteamFacet()) throw offline
            local(filters, session, reset = true, activeSourceIds, facts, offline = true)
        }
    }

    private fun drain(session: ExploreSession, collected: MutableList<CatalogueGame>) {
        while (collected.size < pageSize && session.pending.isNotEmpty()) {
            collected += session.pending.removeFirst()
        }
    }

    private suspend fun present(link: SourceLink): CatalogueGame {
        val cached = cachedGame(link.appId)
        if (cached != null && cached.name.isNotBlank()) return cached
        return CatalogueGame(
            appId = link.appId,
            name = link.title,
            searchName = CatalogueText.fold(link.title),
            shortDescription = "",
            description = "",
            headerUrl = null,
            capsuleUrl = null,
            backgroundUrl = null,
            genres = emptyList(),
            screenshots = emptyList(),
            trailers = emptyList(),
            requirements = "",
            sourceUrl = "source:${link.appId}",
            fetchedAt = 0L,
            detailsFetched = false,
        )
    }

    companion object {
        fun needsSources(filters: ExploreFilters): Boolean = filters.sourceMode != SourceFilterMode.ALL_CATALOG

        fun needsLinks(filters: ExploreFilters): Boolean =
            filters.sourceMode != SourceFilterMode.ALL_CATALOG || filters.maxDownloadSizeBytes != null

        fun effectiveSourceIds(filters: ExploreFilters, activeSourceIds: Set<Long>): Set<Long> = when (filters.sourceMode) {
            SourceFilterMode.ALL_CATALOG -> activeSourceIds
            SourceFilterMode.ANY_ACTIVE_SOURCE -> activeSourceIds
            SourceFilterMode.SELECTED_SOURCES -> filters.sourceIds.intersect(activeSourceIds)
        }

        fun accepts(appId: Int, link: SourceLink?, filters: ExploreFilters, facts: Map<Int, LibraryFact>): Boolean {
            val fact = facts[appId]
            when (filters.installationStatus) {
                InstallationStatusFilter.ALL -> Unit
                InstallationStatusFilter.INSTALLED -> if (fact?.installed != true) return false
                InstallationStatusFilter.NOT_INSTALLED -> if (fact?.installed == true) return false
            }
            when (filters.libraryStatus) {
                LibraryStatusFilter.ALL -> Unit
                LibraryStatusFilter.IN_LIBRARY -> if (fact == null) return false
                LibraryStatusFilter.NOT_IN_LIBRARY -> if (fact != null) return false
            }
            when (filters.compatibility) {
                CompatibilityFilter.ALL -> Unit
                CompatibilityFilter.VERIFIED -> if (fact?.compatibility != CompatibilityState.LAUNCH_VERIFIED) return false
                CompatibilityFilter.FAILED -> if (fact?.compatibility != CompatibilityState.LAUNCH_FAILED) return false
                CompatibilityFilter.UNTESTED -> if (fact?.compatibility != CompatibilityState.UNTESTED) return false
            }
            val limit = filters.maxDownloadSizeBytes
            if (limit != null) {
                val size = link?.sizeBytes ?: return false
                if (size > limit) return false
            }
            if (filters.sourceMode != SourceFilterMode.ALL_CATALOG && link == null) return false
            return true
        }

        fun sortLocal(links: List<SourceLink>, sort: ExploreSort): List<SourceLink> {
            val byName = compareBy<SourceLink> { CatalogueText.fold(it.title) }
            return when (sort) {
                ExploreSort.NAME_DESC -> links.sortedWith(byName.reversed())
                ExploreSort.DOWNLOAD_SIZE_ASC -> links.sortedWith(compareBy<SourceLink, Long?>(nullsLast()) { it.sizeBytes })
                ExploreSort.DOWNLOAD_SIZE_DESC -> links.sortedWith(compareByDescending<SourceLink, Long?>(nullsLast()) { it.sizeBytes })
                ExploreSort.SOURCE_ADDED_DESC -> links.sortedWith(compareByDescending<SourceLink, Long?>(nullsLast()) { it.publishedAt })
                else -> links.sortedWith(byName)
            }
        }
    }
}
