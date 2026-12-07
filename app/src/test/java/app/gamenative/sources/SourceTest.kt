package app.gamenative.sources

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.sources.db.SourceDatabase
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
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
class SourceTest {
    private val fixture = javaClass.classLoader!!.getResource("cerberus/valid-source.json")!!.readText()

    @Test
    fun validFixtureKeepsProvenanceAppIdAndAmbiguousTitles() = runBlocking {
        val repository = repository()
        val source = repository.add("Public", location = "https://example.test/source.json", document = fixture)
        val rows = repository.candidates(source.id)
        assertEquals(3, rows.size)
        val linked = rows.first { it.title == "Open Game" }
        assertEquals("steam:570", linked.catalogueIdentity)
        assertEquals("12 MB", linked.fileSize)
        assertEquals("2026-01-02", linked.uploadDate)
        assertEquals(source.revision, linked.revision)
        assertFalse(linked.ambiguous)
        assertTrue(rows.filter { it.title == "Same Name" }.all { it.ambiguous && it.catalogueIdentity == null })
        val selection = repository.select(linked.id)
        assertEquals(linked.uris.first(), selection.uri)
        assertFalse(selection.handedToTorrent)
        assertEquals("Public", selection.sourceName)
        assertEquals(3, repository.sources().single().indexedCount)
    }

    @Test
    fun invalidDuplicateAndNetworkFailuresKeepThePreviousIndex() = runBlocking {
        val repository = repository(download = { _, _ -> throw IOException("reset") })
        val source = repository.add("Public", location = "https://example.test/source.json", document = fixture)
        val invalid = """{"downloads":[{"title":"Bad","uris":["file:///tmp/game.exe"]}]}"""
        val duplicate = """
            {"downloads":[
              {"title":"One","uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"Copy","uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]}
            ]}
        """.trimIndent()
        assertTrue(runCatching { repository.replace(source.id, invalid) }.exceptionOrNull() is SourceException.NoTorrents)
        assertEquals(3, repository.candidates(source.id).size)
        assertEquals("NO_TORRENTS", repository.sources().single().lastError)
        repository.replace(source.id, duplicate)
        val afterDuplicate = repository.candidates(source.id)
        assertEquals(1, afterDuplicate.size)
        assertEquals("One", afterDuplicate.single().title)
        assertTrue(runCatching { repository.sync(source.id) }.exceptionOrNull() is SourceException.Network)
        assertEquals(1, repository.candidates(source.id).size)
        assertEquals("NETWORK", repository.sources().single().lastError)
        val limited = repository(limits = SourceLimits(maxDocumentBytes = 256))
        val small = """{"downloads":[{"title":"Open Game","uris":["magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"]}]}"""
        val kept = limited.add("Kept", document = small)
        val huge = "x".repeat(512)
        assertTrue(runCatching { limited.replace(kept.id, huge) }.exceptionOrNull() is SourceException.TooLarge)
        assertEquals(1, limited.candidates(kept.id).size)
        repository.replace(source.id, """{"downloads":[]}""")
        assertTrue(repository.candidates(source.id).isEmpty())
    }

    @Test
    fun hydraShapeKeepsMagnetsAndSkipsOtherUrisAndBrokenRows() = runBlocking {
        val repository = repository()
        val document = """
            {"name":"Example","downloads":[
              {"title":"Open Game","fileSize":"1 MB","uploadDate":"2026-01-02","steamAppId":570,
               "uris":["magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"],
               "uriGroups":[["https://example.test/game.rar","https://example.test/game.torrent"]]},
              {"title":"Broken","uris":["file:///tmp/game.exe"]},
              {"title":"","uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]}
            ]}
        """.trimIndent()
        val source = repository.add("Example", document = document)
        val rows = repository.candidates(source.id)
        assertEquals(1, rows.size)
        assertEquals(listOf(
            "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
            "https://example.test/game.torrent",
        ), rows.single().uris)
        assertEquals("steam:570", rows.single().catalogueIdentity)
        assertEquals(2, repository.sources().single().lastSkipped)
        assertTrue(document.length > 2)
    }

    @Test
    fun documentAboveTheOldTwoMegabyteCapStillIndexes() = runBlocking {
        val repository = repository(limits = SourceLimits(maxDocumentBytes = 8L * 1024 * 1024))
        val file = File.createTempFile("cerberus-source-3mb", ".json")
        SourceFixtures.write(file, 3L * 1024 * 1024)
        assertTrue(file.length() > 2L * 1024 * 1024)
        val source = repository.add("Large")
        file.inputStream().use { repository.replace(source.id, it) }
        val indexed = repository.sources().single()
        assertTrue(indexed.indexedCount > 100)
        assertNull(indexed.lastError)
        assertEquals(source.id, indexed.id)
        assertTrue(file.delete())
    }

    @Test
    fun cancellationKeepsThePreviousIndex() = runBlocking {
        val repository = repository()
        val source = repository.add("Public", document = fixture)
        val cancelled = runCatching {
            repository.replace(source.id, fixture, isCancelled = { true })
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
        assertEquals(3, repository.candidates(source.id).size)
        assertEquals(DownloadSource.SYNC_CANCELLED, repository.sources().single().syncState)
    }

    @Test
    fun removingASourceDropsItsCandidatesAndKeepsAHandedOffSelection() = runBlocking {
        val repository = repository()
        val source = repository.add("Public", document = fixture)
        val linked = repository.candidates(source.id).first { it.catalogueIdentity == "steam:570" }
        repository.select(linked.id)
        repository.markHandedToTorrent(linked.id)
        repository.remove(source.id)
        assertTrue(repository.sources().isEmpty())
        assertTrue(repository.candidates(source.id).isEmpty())
        val kept = repository.javaClass.getDeclaredField("dao").apply { isAccessible = true }
            .get(repository) as app.gamenative.sources.db.SourceDao
        val selection = kept.selection(linked.id)
        assertEquals("Public", selection?.sourceName)
        assertTrue(selection?.handedToTorrent == true)
        assertNull(repository.sources().firstOrNull())
    }

    @Test
    fun optionsForListsTheNewestUploadFirst() = runBlocking {
        val repository = repository()
        val document = """
            {"downloads":[
              {"title":"Old Build","fileSize":"1 GB","uploadDate":"2024-01-01","steamAppId":570,
               "uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]},
              {"title":"No Date","fileSize":"1 GB","steamAppId":570,
               "uris":["magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"]},
              {"title":"Newest Build","fileSize":"2 GB","uploadDate":"2026-11-02","steamAppId":570,
               "uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"Mid Build","fileSize":"1 GB","uploadDate":"2025-06-15","steamAppId":570,
               "uris":["magnet:?xt=urn:btih:dddddddddddddddddddddddddddddddddddddddd"]}
            ]}
        """.trimIndent()
        repository.add("Releases", document = document)
        assertEquals(
            listOf("Newest Build", "Mid Build", "Old Build", "No Date"),
            repository.optionsFor("steam:570", "Open Game").map { it.title },
        )
    }

    @Test
    fun uniqueTitleLinksToCatalogueAndADisabledSourceHidesItsOptions() = runBlocking {
        val repository = repository()
        val document = """
            {"downloads":[
              {"title":"Open Game","uploadDate":"2026-01-02","fileSize":"1 MB","uris":["magnet:?xt=urn:btih:dddddddddddddddddddddddddddddddddddddddd"]},
              {"title":"Same Name","uriGroups":[["magnet:?xt=urn:btih:eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"]],"uploadDate":"2026-01-03","fileSize":"2 MB"},
              {"title":"Same Name","uris":["magnet:?xt=urn:btih:ffffffffffffffffffffffffffffffffffffffff"],"uploadDate":"2026-01-04","fileSize":"3 MB"}
            ]}
        """.trimIndent()
        val source = repository.add("Hydra shape", document = document)
        repository.replace(source.id, document, catalogueNames = mapOf("open game" to "steam:570"))
        val linked = repository.candidates(source.id).first { it.title == "Open Game" }
        assertEquals("steam:570", linked.catalogueIdentity)
        assertFalse(linked.ambiguous)
        assertTrue(repository.candidates(source.id).filter { it.title == "Same Name" }.all { it.catalogueIdentity == null && it.ambiguous })
        assertEquals(1, repository.optionsFor("steam:570").size)
        repository.setEnabled(source.id, false)
        assertTrue(repository.optionsFor("steam:570").isEmpty())
        assertFalse(repository.sources().single().enabled)
    }

    @Test
    fun redirectToAPrivateAddressIsRejectedAndAPublicRedirectIsIndexed() = runBlocking {
        val server = MockWebServer()
        server.start()
        val body = """{"downloads":[{"title":"Open Game","uris":["magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"]}]}"""
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "http://127.0.0.1/secret.json"))
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/source.json"))
        server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))
        val host = "${server.hostName}:${server.port}"
        val policy: (String) -> Unit = { url ->
            if (!url.contains(host)) throw SourceException.Blocked(url)
        }
        val cache = File.createTempFile("cerberus-cache", "").apply { delete(); mkdirs() }
        val blocked = runCatching {
            SourceDownloader.download(
                url = server.url("/start").toString(),
                cacheDir = cache,
                client = OkHttpClient(),
                policy = policy,
            )
        }.exceptionOrNull()
        assertTrue(blocked is SourceException.Blocked)
        val file = SourceDownloader.download(
            url = server.url("/start").toString(),
            cacheDir = cache,
            client = OkHttpClient(),
            policy = policy,
        )
        assertTrue(file.length() > 0)
        file.delete()
        server.shutdown()
    }

    @Test
    fun privateAndLocalUrlsAreBlocked() {
        val public = InetAddress.getByName("1.1.1.1")
        assertTrue(runCatching { SourceUrlPolicy.check("http://127.0.0.1/source.json") }.exceptionOrNull() is SourceException.Blocked)
        assertTrue(runCatching { SourceUrlPolicy.check("http://10.1.2.3/source.json") }.exceptionOrNull() is SourceException.Blocked)
        assertTrue(runCatching { SourceUrlPolicy.check("http://192.168.0.8/source.json") }.exceptionOrNull() is SourceException.Blocked)
        assertTrue(runCatching { SourceUrlPolicy.check("http://169.254.169.254/latest") }.exceptionOrNull() is SourceException.Blocked)
        assertTrue(runCatching { SourceUrlPolicy.check("http://localhost/source.json") }.exceptionOrNull() is SourceException.Blocked)
        assertTrue(runCatching { SourceUrlPolicy.check("file:///tmp/source.json") }.exceptionOrNull() is SourceException.Blocked)
        SourceUrlPolicy.check("https://example.test/source.json") { listOf(public) }
    }

    @Test
    fun aGameNameFindsTheSourceWithoutAnAppIdAndTheDocumentSuppliesTheName() = runBlocking {
        val repository = repository()
        val document = """
            {"name":"FitGirl","downloads":[
              {"title":"Stardew Valley v1.6","fileSize":"1 GB","uploadDate":"2026-01-01",
               "uris":["magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"]}
            ]}
        """.trimIndent()
        repository.add("", document = document)
        assertEquals("FitGirl", repository.sources().single().name)
        val options = repository.optionsFor("steam:413150", "Stardew Valley")
        assertEquals("Stardew Valley v1.6", options.single().title)
    }

    @Test
    fun shortGameNamesDoNotMatchSubstringTitles() = runBlocking {
        val repository = repository()
        val document = """
            {"name":"FitGirl","downloads":[
              {"title":"Raft","fileSize":"1 GB","uploadDate":"2026-01-01",
               "uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]},
              {"title":"Minecraft","fileSize":"1 GB","uploadDate":"2026-01-02",
               "uris":["magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"]},
              {"title":"Craft","fileSize":"1 GB","uploadDate":"2026-01-03",
               "uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"Peak","fileSize":"1 GB","uploadDate":"2026-01-04",
               "uris":["magnet:?xt=urn:btih:dddddddddddddddddddddddddddddddddddddddd"]},
              {"title":"Moonlight Peaks","fileSize":"1 GB","uploadDate":"2026-01-05",
               "uris":["magnet:?xt=urn:btih:eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"]},
              {"title":"Peaks of Yore","fileSize":"1 GB","uploadDate":"2026-01-06",
               "uris":["magnet:?xt=urn:btih:ffffffffffffffffffffffffffffffffffffffff"]}
            ]}
        """.trimIndent()
        repository.add("", document = document)
        assertEquals(listOf("Raft"), repository.optionsFor("steam:648800", "Raft").map { it.title })
        assertEquals(listOf("Peak"), repository.optionsFor("steam:123456", "Peak").map { it.title })
    }

    @Test
    fun apostropheVariantsStillFindDownloadSources() = runBlocking {
        val repository = repository()
        val document = """
            {"name":"FitGirl","downloads":[
              {"title":"Don't Starve","fileSize":"1 GB","uploadDate":"2026-01-01",
               "uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]},
              {"title":"Dont Starve","fileSize":"1 GB","uploadDate":"2026-01-02",
               "uris":["magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"]},
              {"title":"don t starve","fileSize":"1 GB","uploadDate":"2026-01-03",
               "uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"don t starve together","fileSize":"2 GB","uploadDate":"2026-01-04",
               "uris":["magnet:?xt=urn:btih:dddddddddddddddddddddddddddddddddddddddd"]}
            ]}
        """.trimIndent()
        repository.add("", document = document)
        val expectedDontStarve = setOf(
            "Don't Starve",
            "Dont Starve",
            "don t starve",
            "don t starve together",
        )
        assertEquals(
            expectedDontStarve,
            repository.optionsFor("steam:219740", "Don't Starve").map { it.title }.toSet(),
        )
        assertEquals(
            expectedDontStarve,
            repository.optionsFor("steam:219740", "Dont Starve").map { it.title }.toSet(),
        )
        assertEquals(
            listOf("don t starve together"),
            repository.optionsFor("steam:322330", "Don't Starve Together").map { it.title },
        )
    }

    @Test
    fun trademarkAndPunctuationStillFindDownloadSources() = runBlocking {
        val repository = repository()
        val document = """
            {"name":"FitGirl","downloads":[
              {"title":"Plants vs Zombies Garden Warfare 2","fileSize":"8 GB","uploadDate":"2026-01-01",
               "uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]},
              {"title":"The Sims 4","fileSize":"20 GB","uploadDate":"2026-01-02",
               "uris":["magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"]},
              {"title":"Grand Theft Auto VI","fileSize":"100 GB","uploadDate":"2026-01-03",
               "uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]}
            ]}
        """.trimIndent()
        repository.add("", document = document)
        assertEquals(
            listOf("Plants vs Zombies Garden Warfare 2"),
            repository.optionsFor("steam:1921110", "Plants vs Zombies ™ Garden Warfare 2").map { it.title },
        )
        assertEquals(
            listOf("The Sims 4"),
            repository.optionsFor("steam:1222670", "The Sims™ 4").map { it.title },
        )
        assertTrue(
            repository.optionsFor("steam:271590", "Grand Theft Auto V").isEmpty(),
        )
    }

    @Test
    fun colonAndDashInALowercaseFoldStillMatchTheSteamName() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, SourceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repository = SourceRepository(database, download = { _, _ -> error("unused") }, clock = { 10L })
        val skul = "Skul: The Hero Slayer \u2013 v1.08.01.1i1 + Mythology Pack DLC + Bonus OST"
        val document = """
            {"name":"FitGirl","downloads":[
              {"title":"$skul","fileSize":"1.1 GB","uploadDate":"2023-11-18",
               "uris":["magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"]},
              {"title":"Skully \u2013 v1.0","fileSize":"5 GB","uploadDate":"2020-08-05",
               "uris":["magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"]},
              {"title":"Skull Island: Rise of Kong \u2013 Colossal Edition","fileSize":"3 GB","uploadDate":"2023-11-23",
               "uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"Plants vs. Zombies: Garden Warfare 2","fileSize":"8 GB","uploadDate":"2026-01-01",
               "uris":["magnet:?xt=urn:btih:dddddddddddddddddddddddddddddddddddddddd"]},
              {"title":"Grand Theft Auto VI","fileSize":"100 GB","uploadDate":"2026-01-03",
               "uris":["magnet:?xt=urn:btih:eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"]}
            ]}
        """.trimIndent()
        repository.add("FitGirl", document = document)
        database.openHelper.writableDatabase.execSQL(
            "UPDATE source_candidate SET titleFold = lower(title)",
        )
        assertEquals(
            listOf(skul),
            repository.optionsFor("steam:1147560", "Skul: The Hero Slayer").map { it.title },
        )
        assertEquals(
            listOf("Plants vs. Zombies: Garden Warfare 2"),
            repository.optionsFor("steam:1921110", "Plants vs Zombies Garden Warfare 2").map { it.title },
        )
        assertTrue(repository.optionsFor("steam:271590", "Grand Theft Auto V").isEmpty())
        database.close()
    }

    @Test
    fun http403MarksTheSourceAsForbiddenAndKeepsThePreviousIndex() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse().setResponseCode(403).setBody("blocked"))
        val cache = File.createTempFile("cerberus-cache-403", "").apply { delete(); mkdirs() }
        val host = "${server.hostName}:${server.port}"
        val repository = repository(
            download = { url, observer ->
                SourceDownloader.download(
                    url = url,
                    cacheDir = cache,
                    client = OkHttpClient(),
                    observer = observer,
                    policy = { candidate ->
                        if (!candidate.contains(host)) throw SourceException.Blocked(candidate)
                    },
                )
            },
        )
        val source = repository.add(
            "Protected",
            location = server.url("/fitgirl.json").toString(),
            document = fixture,
        )
        assertEquals(3, repository.candidates(source.id).size)
        val failure = runCatching { repository.sync(source.id) }.exceptionOrNull()
        assertTrue(failure is SourceException.Forbidden)
        assertEquals("FORBIDDEN", repository.sources().single().lastError)
        assertEquals(3, repository.candidates(source.id).size)
        assertEquals(
            ApplicationProvider.getApplicationContext<Context>()
                .getString(app.gamenative.R.string.sources_error_forbidden),
            sourceErrorText(ApplicationProvider.getApplicationContext(), "FORBIDDEN"),
        )
        cache.deleteRecursively()
        server.shutdown()
    }

    @Test
    fun installLinksAcceptBothSchemesAndTheJsonArrayForm() {
        val encoded = URLEncoder.encode(
            "[\"https://example.test/a.json\",\"https://example.test/b.json\"]",
            Charsets.UTF_8.name(),
        )
        val hydra = SourceInstallLinks.from(Uri.parse("hydralauncher://install-source?urls=$encoded"))
        assertEquals(listOf("https://example.test/a.json", "https://example.test/b.json"), hydra)
        val cerberus = SourceInstallLinks.from(
            Uri.parse("cerberus://install-source?urls=https%3A%2F%2Fexample.test%2Fa.json"),
        )
        assertEquals(listOf("https://example.test/a.json"), cerberus)
        val repeated = SourceInstallLinks.from(
            Uri.parse("cerberus://install-source?urls=https%3A%2F%2Fexample.test%2Fa.json&urls=https%3A%2F%2Fexample.test%2Fb.json"),
        )
        assertEquals(listOf("https://example.test/a.json", "https://example.test/b.json"), repeated)
        assertNull(SourceInstallLinks.from(Uri.parse("cerberus://run?app=1")))
        assertNull(SourceInstallLinks.from(Uri.parse("https://example.test/install-source?urls=https%3A%2F%2Fexample.test%2Fa.json")))
    }

    private fun repository(
        download: suspend (String, SourceFetchObserver) -> File = { _, _ -> error("unused") },
        limits: SourceLimits = SourceLimits(),
    ): SourceRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, SourceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return SourceRepository(database, download, clock = { 10L }, limits = limits)
    }
}
