package app.gamenative.library

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveTransferTest {
    @Test
    fun roundTripKeepsTheRestOfTheFolderAndRejectsAPathEscape() {
        val root = File("build/save-transfer").apply { deleteRecursively(); mkdirs() }
        val game = File(root, "game").apply { mkdirs() }
        File(game, "Game.exe").writeText("exe")
        val saves = File(game, "saves").apply { mkdirs() }
        File(saves, "slot.txt").writeText("one")
        val zip = File(root, "saves.zip")
        SaveTransfer.exportToZip(game, "saves", zip)

        File(saves, "slot.txt").writeText("changed")
        File(game, "notes.txt").writeText("leave")
        SaveTransfer.importFromZip(game, "saves", zip)
        assertEquals("one", File(saves, "slot.txt").readText())
        assertEquals("leave", File(game, "notes.txt").readText())
        assertEquals("exe", File(game, "Game.exe").readText())

        val hostile = File(root, "hostile.zip")
        ZipOutputStream(hostile.outputStream()).use { archive ->
            archive.putNextEntry(ZipEntry("../notes.txt"))
            archive.write("pwned".toByteArray())
            archive.closeEntry()
        }
        var rejected = false
        try {
            SaveTransfer.importFromZip(game, "saves", hostile)
        } catch (error: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertEquals("leave", File(game, "notes.txt").readText())
        assertFalse(File(root, "notes.txt").exists())
    }

    @Test
    fun libraryActionFollowsTheInstallState() {
        assertEquals(LibraryAction.PLAY, libraryAction("READY"))
        assertEquals(LibraryAction.OBTAIN, libraryAction("CATALOGUE"))
        assertEquals(LibraryAction.RUN_INSTALLER, libraryAction("AWAITING_SESSION"))
        assertEquals(LibraryAction.CONFIRM, libraryAction("PENDING"))
        assertEquals(LibraryAction.LOCATE, libraryAction("MISSING"))
        assertEquals(LibraryAction.RETRY, libraryAction("FAILED"))
    }

    @Test
    fun restoreMarkerIsVisibleToTheNextLaunch() {
        val folder = File("build/runtime-profile").apply { deleteRecursively(); mkdirs() }
        RuntimeProfile.writeRestore(folder)
        assertEquals("restore-default", RuntimeProfile.mode(File(folder, RuntimeProfile.FILE).readText()))
    }
}
