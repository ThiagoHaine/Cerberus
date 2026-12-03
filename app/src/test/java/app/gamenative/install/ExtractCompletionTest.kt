package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractCompletionTest {
    @Test
    fun markerPicksTheSteamExecutableInsideASubfolder() {
        val folder = folder("steam-match")
        File(folder, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(folder, ExtractCompletion.MARKER).writeText("ok")
        val bin = File(folder, "bin/x64").apply { mkdirs() }
        File(bin, "GameUpdate.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(bin, "CerberusProbe.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val ready = ExtractCompletion.apply(folder, "Bin/X64/CerberusProbe.exe")
        assertEquals(InstallState.READY, ready?.state)
        assertEquals("bin/x64/CerberusProbe.exe", ready?.executable)
    }

    @Test
    fun missingSteamNameStaysPlayableAndAsksOnFirstLaunch() {
        val folder = folder("ask")
        File(folder, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(folder, ExtractCompletion.MARKER).writeText("ok")
        File(File(folder, "bin").apply { mkdirs() }, "Alpha.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(folder, "Beta.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(folder, "cerberus-arc-unpack.bat").writeText("@echo off")

        val pending = ExtractCompletion.apply(folder, "DoesNotExist.exe")
        assertEquals(InstallState.PENDING, pending?.state)
        assertNull(pending?.executable)
        val choices = ExtractCompletion.pickerExecutables(GameInstaller.scanExecutables(folder))
        assertEquals(listOf("Beta.exe", "bin/Alpha.exe"), choices)
        assertFalse(choices.any { it.contains("setup", ignoreCase = true) })
        assertFalse(choices.any { it.endsWith(".bat", ignoreCase = true) })
    }

    @Test
    fun singleExecutableIsChosenWhenSteamHasNoName() {
        val folder = folder("single")
        File(folder, ExtractCompletion.MARKER).writeText("ok")
        File(folder, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(folder, "game").apply { mkdirs() }, "Only.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val ready = ExtractCompletion.apply(folder, null)
        assertEquals(InstallState.READY, ready?.state)
        assertEquals("game/Only.exe", ready?.executable)
    }

    @Test
    fun withoutTheMarkerNothingIsPromoted() {
        val folder = folder("plain")
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        assertNull(ExtractCompletion.apply(folder, "Game.exe"))
    }

    @Test
    fun manualAwaitingWinsOverAFinishedExtract() {
        val folder = folder("manual")
        File(folder, ExtractCompletion.MARKER).writeText("ok")
        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        ExtractCompletion.writeOverride(folder, ExtractCompletion.AWAITING)
        val waiting = ExtractCompletion.apply(folder, "Game.exe")
        assertEquals(InstallState.AWAITING_SESSION, waiting?.state)
        ExtractCompletion.writeOverride(folder, ExtractCompletion.INSTALLED)
        val installed = ExtractCompletion.apply(folder, "Game.exe")
        assertEquals(InstallState.READY, installed?.state)
        assertEquals("Game.exe", installed?.executable)
    }

    @Test
    fun confirmedExecutableStaysWhenSteamNamesAnotherFile() {
        val folder = folder("confirmed")
        File(folder, ExtractCompletion.MARKER).writeText("ok")
        File(folder, "Alpha.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(folder, "Beta.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        GameInstaller.choose(folder, "Beta.exe", confirmed = true)

        val kept = ExtractCompletion.apply(folder, "Alpha.exe")
        assertEquals(InstallState.READY, kept?.state)
        assertEquals("Beta.exe", kept?.executable)
    }

    @Test
    fun freeArcScriptWritesTheMarkerOnlyOnSuccess() {
        val script = FreeArcExtractorTool.script(listOf("data.bin"), "Z:\\work", "Z:\\out")
        val success = script.substringBefore(":inno_fail")
        val failure = script.substringAfter(":inno_fail")
        assertTrue(success.contains("echo ok> \"%~dp0${ExtractCompletion.MARKER}\""))
        assertFalse(failure.contains(ExtractCompletion.MARKER))
    }

    private fun folder(name: String): File =
        File("build/extract-completion-$name").apply { deleteRecursively(); mkdirs() }
}
