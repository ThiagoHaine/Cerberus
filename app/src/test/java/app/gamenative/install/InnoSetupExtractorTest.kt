package app.gamenative.install

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InnoSetupExtractorTest {
    @Test
    fun detectsTheInnoSignatureInsideTheFirstMegabyte() {
        val file = File.createTempFile("setup", ".exe")
        file.writeBytes(ByteArray(80_000) { 0 } + "Inno Setup Setup Data (5.5.7)".toByteArray())
        assertTrue(InnoSetupExtractor.isInno(file))
        file.delete()
    }

    @Test
    fun ignoresAnOrdinaryExecutable() {
        val file = File.createTempFile("game", ".exe")
        file.writeBytes(byteArrayOf(0x4D, 0x5A, 0, 0, 0))
        assertFalse(InnoSetupExtractor.isInno(file))
        file.delete()
    }
}
