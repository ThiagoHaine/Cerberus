package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FitGirlExtractorTest {
    @Test
    fun guestArgsInstallToStagingWithoutPause() {
        val pack = File("build/fitgirl-staging").apply { deleteRecursively(); mkdirs() }
        File(pack, "inner.fgpack").writeBytes(ByteArray(4))
        val staging = File(pack, "cerberus-fg-staging")
        val args = FitGirlExtractor.guestArgs(staging, pack)
        assertEquals("install --no-elevate . cerberus-fg-staging", args)
        assertFalse(args.contains("pause", ignoreCase = true))
        assertFalse(args.contains("A:\\ -d"))
        assertFalse(args.contains("--components"))
    }

    @Test
    fun guestArgsUsesNoScriptWhenFgpackMissing() {
        val pack = File("build/fitgirl-staging-nofg").apply { deleteRecursively(); mkdirs() }
        val staging = File(pack, FitGirlExtractor.STAGING)
        val args = FitGirlExtractor.guestArgs(staging, pack)
        assertEquals("install --no-elevate --no-script --memory-limit 2 . cerberus-fg-staging", args)
    }

    @Test
    fun launcherBatUsesAbsolutePathsAndLog() {
        val pack = File("build/fitgirl-bat").apply { deleteRecursively(); mkdirs() }
        File(pack, "inner.fgpack").writeBytes(ByteArray(4))
        val bat = FitGirlExtractorTool.writeLauncherBat(pack)
        val text = bat.readText()
        assertTrue(text.contains("install --no-elevate . ${FitGirlExtractor.STAGING}"))
        assertTrue(text.contains("mode con cols=%CERBERUS_CON_COLS% lines=%CERBERUS_CON_LINES%"))
        assertFalse(text.contains("--components"))
        // Progress stays on the Wine console; only the exit code is mirrored to the log.
        assertFalse(text.contains("${FitGirlExtractorTool.EXE_NAME} install") && text.contains("2>&1"))
        assertTrue(text.contains("echo exit=%ERR%> ${FitGirlExtractorTool.LOG_NAME}"))
        assertTrue(text.contains("if %ERR%==0 echo ok> \"%~dp0${ExtractCompletion.MARKER}\""))
        assertFalse(text.contains("%CD%"))
        assertFalse(text.contains("pause", ignoreCase = true))
        assertTrue(FitGirlExtractorTool.isToolName(FitGirlExtractorTool.BAT_NAME))
    }

    @Test
    fun launcherBatUsesNoScriptWithoutFgpack() {
        val pack = File("build/fitgirl-bat-nofg").apply { deleteRecursively(); mkdirs() }
        val bat = FitGirlExtractorTool.writeLauncherBat(pack)
        val text = bat.readText()
        assertTrue(
            text.contains("install --no-elevate --no-script --memory-limit 2 . ${FitGirlExtractor.STAGING}"),
        )
    }

    @Test
    fun finalizePromotesStagedGameExeAndCleansTool() {
        val root = File("build/fitgirl-finalize").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        writeInno(File(pack, "setup.exe"))
        File(pack, "fg-01.bin").writeBytes(ByteArray(16))
        File(pack, FitGirlExtractorTool.EXE_NAME).writeBytes(byteArrayOf(0x4D, 0x5A))
        File(pack, FitGirlExtractorTool.LEGACY_EXE_NAME).writeBytes(byteArrayOf(0x4D, 0x5A))
        val staging = File(pack, FitGirlExtractor.STAGING).apply { mkdirs() }
        File(staging, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val ready = FitGirlExtractor.finalizeIfNeeded(pack)
        assertEquals(InstallState.READY, ready.state)
        assertEquals("Game.exe", ready.executable)
        assertTrue(File(pack, "Game.exe").isFile)
        assertFalse(File(pack, FitGirlExtractor.STAGING).exists())
        assertFalse(File(pack, FitGirlExtractorTool.EXE_NAME).exists())
        assertFalse(File(pack, FitGirlExtractorTool.LEGACY_EXE_NAME).exists())
        assertTrue(File(pack, "setup.exe").isFile) // bins/setup may remain; game is what matters
    }

    @Test
    fun auxiliaryNameKeepsExtractorOutOfGameExecutables() {
        assertTrue(PayloadLocator.isAuxiliary("arc-unpack.exe"))
        assertTrue(PayloadLocator.isAuxiliary("fitgirl-extractor.exe"))
        assertFalse(PayloadLocator.isGameExecutable("arc-unpack.exe"))
        assertTrue(FitGirlExtractorTool.isToolName("arc-unpack.exe"))
        assertTrue(FitGirlExtractorTool.isToolName("fitgirl-extractor.exe"))
        assertFalse(FitGirlExtractorTool.isToolName("Skul.exe"))
    }

    @Test
    fun installWineTargetIsX86_64() {
        assertTrue(FitGirlExtractor.INSTALL_WINE_VERSION.contains("x86_64"))
        assertEquals("Box64", FitGirlExtractor.INSTALL_EMULATOR)
    }

    @Test
    fun consoleFitFillsADesktopAndKeepsAMinimum() {
        val desktop = FitGirlExtractorTool.consoleFit(1920, 1080)
        assertTrue(desktop.cols > 80)
        assertTrue(desktop.lines > 25)
        val tiny = FitGirlExtractorTool.consoleFit(320, 200)
        assertEquals(80, tiny.cols)
        assertEquals(25, tiny.lines)
    }

    private fun writeInno(file: File) {
        val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
        file.writeBytes(byteArrayOf(0x4D, 0x5A) + ByteArray(64) + signature)
    }
}
