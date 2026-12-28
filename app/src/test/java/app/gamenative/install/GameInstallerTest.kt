package app.gamenative.install

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameInstallerTest {
    @Test
    fun severalExecutablesStayPendingUntilOneIsChosen() {
        val root = File("build/installer-test").apply { deleteRecursively(); mkdirs() }
        val empty = File(root, "empty").apply { mkdirs() }
        assertEquals(InstallState.FAILED, GameInstaller.inspect(empty).state)
        assertNull(GameInstaller.inspect(empty).executable)

        val game = File(root, "game").apply { mkdirs() }
        File(game, "CerberusProbe.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(game, "unins000.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val ready = GameInstaller.inspect(game)
        assertEquals(InstallState.READY, ready.state)
        assertEquals("CerberusProbe.exe", ready.executable)

        File(File(game, "bin").apply { mkdirs() }, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val stillReady = GameInstaller.inspect(game)
        assertEquals(InstallState.READY, stillReady.state)
        assertEquals("CerberusProbe.exe", stillReady.executable)
        assertEquals(listOf("CerberusProbe.exe", "bin/setup.exe"), stillReady.executables)

        val chosen = GameInstaller.choose(game, "CerberusProbe.exe", workingDirectory = "bin", launchArgs = "-windowed")
        assertEquals(InstallState.READY, chosen.state)
        assertEquals("CerberusProbe.exe", chosen.executable)
        assertEquals("bin", chosen.workingDirectory)
        assertEquals("-windowed", chosen.launchArgs)

        val gog = File(root, "gog").apply { mkdirs() }
        File(gog, "MinaTheHollower.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(gog, "handler.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val gogReady = GameInstaller.inspect(gog)
        assertEquals(InstallState.READY, gogReady.state)
        assertEquals("MinaTheHollower.exe", gogReady.executable)

        File(game, "Second.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(game, GameInstaller.MARKER).delete()
        val pending = GameInstaller.inspect(game)
        assertEquals(InstallState.PENDING, pending.state)
        assertNull(pending.executable)
    }

    @Test
    fun zipRejectsTraversalAndFindsTheExtractedExecutable() {
        val root = File("build/installer-test-zip").apply { deleteRecursively(); mkdirs() }
        val safe = zip(root, "safe.zip", "bin/Game.exe" to byteArrayOf(0x4D, 0x5A))
        val extracted = File(root, "out")
        val ready = ArchiveExtractor.extractZip(safe, extracted, availableBytes = 1024 * 1024)
        assertEquals(InstallState.READY, ready.state)
        assertEquals("bin/Game.exe", ready.executable)

        val hostile = zip(root, "hostile.zip", "../outside.exe" to byteArrayOf(0x4D, 0x5A))
        val blocked = ArchiveExtractor.extractZip(hostile, File(root, "blocked"), availableBytes = 1024 * 1024)
        assertEquals(InstallState.FAILED, blocked.state)
        assertTrue(blocked.message.contains("unsafe"))
        assertNull(ArchiveExtractor.safeChild(File(root, "blocked"), "../outside.exe"))

        val withDirs = zip(
            root,
            "dirs.zip",
            "Game/" to ByteArray(0),
            "Game/Game.exe" to byteArrayOf(0x4D, 0x5A),
        )
        val fromDirs = ArchiveExtractor.extractZip(withDirs, File(root, "dirs-out"), availableBytes = 1024 * 1024)
        assertEquals(InstallState.READY, fromDirs.state)
        assertEquals("Game/Game.exe", fromDirs.executable)
        val dir = ArchiveExtractor.safeChild(File(root, "dirs-out"), "Brotato - Soundtrack/")
        assertEquals("Brotato - Soundtrack", dir?.name)
    }

    private fun zip(root: File, name: String, vararg entries: Pair<String, ByteArray>): File {
        val file = File(root, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (entryName, bytes) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }
}
