package app.gamenative.gamefixes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HighVaMemoryBaseFixTest {
    @Test
    fun findsMovabsWithTwoToTheFortyImmediate() {
        val imm = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(HighVaMemoryBaseFix.OLD_BASE)
            .array()
        // Two independent REX.W movabs sites (rcx then rax), matching Portal Knights' encoding.
        val code = byteArrayOf(
            0x90.toByte(),
            0x48.toByte(), 0xB9.toByte(),
            imm[0], imm[1], imm[2], imm[3], imm[4], imm[5], imm[6], imm[7],
            0x90.toByte(),
            0x48.toByte(), 0xB8.toByte(),
            imm[0], imm[1], imm[2], imm[3], imm[4], imm[5], imm[6], imm[7],
        )
        val sites = HighVaMemoryBaseFix.findMovabsImmSites(code, imm)
        assertEquals(listOf(1, 12), sites)
    }

    @Test
    fun ignoresUnrelatedImmediates() {
        val wanted = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(HighVaMemoryBaseFix.OLD_BASE)
            .array()
        val other = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(0x20000000000L)
            .array()
        val code = byteArrayOf(
            0x48.toByte(), 0xB8.toByte(),
            other[0], other[1], other[2], other[3], other[4], other[5], other[6], other[7],
        )
        assertTrue(HighVaMemoryBaseFix.findMovabsImmSites(code, wanted).isEmpty())
    }
}
