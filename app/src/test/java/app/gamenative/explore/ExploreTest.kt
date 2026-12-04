package app.gamenative.explore

import app.gamenative.catalogue.CatalogueGame
import app.gamenative.catalogue.CataloguePage
import app.gamenative.catalogue.CatalogueText
import app.gamenative.install.CompatibilityState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExploreTest {
    @Test
    fun plannerKeepsPlainTextOnTheExistingSearch() {
        assertEquals(ExploreStrategy.DISCOVERY, ExploreQueryPlanner.plan(ExploreFilters()))
        assertEquals(ExploreStrategy.SIMPLE_TEXT, ExploreQueryPlanner.plan(ExploreFilters(query = "stardew")))
        assertEquals(
            ExploreStrategy.REMOTE,
            ExploreQueryPlanner.plan(ExploreFilters(query = "stardew", optionKeys = setOf("genre.rpg"))),
        )
        assertEquals(
            ExploreStrategy.LOCAL,
            ExploreQueryPlanner.plan(ExploreFilters(sourceMode = SourceFilterMode.SELECTED_SOURCES, sourceIds = setOf(1))),
        )
        assertEquals(
            ExploreStrategy.HYBRID,
            ExploreQueryPlanner.plan(
                ExploreFilters(query = "stardew", sourceMode = SourceFilterMode.ANY_ACTIVE_SOURCE),
            ),
        )
        val sized = ExploreQueryPlanner.normalized(
            ExploreFilters(sort = ExploreSort.DOWNLOAD_SIZE_ASC),
        )
        assertEquals(ExploreSort.RELEVANCE, sized.sort)
    }

    @Test
    fun steamQuerySendsTagsOnceAndUsesOfficialCategories() {
        val filters = ExploreFilters(
            query = "stardew",
            optionKeys = setOf("genre.rpg", "style.2d", "mode.coop.local", "feature.controller.full", "feature.free"),
            extraTagIds = setOf(3964),
        )
        val url = SteamSearchQuery.from(filters, 25, "brazilian", "BR").url()
        assertTrue(url.contains("tags="))
        assertFalse(url.contains("tags=122&"))
        assertTrue(url.contains("122"))
        assertTrue(url.contains("3871"))
        assertTrue(url.contains("3964"))
        assertTrue(url.contains("category3=39"))
        assertTrue(url.contains("controllersupport=28"))
        assertTrue(url.contains("maxprice=free"))
        assertTrue(url.contains("start=25"))
        assertTrue(url.contains("l=brazilian"))
        assertTrue(url.contains("cc=BR"))
        assertFalse(url.contains("genre="))
    }

    @Test
    fun htmlParserReadsAppIdsAndDropsSoundtracks() {
        val body = """
            {"success":1,"total_count":2,"start":0,"results_html":"
              <a class=\"search_result_row\" data-ds-appid=\"413150\"><span class=\"title\">Stardew Valley</span><img src=\"https://example.test/stardew.jpg\"></a>
              <a class=\"search_result_row\" data-ds-appid=\"999\"><span class=\"title\">Stardew Soundtrack</span></a>
              <a class=\"search_result_row\" data-ds-appid=\"413150\"><span class=\"title\">Stardew Valley</span></a>
            "}
        """.trimIndent()
        val page = SteamSearchHtmlParser.parse(body, 10L, "https://example.test/search")
        assertEquals(listOf(413150), page.games.map { it.appId })
        assertEquals("Stardew Valley", page.games.single().name)
        assertEquals(2, page.total)
    }

    @Test
    fun byteSizesIgnoreUnknownAndParseRegionalNumbers() {
        assertEquals(1024L * 1024 * 1024, ByteSizes.parse("1 GB"))
        assertEquals((1.5 * 1024 * 1024).toLong(), ByteSizes.parse("1,5 MB"))
        assertNull(ByteSizes.parse("unknown"))
        assertNull(ByteSizes.parse(null))
        assertTrue(ByteSizes.publishedAt("2026-01-02")!! > 0)
    }

    @Test
    fun sourceMergeUsesOrAndTheSmallestKnownSize() {
        val merged = SourceLinks.merge(
            listOf(
                SourceLink(1, "Game", 2L * 1024 * 1024 * 1024, 10),
                SourceLink(1, "Game FitGirl", 500L * 1024 * 1024, 20),
                SourceLink(2, "Other", null, null),
            ),
        )
        assertEquals(listOf(1, 2), merged.map { it.appId })
        assertEquals(500L * 1024 * 1024, merged.first().sizeBytes)
        assertEquals(20L, merged.first().publishedAt)
        val facts = emptyMap<Int, LibraryFact>()
        val limit = ExploreFilters(maxDownloadSizeBytes = 1024L * 1024 * 1024)
        assertTrue(ExploreSearchEngine.accepts(1, merged.first(), limit, facts))
        assertFalse(ExploreSearchEngine.accepts(2, merged[1], limit, facts))
    }

    @Test
    fun unknownCompatibilityDoesNotCountAsVerified() {
        val filters = ExploreFilters(compatibility = CompatibilityFilter.VERIFIED)
        assertFalse(ExploreSearchEngine.accepts(1, null, filters, emptyMap()))
        val untested = LibraryFact(1, "Game", true, CompatibilityState.UNTESTED)
        assertFalse(ExploreSearchEngine.accepts(1, null, filters, mapOf(1 to untested)))
        val verified = untested.copy(compatibility = CompatibilityState.LAUNCH_VERIFIED)
        assertTrue(ExploreSearchEngine.accepts(1, null, filters, mapOf(1 to verified)))
    }

    @Test
    fun hybridPaginationContinuesPastEmptyPagesAndKeepsOverflow() = runBlocking {
        val remote = listOf(
            listOf(1, 2),
            listOf(3, 3),
            listOf(4, 5),
        )
        var calls = 0
        val links = listOf(SourceLink(3, "Three", null, null), SourceLink(4, "Four", null, null))
        val filters = ExploreFilters(optionKeys = setOf("genre.rpg"), sourceMode = SourceFilterMode.SELECTED_SOURCES, sourceIds = setOf(7))
        val session = ExploreSession()
        val search = engine(pageSize = 2, budget = 5, links = links) { _, _ ->
            val ids = remote[calls.coerceAtMost(remote.lastIndex)]
            calls++
            SteamSearchPage(ids.map { game(it) }, total = 200, start = 0)
        }
        val first = search.load(filters, session, true, setOf(7), emptyList())
        assertEquals(listOf(3, 4), first.games.map { it.appId })
        assertTrue(calls >= 3)
        assertTrue(first.hasMore)
        assertNull(first.total)
        val again = search.load(filters, session, false, setOf(7), emptyList())
        assertTrue(again.games.none { it.appId == 3 || it.appId == 4 })
    }

    @Test
    fun emptyRemotePagesStayPartialUntilTheBudgetIsSpent() = runBlocking {
        var calls = 0
        val engine = engine(pageSize = 2, budget = 2) { _, _ ->
            calls++
            SteamSearchPage(listOf(game(calls)), total = 100, start = 0)
        }
        val filters = ExploreFilters(optionKeys = setOf("genre.rpg"), sourceMode = SourceFilterMode.ANY_ACTIVE_SOURCE)
        val session = ExploreSession()
        val page = engine.load(filters, session, true, setOf(1), emptyList())
        assertTrue(page.games.isEmpty())
        assertTrue(page.partial)
        assertTrue(page.hasMore)
        assertFalse(page.sourcesMissing)
        assertEquals(2, calls)
    }

    @Test
    fun missingSelectedSourceDoesNotWidenToTheFullCatalogue() = runBlocking {
        var calls = 0
        val engine = engine { _, _ ->
            calls++
            SteamSearchPage(listOf(game(1)), total = 1, start = 0)
        }
        val page = engine.load(
            ExploreFilters(sourceMode = SourceFilterMode.SELECTED_SOURCES, sourceIds = setOf(9)),
            ExploreSession(),
            true,
            activeSourceIds = setOf(1),
            facts = emptyList(),
        )
        assertTrue(page.sourcesMissing)
        assertEquals(0, calls)
    }

    @Test
    fun cancellationAndSessionResetDropThePreviousPage() = runBlocking {
        val engine = engine { _, _ -> throw CancellationException("stopped") }
        val filters = ExploreFilters(optionKeys = setOf("genre.rpg"))
        val thrown = runCatching {
            engine.load(filters, ExploreSession(), true, emptySet(), emptyList())
        }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        val session = ExploreSession()
        session.pending.addLast(game(5))
        session.clear()
        assertTrue(session.pending.isEmpty())
    }

    @Test
    fun filtersRoundTripAndLocalLibrarySearchDoesNotNeedSteam() = runBlocking {
        val original = ExploreFilters(
            optionKeys = setOf("genre.rpg"),
            extraTagIds = setOf(3871),
            sourceMode = SourceFilterMode.SELECTED_SOURCES,
            sourceIds = setOf(4, 2),
            installationStatus = InstallationStatusFilter.NOT_INSTALLED,
            sort = ExploreSort.NAME_ASC,
        )
        assertEquals(original.optionKeys, ExploreFilters.decode(original.encode()).optionKeys)
        assertEquals(setOf(4L, 2L), ExploreFilters.decode(original.encode()).sourceIds)
        var calls = 0
        val engine = engine { _, _ ->
            calls++
            error("steam")
        }
        val facts = listOf(
            LibraryFact(8, "Zed", installed = false, compatibility = null),
            LibraryFact(2, "Able", installed = true, compatibility = CompatibilityState.UNTESTED),
        )
        val page = engine.load(
            ExploreFilters(libraryStatus = LibraryStatusFilter.IN_LIBRARY, installationStatus = InstallationStatusFilter.NOT_INSTALLED),
            ExploreSession(),
            true,
            emptySet(),
            facts,
        )
        assertEquals(0, calls)
        assertEquals(listOf(8), page.games.map { it.appId })
        assertEquals(1, page.total)
    }

    private fun engine(
        pageSize: Int = 25,
        budget: Int = 5,
        links: List<SourceLink> = emptyList(),
        remote: suspend (ExploreFilters, Int) -> SteamSearchPage,
    ) = ExploreSearchEngine(
        simpleSearch = { query, _ -> CataloguePage(listOf(game(1, query)), null) },
        remotePage = remote,
        linksFor = { links },
        cachedGame = { null },
        pageSize = pageSize,
        remoteBudget = budget,
    )

    private fun game(appId: Int, name: String = "Game $appId") = CatalogueGame(
        appId = appId,
        name = name,
        searchName = CatalogueText.fold(name),
        shortDescription = "",
        description = "",
        headerUrl = null,
        capsuleUrl = null,
        backgroundUrl = null,
        genres = emptyList(),
        screenshots = emptyList(),
        trailers = emptyList(),
        requirements = "",
        sourceUrl = "test",
        fetchedAt = 1L,
        detailsFetched = false,
    )
}
