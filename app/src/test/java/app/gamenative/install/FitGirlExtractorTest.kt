package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FitGirlExtractorTest {
    @Test
    fun guestArgsPointAtStagingAndExcludeSelective() {
        val staging = File("build/fitgirl-staging/.cerberus-fg-staging")
        val args = FitGirlExtractor.guestArgs(staging)
        assertEquals(". -d .cerberus-fg-staging --exclude fg-selective-*", args)
        assertFalse(args.contains("A:\\ -d"))
    }

    @Test
    fun finalizePromotesStagedGameExeAndCleansTool() {
        val root = File("build/fitgirl-finalize").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "pack").apply { mkdirs() }
        writeInno(File(pack, "setup.exe"))
        File(pack, "fg-01.bin").writeBytes(ByteArray(16))
        File(pack, FitGirlExtractorTool.EXE_NAME).writeBytes(byteArrayOf(0x4D, 0x5A))
        val staging = File(pack, FitGirlExtractor.STAGING).apply { mkdirs() }
        File(staging, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))

        val ready = FitGirlExtractor.finalizeIfNeeded(pack)
        assertEquals(InstallState.READY, ready.state)
        assertEquals("Game.exe", ready.executable)
        assertTrue(File(pack, "Game.exe").isFile)
        assertFalse(File(pack, FitGirlExtractor.STAGING).exists())
        assertFalse(File(pack, FitGirlExtractorTool.EXE_NAME).exists())
        assertTrue(File(pack, "setup.exe").isFile) // bins/setup may remain; game is what matters
    }

    @Test
    fun auxiliaryNameKeepsExtractorOutOfGameExecutables() {
        assertTrue(PayloadLocator.isAuxiliary("fitgirl-extractor.exe"))
        assertFalse(PayloadLocator.isGameExecutable("fitgirl-extractor.exe"))
    }

    @Test
    fun installWineTargetIsX86_64() {
        assertTrue(FitGirlExtractor.INSTALL_WINE_VERSION.contains("x86_64"))
        assertEquals("Box64", FitGirlExtractor.INSTALL_EMULATOR)
    }

    private fun writeInno(file: File) {
        val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
        file.writeBytes(byteArrayOf(0x4D, 0x5A) + ByteArray(64) + signature)
    }
}
