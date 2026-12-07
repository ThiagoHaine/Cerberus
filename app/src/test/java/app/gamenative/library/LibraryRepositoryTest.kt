package app.gamenative.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.gamenative.install.DownloadInstallBridge
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallState
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryRepositoryTest {
    @Test
    fun playTimeSurvivesAKillAndRemovalCanKeepTheFiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        var now = 1_000L
        val deleted = mutableListOf<Boolean>()
        val repository = LibraryRepository(database.libraryDao(), clock = { now }, uninstall = { _, deleteFiles -> deleted += deleteFiles })
        val folder = File("build/library-game").apply { deleteRecursively(); mkdirs() }
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val game = repository.addFolder(folder, "Probe")
        assertEquals("READY", game.installState)
        repository.setFavorite(game.id, true)
        repository.startSession(game.id)
        now = 31_000L
        repository.heartbeat(game.id)
        now = 200_000L
        repository.finishOpenSessions()

        val stored = database.libraryDao().get(game.id)!!
        assertEquals(30L, stored.playTimeSeconds)
        assertNull(stored.sessionStartedAt)
        assertTrue(stored.favorite)

        File(folder, "Game.exe").delete()
        repository.markMissingIfNeeded(game.id)
        assertEquals("MISSING", database.libraryDao().get(game.id)!!.installState)

        val sheet = repository.addCatalogue("steam:570", "Open", null)
        assertEquals("CATALOGUE", sheet.installState)

        repository.remove(game.id, deleteFiles = false)
        assertEquals(listOf(false), deleted)
        assertNull(database.libraryDao().get(game.id))
        assertEquals("Open", database.libraryDao().get("steam:570")!!.title)

        val adopted = repository.recordInstall("Open", "steam:570", GameInstaller.inspect(folder))
        assertEquals("FAILED", adopted.installState)
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        repository.recordInstall("Open", "steam:570", GameInstaller.inspect(folder))
        repository.resetRuntimeProfile("steam:570")
        assertEquals("mode=restore-default", database.libraryDao().get("steam:570")!!.runtimeProfile)
        assertTrue(File(folder, ".cerberus-profile.txt").readText().contains("restore-default"))

        repository.recordInstall(
            "Open",
            "steam:570",
            GameInstaller.inspect(folder).copy(state = InstallState.INSTALLING),
        )
        DownloadInstallBridge.beginInteractive(folder)
        repository.reconcileInterrupted()
        assertEquals("FAILED", database.libraryDao().get("steam:570")!!.installState)
        assertTrue(File(folder, "Game.exe").isFile)

        repository.recordInstall("Open", "steam:570", GameInstaller.inspect(folder))
        repository.setFavorite("steam:570", true)
        repository.resetInstall("steam:570")
        val reset = database.libraryDao().get("steam:570")!!
        assertEquals("CATALOGUE", reset.installState)
        assertNull(reset.folder)
        assertNull(reset.executable)
        assertTrue(reset.favorite)
        assertTrue(File(folder, "Game.exe").isFile)
    }

    @Test
    fun becomingReadyNotifiesOnceUntilTheGameLeavesReady() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repository = LibraryRepository(database.libraryDao())
        val folder = File("build/library-launcher").apply { deleteRecursively(); mkdirs() }
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val hits = mutableListOf<String>()
        LibraryRepository.onEnteredReady = { hits += it.id }
        try {
            val game = repository.addFolder(folder, "Probe")
            assertEquals(listOf(game.id), hits.toList())
            repository.setFavorite(game.id, true)
            val inspection = GameInstaller.inspect(folder).copy(folder = game.folder!!)
            repository.recordInstall(game.title, game.id, inspection)
            assertEquals(listOf(game.id), hits.toList())
            repository.recordInstall(game.title, game.id, inspection.copy(state = InstallState.INSTALLING))
            repository.recordInstall(game.title, game.id, inspection)
            assertEquals(listOf(game.id, game.id), hits.toList())
        } finally {
            LibraryRepository.onEnteredReady = null
        }
    }
}
