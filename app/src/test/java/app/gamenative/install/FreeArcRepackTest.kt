package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeArcRepackTest {
    private val inno = "Inno Setup Setup Data (5.4.3)".toByteArray()
    private val arc = byteArrayOf('A'.code.toByte(), 'r'.code.toByte(), 'C'.code.toByte(), 0x01, 0)

    @Test
    fun detectsInnoPlusFreeArcAndLeavesFitGirlAlone() {
        val root = File("build/freearc-detect").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        File(pack, "Setup.exe").writeBytes(inno)
        File(pack, "game-1.bin").writeBytes(arc)
        File(pack, "notes.txt").writeBytes(byteArrayOf(1))
        assertTrue(FreeArcRepackDetector.matches(root))
        assertEquals(listOf("game-1.bin"), FreeArcRepackDetector.volumes(pack).map { it.name })
        assertEquals(InstallState.AWAITING_SESSION, GameInstaller.inspect(pack).state)

        val fitGirl = File(root, "fg").apply { mkdirs() }
        File(fitGirl, "setup.exe").writeBytes(inno)
        File(fitGirl, "fg-01.bin").writeBytes(arc)
        File(fitGirl, "game-1.bin").writeBytes(arc)
        assertTrue(FitGirlRepackDetector.matches(fitGirl))
        assertFalse(FreeArcRepackDetector.matches(fitGirl))
    }

    @Test
    fun rejectsAPlainInstallerAndABinThatIsNotFreeArc() {
        val pack = File("build/freearc-reject").apply { deleteRecursively(); mkdirs() }
        File(pack, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(pack, "game-1.bin").writeBytes(arc)
        assertFalse(FreeArcRepackDetector.matches(pack))
        File(pack, "setup.exe").writeBytes(inno)
        File(pack, "game-1.bin").writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        assertFalse(FreeArcRepackDetector.matches(pack))
    }

    @Test
    fun patchesOnlyThe543SignatureOnACopy() {
        val root = File("build/freearc-sign").apply { deleteRecursively(); mkdirs() }
        val source = File(root, "Setup.exe")
        source.writeBytes("prefix ".toByteArray() + inno + " tail".toByteArray() + inno)
        val original = source.readBytes()
        val copy = File(root, "setup-patched.exe")
        val patch = FreeArcSignature.patchCopy(source, copy)
        assertEquals(2, patch.replacements)
        assertTrue(original.contentEquals(source.readBytes()))
        assertFalse(FreeArcSignature.containsSignature(copy, FreeArcSignature.FROM))
        assertTrue(FreeArcSignature.containsSignature(copy, FreeArcSignature.TO))

        val other = File(root, "other.exe")
        other.writeBytes("Inno Setup Setup Data (5.5.0)".toByteArray())
        val otherCopy = File(root, "other-copy.exe")
        val untouched = FreeArcSignature.patchCopy(other, otherCopy)
        assertEquals(0, untouched.replacements)
        assertTrue(other.readBytes().contentEquals(otherCopy.readBytes()))
    }

    @Test
    fun codecConfigMatchesTheValidatedStagePipeline() {
        val toml = FreeArcCodecConfig.toml("Z:\\pack\\cerberus-freearc\\codecs")
        assertFalse(toml.contains("unarc"))
        assertTrue(toml.contains("header = false"))
        assertTrue(toml.contains("dispack070.exe"))
        assertTrue(toml.contains("delta.exe"))
        assertTrue(toml.contains("cls-lolz_x64.exe"))
        assertTrue(toml.contains("XTool.exe decode -t100p - -"))
        assertTrue(FreeArcCodecConfig.CLS_INI.contains("Memory=256m"))
        assertFalse(FreeArcCodecConfig.CLS_INI.contains("80%"))
        val script = FreeArcExtractorTool.script(
            listOf("game-1.bin", "game-3.bin"),
            "Z:\\data\\user\\0\\app.cerberus\\files\\freearc\\session",
            "Z:\\data\\user\\0\\app.cerberus\\files\\freearc\\session\\out",
        )
        assertTrue(script.contains("extract --no-tune --jobs 1"))
        assertFalse(script.contains("2>&1"))
        assertTrue(script.contains(FitGirlExtractorTool.CONSOLE_LOG_NAME))
        assertTrue(script.contains("innoextract.exe\" --list --silent"))
        assertTrue(script.contains("goto cancelled"))
        assertFalse(script.contains("unarc"))
        assertFalse(script.contains("setup.exe"))
    }

    @Test
    fun logChecksCountsAndDoesNotTreatMissingCrcAsVerified() {
        val log = """
            name=game-3.bin
            game-3.bin  (9.1 MB on disk, 21 files + 3 dirs, 37.3 MB unpacked, unknown checksums)
            game-3.bin #1: 21 files, 37.3 MB in 3s
            0 files CRC OK, 21 complete but not CRC-checked
            exit=0
        """.trimIndent()
        val parsed = FreeArcLog.parse(log, listOf("game-3.bin"))
        assertEquals(0, parsed.exitCode)
        assertTrue(parsed.crcUnverified)
        assertTrue(parsed.countMismatch.isEmpty())
        val mismatch = FreeArcLog.parse(
            log.replace("game-3.bin #1: 21 files", "game-3.bin #1: 20 files"),
            listOf("game-3.bin"),
        )
        assertEquals(listOf("game-3.bin"), mismatch.countMismatch)
        assertTrue(mismatch.extractFailed)
    }

    @Test
    fun mergeKeepsSavesAndRejectsPathsOutsideTheOutput() {
        val root = File("build/freearc-merge").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        val saves = File(pack, "saves").apply { mkdirs() }
        File(saves, "slot.txt").writeText("keep")
        File(pack, "game-1.bin").writeBytes(arc)
        val output = File(root, "out").apply { mkdirs() }
        File(File(output, "bin").apply { mkdirs() }, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        FreeArcExtractor.mergeInto(output, pack)
        assertEquals("keep", File(saves, "slot.txt").readText())
        assertTrue(File(pack, "bin/Game.exe").isFile)
        assertTrue(File(pack, "game-1.bin").isFile)
        val outside = File(root, "outside.exe")
        assertTrue(FreeArcExtractor.escapes(output, outside.apply { writeBytes(byteArrayOf(1)) }))
        assertFalse(FreeArcExtractor.escapes(output, File(output, "bin/Game.exe")))
    }

    @Test
    fun successfulLogMergesTheSessionOutputAndRemovesTheSession() {
        val root = File("build/freearc-ok").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        File(pack, "Setup.exe").writeBytes(inno)
        File(pack, "game-1.bin").writeBytes(arc)
        val saves = File(pack, "saves").apply { mkdirs() }
        File(saves, "slot.txt").writeText("keep")
        val work = File(root, "session").apply { mkdirs() }
        File(pack, FreeArcExtractor.POINTER).writeText(work.absolutePath + "\n")
        File(work, FreeArcExtractorTool.LOG_NAME).writeText(
            """
            game-1.bin  (1 MB on disk, 1 files + 0 dirs, 1 MB unpacked, unknown checksums)
            game-1.bin #1: 1 files, 1 MB in 1s
            0 files CRC OK, 1 complete but not CRC-checked
            exit=0
            """.trimIndent(),
        )
        File(File(work, "out").apply { mkdirs() }, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(pack, FreeArcExtractor.WORK).apply { mkdirs() }, "ignored.txt").writeText("old")
        val result = FreeArcExtractor.finalizeIfNeeded(pack)
        assertEquals(InstallState.READY, result.state)
        assertTrue(result.message.contains("not verified"))
        assertTrue(File(pack, "Game.exe").isFile)
        assertEquals("keep", File(saves, "slot.txt").readText())
        assertTrue(File(pack, "game-1.bin").isFile)
        assertTrue(File(pack, "Setup.exe").isFile)
        assertFalse(work.exists())
        assertFalse(File(pack, FreeArcExtractor.POINTER).exists())
        assertFalse(File(pack, "ignored.txt").exists())
    }

    @Test
    fun failedLogDoesNotPromoteAndCancelIsVisible() {
        val root = File("build/freearc-fail").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        File(pack, "Setup.exe").writeBytes(inno)
        File(pack, "game-1.bin").writeBytes(arc)
        val work = File(root, "session").apply { mkdirs() }
        File(pack, FreeArcExtractor.POINTER).writeText(work.absolutePath + "\n")
        File(work, FreeArcExtractorTool.LOG_NAME).writeText("error=inno\nexit=1\n")
        File(File(work, "out").apply { mkdirs() }, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val result = FreeArcExtractor.finalizeIfNeeded(pack)
        assertEquals(InstallState.FAILED, result.state)
        assertFalse(File(pack, "Game.exe").exists())
        assertTrue(File(pack, "game-1.bin").isFile)
        assertFalse(work.exists())
    }
}
