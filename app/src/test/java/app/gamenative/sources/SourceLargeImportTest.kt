package app.gamenative.sources

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.sources.db.SourceDatabase
import java.io.File
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SourceLargeImportTest {
    @Test
    fun importsSyntheticDocumentsFromOneToOneHundredMegabytes() = runBlocking {
        val limits = SourceLimits(maxDocumentBytes = 128L * 1024 * 1024)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, SourceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repository = SourceRepository(
            database,
            download = { _, _ -> error("unused") },
            clock = { 10L },
            limits = limits,
        )
        val source = repository.add("Authorized fixture")
        val sizes = listOf(1L, 20L, 50L, 100L).map { it * 1024L * 1024L }
        for (target in sizes) {
            val file = File.createTempFile("cerberus-fixture-", ".json")
            try {
                SourceFixtures.write(file, target)
                val before = usedHeap()
                val elapsed = measureTimeMillis {
                    file.inputStream().use { stream ->
                        repository.replace(source.id, stream)
                    }
                }
                val after = usedHeap()
                val indexed = repository.sources().single()
                println(
                    "SOURCE_IMPORT_METRIC bytes=${file.length()} records=${indexed.indexedCount} " +
                        "ms=$elapsed heapBefore=$before heapAfter=$after",
                )
                assertTrue(file.length() >= target)
                assertTrue(indexed.indexedCount > 0)
                assertNull(indexed.lastError)
                assertTrue(indexed.revision > 0)
            } finally {
                file.delete()
            }
        }
        val previous = repository.indexedCount(source.id)
        val broken = repository.runCatching {
            replace(source.id, "{\"downloads\":[")
        }
        assertTrue(broken.exceptionOrNull() is SourceException.InvalidSchema)
        assertTrue(repository.indexedCount(source.id) == previous)
    }

    private fun usedHeap(): Long {
        System.gc()
        val runtime = Runtime.getRuntime()
        return runtime.totalMemory() - runtime.freeMemory()
    }
}
