package app.gamenative.torrent

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.torrent.db.TorrentDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TorrentEngineTest {
    private val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Leaves"

    @Test
    fun queuePausesOneJobAndCancelDoesNotCompleteIt() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val first = engine.enqueue(magnet, "Leaves", catalogueIdentity = "steam:570", totalBytes = 1024)
        val second = engine.enqueue(
            "magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "Other",
            totalBytes = 2048,
        )
        assertEquals(TorrentState.DOWNLOADING, first.state)
        assertEquals(listOf("add", "add"), session.calls.map { it.first })
        val paused = engine.pause(first.id)
        assertEquals(TorrentState.PAUSED, paused.state)
        assertEquals("pause", session.calls.last().first)
        engine.onProgress(second.infoHash, 100, 2048, 50, 10, 3)
        assertEquals(3, engine.jobs().first { it.id == second.id }.peers)
        assertEquals(38L, engine.jobs().first { it.id == second.id }.etaSeconds)
        engine.onProgress(second.infoHash, 10, 100, 0, 0, 0)
        assertNull(engine.jobs().first { it.id == second.id }.etaSeconds)
        val cancelled = engine.cancel(first.id, deleteFiles = true)
        assertEquals(TorrentState.CANCELLED, cancelled.state)
        assertEquals("cancel", session.calls.last().first)
        engine.onProgress(first.infoHash, 1024, 1024, 1, 0, 1)
        assertEquals(TorrentState.CANCELLED, engine.jobs().first { it.id == first.id }.state)
    }

    @Test
    fun enqueueOfAnActiveJobAsksTheSessionToStartAgain() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val first = engine.enqueue(magnet, "Leaves")
        val again = engine.enqueue(magnet, "Leaves", ignored = setOf(1))
        assertEquals(first.id, again.id)
        assertEquals(TorrentState.DOWNLOADING, again.state)
        assertEquals(listOf("add", "add"), session.calls.map { it.first })
        assertEquals("1", again.ignoredFiles)
    }

    @Test
    fun noSpaceAndBadUriDoNotCreateACompletedJob() = runBlocking {
        val engine = engine(RecordingSession(), available = 1024)
        val invalid = runCatching { engine.enqueue("https://example.test/game.exe", "nope") }
        assertTrue(invalid.exceptionOrNull() is TorrentException.InvalidUri)
        val full = runCatching { engine.enqueue(magnet, "Leaves", totalBytes = 80L * 1024L * 1024L) }
        assertTrue(full.exceptionOrNull() is TorrentException.NoSpace)
        assertTrue(engine.jobs().isEmpty())
    }

    @Test
    fun dismissDropsFinishedRowsAndDeletesFilesOnlyWhenAsked() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val kept = engine.enqueue(magnet, "Leaves", totalBytes = 1024)
        engine.onProgress(kept.infoHash, 1024, 1024, 0, 0, 1)
        val finished = engine.jobs().single { it.id == kept.id }
        val payload = File(finished.saveDir, "game.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        engine.dismiss(finished.id, deleteFiles = false)
        assertTrue(engine.jobs().none { it.id == finished.id })
        assertTrue(payload.exists())
        assertEquals(false, session.lastDeleteFiles)

        val active = engine.enqueue(
            "magnet:?xt=urn:btih:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            "Still going",
        )
        engine.dismiss(active.id, deleteFiles = true)
        assertEquals(TorrentState.DOWNLOADING, engine.jobs().single().state)

        val other = engine.enqueue(
            "magnet:?xt=urn:btih:cccccccccccccccccccccccccccccccccccccccc",
            "Done too",
            totalBytes = 8,
        )
        engine.onProgress(other.infoHash, 8, 8, 0, 0, 1)
        val folder = File(engine.jobs().single { it.id == other.id }.saveDir)
        File(folder, "part.bin").writeBytes(byteArrayOf(9))
        engine.dismiss(other.id, deleteFiles = true)
        assertTrue(engine.jobs().none { it.id == other.id })
        assertEquals(false, folder.exists())
        assertEquals(false, session.lastDeleteFiles)
    }

    @Test
    fun deletingAFailedAttemptLeavesTheOtherAttemptFolder() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val first = engine.enqueue(magnet, "Leaves", totalBytes = 1000)
        File(first.saveDir, "old.bin").writeBytes(byteArrayOf(1))
        engine.cancel(first.id, deleteFiles = false)
        val again = engine.enqueue(magnet, "Leaves", totalBytes = 1000)
        File(again.saveDir, "new.bin").writeBytes(byteArrayOf(2))
        assertTrue(first.saveDir != again.saveDir)
        engine.dismiss(first.id, deleteFiles = true)
        assertEquals(false, File(first.saveDir).exists())
        assertTrue(File(again.saveDir, "new.bin").exists())
        assertEquals(TorrentState.DOWNLOADING, engine.jobs().single().state)
        assertFalse(DownloadFolders.canDelete(again.saveDir, listOf(again.saveDir)))
        assertTrue(DownloadFolders.canDelete(first.saveDir, listOf(again.saveDir)))
    }

    @Test
    fun progressUpdatesTheNewAttemptWhenAnOlderRowWasCancelled() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val first = engine.enqueue(magnet, "Leaves", totalBytes = 1000)
        engine.onProgress(first.infoHash, 40, 1000, 10, 0, 2)
        engine.cancel(first.id, deleteFiles = false)
        val again = engine.enqueue(magnet, "Leaves", totalBytes = 1000)
        engine.onProgress(again.infoHash, 250, 1000, 80, 0, 4)
        val rows = engine.jobs().filter { it.infoHash == first.infoHash }
        assertEquals(2, rows.size)
        val live = rows.single { it.state == TorrentState.DOWNLOADING }
        assertEquals(again.id, live.id)
        assertEquals(250L, live.downloadedBytes)
        assertEquals(80, live.downloadRate)
        assertEquals(4, live.peers)
        assertEquals(40L, rows.single { it.state == TorrentState.CANCELLED }.downloadedBytes)
        assertTrue(live.saveDir != rows.single { it.state == TorrentState.CANCELLED }.saveDir)
    }

    @Test
    fun aFinishedDownloadDoesNotStartAgainWhenProgressFalls() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val job = engine.enqueue(magnet, "Leaves", totalBytes = 1000)
        engine.onProgress(job.infoHash, 1000, 1000, 5, 0, 1)
        engine.onProgress(job.infoHash, 0, 1000, 0, 0, 0)
        val finished = engine.jobs().single()
        assertEquals(TorrentState.COMPLETED, finished.state)
        assertEquals(1000L, finished.downloadedBytes)
        session.calls.clear()
        engine.restore()
        assertEquals(TorrentState.COMPLETED, engine.jobs().single().state)
        assertTrue(session.calls.none { it.first == "add" })
    }

    @Test
    fun emptyResumeFileFailsRestoreWithoutMarkingComplete() = runBlocking {
        val session = RecordingSession()
        val engine = engine(session, available = 500L * 1024L * 1024L)
        val job = engine.enqueue(magnet, "Leaves")
        File(job.resumePath).writeBytes(ByteArray(0))
        session.calls.clear()
        engine.restore()
        val restored = engine.jobs().single()
        assertEquals(TorrentState.FAILED, restored.state)
        assertEquals("resume unreadable", restored.error)
        assertTrue(session.calls.none { it.first == "add" })
    }

    private fun engine(session: TorrentSession, available: Long): TorrentEngine {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, TorrentDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val root = File(context.cacheDir, "torrent-test").apply { mkdirs() }
        return TorrentEngine(
            dao = database.torrentDao(),
            session = session,
            directories = { hash ->
                val dir = File(root, hash).apply { mkdirs() }
                dir.absolutePath to File(dir, "resume.data").absolutePath
            },
            availableBytes = { available },
        )
    }

    private class RecordingSession : TorrentSession {
        val calls = mutableListOf<Pair<String, String>>()
        override fun start() { calls += "start" to "" }
        override fun add(job: TorrentJob) { calls += "add" to job.infoHash }
        override fun pause(infoHash: String) { calls += "pause" to infoHash }
        override fun resume(infoHash: String) { calls += "resume" to infoHash }
        var lastDeleteFiles: Boolean? = null
        override fun cancel(infoHash: String, deleteFiles: Boolean) {
            calls += "cancel" to infoHash
            lastDeleteFiles = deleteFiles
        }
        override fun applyIgnoredFiles(infoHash: String, ignored: Set<Int>, fileCount: Int) {
            calls += "files" to ignored.joinToString(",")
        }
    }
}
