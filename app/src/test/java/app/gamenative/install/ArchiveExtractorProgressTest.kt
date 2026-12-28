package app.gamenative.install

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveExtractorProgressTest {
    @Test
    fun byteFractionFollowsTheBytesThatWereActuallyRead() {
        assertEquals(0f, ArchiveExtractor.byteFraction(0, 1_000), 0f)
        assertEquals(0f, ArchiveExtractor.byteFraction(10, 0), 0f)
        assertEquals(0.05f, ArchiveExtractor.byteFraction(50, 1_000), 0.001f)
        assertEquals(0.5f, ArchiveExtractor.byteFraction(500, 1_000), 0.001f)
        assertEquals(1f, ArchiveExtractor.byteFraction(5_000, 1_000), 0f)
    }

    @Test
    fun splitVolumesCountTowardTheSameBar() {
        val root = File("build/archive-progress-peers").apply { deleteRecursively(); mkdirs() }
        val first = File(root, "Game.part1.rar").apply { writeBytes(ByteArray(100)) }
        File(root, "Game.part2.rar").apply { writeBytes(ByteArray(300)) }
        File(root, "Other.rar").apply { writeBytes(ByteArray(900)) }
        assertEquals(400L, ArchiveExtractor.archiveByteSpan(first))
        assertEquals(listOf("Game.part1.rar", "Game.part2.rar"), ArchiveExtractor.archivePeers(first).map { it.name })

        val rar = File(root, "Pack.rar").apply { writeBytes(ByteArray(10)) }
        File(root, "Pack.r00").apply { writeBytes(ByteArray(20)) }
        assertEquals(30L, ArchiveExtractor.archiveByteSpan(rar))

        val alone = File(root, "Only.zip").apply { writeBytes(ByteArray(7)) }
        assertEquals(7L, ArchiveExtractor.archiveByteSpan(alone))
    }

    @Test
    fun compressedZipProgressFollowsUncompressedBytes() {
        val root = File("build/archive-progress-zip").apply { deleteRecursively(); mkdirs() }
        val payload = ByteArray(200_000) { 7 }
        val archive = File(root, "fat.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("Game.exe"))
            zip.write(payload)
            zip.closeEntry()
        }
        assertTrue(archive.length() < payload.size / 5)
        val samples = mutableListOf<Float>()
        val extracted = ArchiveExtractor.extractZip(
            archive,
            File(root, "out"),
            availableBytes = payload.size * 2L,
            fraction = { samples += it },
        )
        assertEquals(InstallState.READY, extracted.state)
        assertTrue(samples.isNotEmpty())
        assertTrue(samples.first() < 0.2f)
        assertTrue(samples.any { it in 0.4f..0.7f })
        assertTrue(samples.last() > 0.95f)
    }
}
