package app.gamenative.catalogue

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.R
import app.gamenative.catalogue.db.CatalogueDatabase
import app.gamenative.catalogue.db.CatalogueGameEntity
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CatalogueTest {
    @Test
    fun foldedPhraseMatchRequiresWholeTokens() {
        assertTrue(CatalogueText.containsFoldedPhrase("raft [fitgirl repack]", "raft"))
        assertTrue(CatalogueText.containsFoldedPhrase("stardew valley v1.6", "stardew valley"))
        assertTrue(CatalogueText.containsFoldedPhrase("peak", "peak"))
        assertFalse(CatalogueText.containsFoldedPhrase("minecraft", "raft"))
        assertFalse(CatalogueText.containsFoldedPhrase("craft", "raft"))
        assertFalse(CatalogueText.containsFoldedPhrase("draft", "raft"))
        assertFalse(CatalogueText.containsFoldedPhrase("moonlight peaks", "peak"))
        assertFalse(CatalogueText.containsFoldedPhrase("peaks of yore", "peak"))
        assertFalse(CatalogueText.containsFoldedPhrase("grand theft auto vi", "grand theft auto v"))
    }

    @Test
    fun foldStripsTrademarkPunctuationAndAccents() {
        assertEquals(
            "plants vs zombies garden warfare 2",
            CatalogueText.fold("Plants vs Zombies ™ Garden Warfare 2"),
        )
        assertEquals("the sims 4", CatalogueText.fold("The Sims™ 4"))
        assertEquals("foo bar and baz", CatalogueText.fold("Foo, Bar and Baz"))
        assertEquals("pokemon legends", CatalogueText.fold("Pokémon Legends"))
    }

    @Test
    fun foldCollapsesApostropheVariantsLikeDontStarve() {
        assertEquals("dont starve", CatalogueText.fold("Don't Starve"))
        assertEquals("dont starve", CatalogueText.fold("Dont Starve"))
        assertEquals("dont starve", CatalogueText.fold("don't starve"))
        assertEquals("dont starve", CatalogueText.fold("don t starve"))
        assertEquals("dont starve", CatalogueText.fold("Don’t Starve")) // curly apostrophe
        assertEquals("baldurs gate 3", CatalogueText.fold("Baldur's Gate 3"))
        assertEquals("grand theft auto v", CatalogueText.fold("Grand Theft Auto V"))
        assertEquals("dontstarve", CatalogueText.matchProbe(CatalogueText.fold("Don't Starve")))
        assertTrue(CatalogueText.matchesGameTitle("Don't Starve", "Don't Starve"))
        assertTrue(CatalogueText.matchesGameTitle("Dont Starve", "Don't Starve"))
        assertTrue(CatalogueText.matchesGameTitle("don t starve", "Don't Starve"))
        assertTrue(CatalogueText.matchesGameTitle("don't starve", "Dont Starve"))
        assertTrue(CatalogueText.matchesGameTitle("don t starve together", "Don't Starve"))
        assertTrue(CatalogueText.matchesGameTitle("Don't Starve Together", "dont starve"))
    }

    @Test
    fun longTitlesMatchOnThreeTokenRunsAfterNormalization() {
        assertTrue(
            CatalogueText.matchesGameTitle(
                "Plants vs Zombies Garden Warfare 2",
                "Plants vs Zombies ™ Garden Warfare 2",
            ),
        )
        assertTrue(
            CatalogueText.matchesGameTitle(
                "The Sims 4",
                "The Sims™ 4 Get to Work",
            ),
        )
        assertTrue(
            CatalogueText.matchesGameTitle(
                "Plants vs Zombies Garden Warfare 2 - FitGirl Repack",
                "Plants vs. Zombies, Garden Warfare 2",
            ),
        )
        assertFalse(
            CatalogueText.matchesGameTitle(
                "Grand Theft Auto VI",
                "Grand Theft Auto V",
            ),
        )
        assertFalse(
            CatalogueText.matchesGameTitle(
                "The Elder Scrolls IV Oblivion",
                "The Elder Scrolls V Skyrim",
            ),
        )
        assertFalse(
            CatalogueText.matchesGameTitle(
                "Minecraft",
                "Raft",
            ),
        )
        assertEquals(
            "skulthehero",
            CatalogueText.matchProbe(CatalogueText.fold("Skul: The Hero Slayer")),
        )
        assertEquals(
            listOf("skul", "the", "hero"),
            CatalogueText.sqlTokens(CatalogueText.fold("Skul: The Hero Slayer")),
        )
        assertTrue(
            CatalogueText.matchesGameTitle(
                "Skul: The Hero Slayer – v1.08.01.1i1 + Mythology Pack DLC + Bonus OST",
                "Skul: The Hero Slayer",
            ),
        )
        assertFalse(
            CatalogueText.matchesGameTitle(
                "Skull Island: Rise of Kong – Colossal Edition",
                "Skul: The Hero Slayer",
            ),
        )
        assertFalse(
            CatalogueText.matchesGameTitle(
                "Skully – v1.0",
                "Skul: The Hero Slayer",
            ),
        )
    }

    private val complete = """
        {"570":{"success":true,"data":{
          "type":"game","name":"Pokémon Legends","steam_appid":570,
          "short_description":"A short sheet",
          "detailed_description":"<p>Battle &amp; explore</p><br>Second line",
          "header_image":"https://example.test/header.jpg",
          "capsule_imagev5":"https://example.test/capsule.jpg",
          "background_raw":"https://example.test/bg.jpg",
          "genres":[{"description":"Adventure"}],
          "screenshots":[{"path_full":"https://example.test/shot.jpg"}],
          "movies":[{"mp4":{"max":"https://example.test/trailer.mp4"}}],
          "pc_requirements":{"minimum":"<strong>OS:</strong> Windows 10"}
        }}}
    """.trimIndent()

    @Test
    fun completeSheetKeepsTextMediaAndTrailer() {
        val game = SteamAppDetailsParser.parse(570, complete, 10L, "https://example.test/570")
        assertEquals("steam:570", game.identity)
        assertEquals("Pokémon Legends", game.name)
        assertEquals("pokemon legends", game.searchName)
        assertTrue(game.description.contains("Battle & explore"))
        assertTrue(game.description.contains("Second line"))
        assertEquals("https://example.test/header.jpg", game.headerUrl)
        assertEquals(listOf("https://example.test/shot.jpg"), game.screenshots)
        assertEquals(listOf("https://example.test/trailer.mp4"), game.trailers)
        assertTrue(game.requirements.contains("Windows 10"))
    }

    @Test
    fun sheetWithoutMediaIsStillValid() {
        val body = """{"10":{"success":true,"data":{"name":"Quiet","steam_appid":10}}}"""
        val game = SteamAppDetailsParser.parse(10, body, 1L, "https://example.test/10")
        assertTrue(game.screenshots.isEmpty())
        assertTrue(game.trailers.isEmpty())
        assertNull(game.headerUrl)
        assertEquals("", game.description)
    }

    @Test
    fun unknownAndIncompleteSheetsFailWithoutAName() {
        val unknown = """{"42":{"success":false}}"""
        val incomplete = """{"42":{"success":true,"data":{"short_description":"no name"}}}"""
        assertTrue(runCatching { SteamAppDetailsParser.parse(42, unknown, 1L, "u") }.exceptionOrNull() is CatalogueException.Unknown)
        assertTrue(runCatching { SteamAppDetailsParser.parse(42, incomplete, 1L, "u") }.exceptionOrNull() is CatalogueException.Incomplete)
    }

    @Test
    fun storeSearchIndexesNamesAndAFailedSearchKeepsTheDetailedSheet() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse().setBody(complete))
        server.enqueue(
            MockResponse().setBody(
                """{"total":1,"items":[{"type":"app","name":"Pokémon Legends","id":570,"tiny_image":"https://example.test/tiny.jpg"}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(500))
        val client = SteamStoreClient(
            http = OkHttpClient(),
            baseUrl = server.url("/").toString().trimEnd('/'),
            minIntervalMs = 0,
        )
        val repository = memoryRepository(client)
        val detailed = repository.refresh(570)
        assertTrue(detailed.detailsFetched)
        val found = repository.search("pokemon")
        assertEquals(listOf(570), found.games.map { it.appId })
        assertTrue(repository.details(570).description.contains("Battle"))
        val kept = repository.search("pokemon")
        assertEquals("Pokémon Legends", kept.games.single().name)
        assertTrue(kept.games.single().detailsFetched)
        server.shutdown()
    }

    @Test
    fun searchFoldsAccentsAndEmptyQueryPagesTheCache() = runBlocking {
        val repository = memoryRepository(failingClient())
        val dao = repositoryDao(repository)
        repeat(25) { index ->
            dao.upsert(entity(index + 1, if (index == 0) "Pokémon Legends" else "Game $index", index.toLong()))
        }
        val accent = repository.search("pokemon")
        assertEquals(listOf(1), accent.games.map { it.appId })
        val first = repository.search("")
        assertEquals(20, first.games.size)
        assertEquals("20", first.nextCursor)
        val second = repository.search("", first.nextCursor)
        assertEquals(5, second.games.size)
        assertNull(second.nextCursor)
    }

    @Test
    fun failedRefreshKeepsThePreviousIndexAndOfflineReopenUsesSqlite() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse().setBody(complete))
        server.enqueue(MockResponse().setResponseCode(500))
        val client = SteamStoreClient(
            http = OkHttpClient(),
            baseUrl = server.url("/").toString().trimEnd('/'),
            minIntervalMs = 0,
        )
        val repository = memoryRepository(client)
        val stored = repository.refresh(570)
        assertEquals("Pokémon Legends", stored.name)
        val kept = repository.refresh(570)
        assertEquals("Pokémon Legends", kept.name)
        assertEquals(1, repositoryDao(repository).count())
        server.shutdown()
        val offline = repository.details(570)
        assertEquals("steam:570", offline.identity)
        assertEquals("Pokémon Legends", offline.name)
    }

    @Test
    fun steamLanguageFollowsTheDeviceAndFallsBackToEnglish() {
        assertEquals("brazilian", SteamLanguages.code(Locale("pt", "BR")))
        assertEquals("portuguese", SteamLanguages.code(Locale("pt", "PT")))
        assertEquals("english", SteamLanguages.code(Locale("en", "US")))
        assertEquals("english", SteamLanguages.code(Locale("zz")))
        assertTrue(SteamStoreClient(minIntervalMs = 0).sourceUrl(570, "brazilian").endsWith("l=brazilian"))
    }

    @Test
    fun storeSearchKeepsGamesAndDropsSoundtracksDlcAndTools() {
        val body = """
            {"total":7,"items":[
              {"type":"app","name":"Open Game","id":1,"tiny_image":"https://example.test/tiny.jpg"},
              {"type":"dlc","name":"Open Game Pack","id":2},
              {"type":"music","name":"Open Game Soundtrack","id":3},
              {"type":"demo","name":"Open Game Demo","id":4},
              {"type":"app","name":"Open Game Soundtrack","id":5},
              {"type":"app","name":"Open Game Editor","id":6},
              {"type":"video","name":"Open Game Trailer","id":7}
            ]}
        """.trimIndent()
        val parsed = SteamStoreSearchParser.parse(body, 1L, "https://example.test/search")
        assertEquals(listOf(1), parsed.games.map { it.appId })
        assertEquals(7, parsed.rawCount)
        assertEquals(R.string.genre_adventure, CatalogueGenres.labelRes("Adventure"))
        assertNull(CatalogueGenres.labelRes("Made Up"))
    }

    @Test
    fun mostPlayedChartParsesRanksAndResolvesBulkNames() = runBlocking {
        val charts = """
            {"response":{"ranks":[
              {"rank":1,"appid":730},
              {"rank":2,"appid":570},
              {"rank":3,"appid":578080}
            ]}}
        """.trimIndent()
        val filenameToken = "\${FILENAME}"
        val items = """
            {"response":{"store_items":[
              {"success":1,"appid":730,"name":"Counter-Strike 2",
               "assets":{"asset_url_format":"steam/apps/730/$filenameToken",
                 "header":"header.jpg","library_capsule":"library_600x900.jpg"},
               "basic_info":{"short_description":"CS2"}},
              {"success":1,"appid":570,"name":"Dota 2"},
              {"success":1,"appid":578080,"name":"PUBG Soundtrack"}
            ]}}
        """.trimIndent()
        assertEquals(listOf(730, 570, 578080), SteamChartsParser.parseMostPlayed(charts))
        val parsedItems = SteamChartsParser.parseStoreItems(items, 10L, "https://example.test/items")
        assertEquals(listOf(730, 570), parsedItems.map { it.appId })
        assertTrue(parsedItems.first().headerUrl!!.endsWith("steam/apps/730/header.jpg"))

        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse().setBody(charts))
        server.enqueue(MockResponse().setBody(items))
        val root = server.url("/").toString().trimEnd('/')
        val client = SteamStoreClient(
            http = OkHttpClient(),
            baseUrl = root,
            apiBaseUrl = root,
            minIntervalMs = 0,
        )
        val repository = memoryRepository(client)
        val page = repository.mostPlayed()
        assertEquals(listOf(730, 570), page.games.map { it.appId })
        assertEquals("Counter-Strike 2", page.games.first().name)
        assertNull(page.nextCursor)
        server.shutdown()
    }

    private fun memoryRepository(client: SteamStoreClient): CatalogueRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CatalogueDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return CatalogueRepository(database.catalogueDao(), client, clock = { 50L }, pageSize = 20)
    }

    private fun repositoryDao(repository: CatalogueRepository) =
        repository.javaClass.getDeclaredField("dao").apply { isAccessible = true }
            .get(repository) as app.gamenative.catalogue.db.CatalogueDao

    private fun failingClient() = SteamStoreClient(
        http = OkHttpClient(),
        baseUrl = "http://127.0.0.1:9",
        minIntervalMs = 0,
    )

    private fun entity(appId: Int, name: String, fetchedAt: Long) = CatalogueGameEntity.from(
        CatalogueGame(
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
            sourceUrl = "local",
            fetchedAt = fetchedAt,
        ),
    )

    @Suppress("unused")
    private fun ignore(error: IOException) = error
}
