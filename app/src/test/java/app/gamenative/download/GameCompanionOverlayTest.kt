package app.gamenative.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameCompanionOverlayTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun mergesSiblingFixRepairOntoSelectedGameRoot() {
        val extracted = temp.newFolder("download")
        val gameRoot = File(extracted, "Raft").apply { mkdirs() }
        File(gameRoot, "Raft.exe").writeBytes(ByteArray(8))
        File(gameRoot, "Raft_Data/Managed").mkdirs()
        File(gameRoot, "Raft_Data/Managed/PlayFab.dll").writeBytes(ByteArray(20))
        File(gameRoot, "OnlineFix64.dll").writeBytes(ByteArray(10))

        File(extracted, "dlllist.txt").writeText("OnlineFix64.dll\n")
        File(extracted, "OnlineFix64.dll").writeBytes(ByteArray(12))
        File(extracted, "winmm.dll").writeBytes(ByteArray(6))
        File(extracted, "Raft_Data/Managed").mkdirs()
        File(extracted, "Raft_Data/Managed/PlayFab.dll").writeBytes(ByteArray(15))

        val result = GameCompanionOverlay.apply(extracted, gameRoot, keepBackup = true)

        assertTrue(result.applied.isNotEmpty())
        assertEquals(15, File(gameRoot, "Raft_Data/Managed/PlayFab.dll").length())
        assertEquals(12, File(gameRoot, "OnlineFix64.dll").length())
        assertEquals(6, File(gameRoot, "winmm.dll").length())
        assertTrue(File(gameRoot, ".cerberus-patch-backup/companion-overlay/Raft_Data/Managed/PlayFab.dll").isFile)
        assertEquals(20, File(gameRoot, ".cerberus-patch-backup/companion-overlay/Raft_Data/Managed/PlayFab.dll").length())
    }

    @Test
    fun mergesNamedPatchFolderByNameBoost() {
        val extracted = temp.newFolder("download2")
        val gameRoot = File(extracted, "Game").apply { mkdirs() }
        File(gameRoot, "Game.exe").writeBytes(ByteArray(4))
        File(gameRoot, "version.dll").writeBytes(ByteArray(3))

        val patch = File(extracted, "Fix Repair").apply { mkdirs() }
        File(patch, "version.dll").writeBytes(ByteArray(9))

        val result = GameCompanionOverlay.apply(extracted, gameRoot, keepBackup = false)
        assertTrue(result.sources.contains("Fix Repair"))
        assertEquals(9, File(gameRoot, "version.dll").length())
    }
}
