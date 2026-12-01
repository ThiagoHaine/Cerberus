package app.gamenative.install

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FitGirlRepackDetectorTest {
    @Test
    fun detectsSetupPlusFgBinsAndIgnoresSelectiveByDefault() {
        val root = File("build/fitgirl-detector").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "Rivage").apply { mkdirs() }
        writeInno(File(pack, "setup.exe"))
        File(pack, "fg-01.bin").writeBytes(ByteArray(32))
        File(pack, "fg-02.bin").writeBytes(ByteArray(32))
        File(pack, "fg-selective-ost.bin").writeBytes(ByteArray(8))
        File(File(pack, "MD5").apply { mkdirs() }, "fitgirl-bins.md5").writeText("deadbeef *fg-01.bin\n")

        assertTrue(FitGirlRepackDetector.matches(pack))
        assertEquals(pack.absolutePath, FitGirlRepackDetector.packRoot(pack)?.absolutePath)
        assertEquals(pack.absolutePath, FitGirlRepackDetector.packRoot(root)?.absolutePath)
        assertTrue(FitGirlRepackDetector.hasMd5Manifest(pack))
        assertEquals(
            listOf("fg-01.bin", "fg-02.bin"),
            FitGirlRepackDetector.volumes(pack).map { it.name },
        )
        assertEquals(3, FitGirlRepackDetector.volumes(pack, includeSelective = true).size)
        assertTrue(
            FitGirlRepackDetector.matchesPaths(
                listOf("setup.exe", "fg-01.bin", "MD5/fitgirl-bins.md5"),
            ),
        )
        assertTrue(FitGirlRepackDetector.matchesPaths(listOf("pack/setup.exe", "pack/fg01.bin")))
        assertTrue(FitGirlRepackDetector.matchesPaths(listOf("Setup.exe", "fg_02.bin")))
        assertFalse(FitGirlRepackDetector.matchesPaths(listOf("setup.exe", "data.bin")))
        assertFalse(FitGirlRepackDetector.matches(File(root, "empty").apply { mkdirs() }))
    }

    @Test
    fun redistDxwebsetupIsNotAGameExecutable() {
        assertTrue(PayloadLocator.isAuxiliary("_Redist/dxwebsetup.exe"))
        assertTrue(PayloadLocator.isAuxiliary("_CommonRedist/vcredist_x64.exe"))
        assertFalse(PayloadLocator.isGameExecutable("_Redist/dxwebsetup.exe"))
        assertFalse(PayloadLocator.isGameExecutable("MD5/QuickSFV.EXE"))
    }

    @Test
    fun plainSetupWithoutFgBinsIsNotFitGirl() {
        val root = File("build/fitgirl-detector-plain").apply { deleteRecursively(); mkdirs() }
        val pack = File(root, "gog").apply { mkdirs() }
        writeInno(File(pack, "setup.exe"))
        File(pack, "data.bin").writeBytes(ByteArray(8))
        assertFalse(FitGirlRepackDetector.matches(pack))
    }

    @Test
    fun ansiPathCheckRejectsNonLatin() {
        assertTrue(FitGirlExtractor.isAnsiSafe("C:/Games/Rivage"))
        assertFalse(FitGirlExtractor.isAnsiSafe("C:/Jogos/Rivagé"))
    }

    private fun writeInno(file: File) {
        val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
        file.writeBytes(byteArrayOf(0x4D, 0x5A) + ByteArray(64) + signature)
    }
}
