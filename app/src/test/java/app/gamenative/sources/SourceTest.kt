package app.gamenative.sources

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.sources.db.SourceDatabase
import java.io.IOException
import kotlinx.coroutines.runBlocking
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
    }

    @Test
    fun invalidDuplicateAndNetworkFailuresKeepThePreviousIndex() = runBlocking {
        val repository = repository(fetch = { throw IOException("reset") })
        val source = repository.add("Public", location = "https://example.test/source.json", document = fixture)
        val invalid = """{"downloads":[{"title":"Bad","uris":["file:///tmp/game.exe"]}]}"""
        val duplicate = """
            {"downloads":[
              {"title":"One","uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]},
              {"title":"Copy","uris":["magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc"]}
            ]}
        """.trimIndent()
        assertTrue(runCatching { repository.replace(source.id, invalid) }.exceptionOrNull() is SourceException.InvalidSchema)
        assertEquals(3, repository.candidates(source.id).size)
        repository.replace(source.id, duplicate)
        val afterDuplicate = repository.candidates(source.id)
        assertEquals(1, afterDuplicate.size)
        assertEquals("One", afterDuplicate.single().title)
        assertTrue(runCatching { repository.sync(source.id) }.exceptionOrNull() is SourceException.Network)
        assertEquals(1, repository.candidates(source.id).size)
        val huge = "x".repeat(SourceDocumentParser.MAX_BYTES + 1)
        assertTrue(runCatching { repository.replace(source.id, huge) }.exceptionOrNull() is SourceException.TooLarge)
        assertEquals(1, repository.candidates(source.id).size)
        repository.replace(source.id, """{"downloads":[]}""")
        assertTrue(repository.candidates(source.id).isEmpty())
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

    private fun repository(fetch: suspend (String) -> String = { error("unused") }): SourceRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, SourceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return SourceRepository(database, fetch, clock = { 10L })
    }
}
