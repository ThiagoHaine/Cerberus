package app.gamenative.install

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadInstallBridgeTest {
    @Test
    fun portableFolderBecomesReadyAndAHostileArchiveKeepsExistingSaves() {
        val root = File("build/install-bridge").apply { deleteRecursively(); mkdirs() }
        val portable = File(root, "portable").apply { mkdirs() }
        File(portable, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val ready = DownloadInstallBridge.execute(DownloadInstallBridge.plan(portable, portable, availableBytes = 10_000))
        assertEquals(InstallState.READY, ready.state)
        assertEquals("Game.exe", ready.executable)

        val game = File(root, "packed").apply { mkdirs() }
        File(File(game, "saves").apply { mkdirs() }, "slot.txt").writeText("keep")
        val safe = zip(game, "game.zip", "bin/Game.exe" to byteArrayOf(0x4D, 0x5A))
        val extracted = DownloadInstallBridge.execute(DownloadInstallBridge.plan(game, game, availableBytes = 10_000))
        assertEquals(InstallState.READY, extracted.state)
        assertEquals("keep", File(game, "saves/slot.txt").readText())
        assertTrue(File(game, "bin/Game.exe").isFile)
        safe.delete()

        val hostileRoot = File(root, "hostile").apply { mkdirs() }
        File(File(hostileRoot, "saves").apply { mkdirs() }, "slot.txt").writeText("keep")
        zip(hostileRoot, "bad.zip", "../outside.exe" to byteArrayOf(0x4D, 0x5A))
        val blocked = DownloadInstallBridge.execute(DownloadInstallBridge.plan(hostileRoot, hostileRoot, availableBytes = 10_000))
        assertEquals(InstallState.FAILED, blocked.state)
        assertEquals("keep", File(hostileRoot, "saves/slot.txt").readText())
        assertFalse(File(root, "outside.exe").exists())
    }

    @Test
    fun installerStaysUnreadyUntilConfirmedAndADeadProcessDoesNotMarkReady() {
        val root = File("build/install-bridge-setup").apply { deleteRecursively(); mkdirs() }
        val folder = File(root, "setup").apply { mkdirs() }
        File(folder, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(folder, "saves").apply { mkdirs() }, "slot.txt").writeText("keep")
        val waiting = DownloadInstallBridge.execute(DownloadInstallBridge.plan(folder, folder, availableBytes = 10_000))
        assertEquals(InstallState.AWAITING_SESSION, waiting.state)
        assertFalse(waiting.state == InstallState.READY)

        val running = DownloadInstallBridge.beginInteractive(folder)
        assertEquals(InstallState.INSTALLING, running.state)
        val interrupted = DownloadInstallBridge.reconcile(folder)
        assertEquals(InstallState.FAILED, interrupted.state)
        assertTrue(File(folder, "setup.exe").isFile)
        assertEquals("keep", File(folder, "saves/slot.txt").readText())

        File(folder, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val confirmed = DownloadInstallBridge.confirmInteractive(folder, "Game.exe", workingDirectory = "", launchArgs = "-windowed")
        assertEquals(InstallState.READY, confirmed.state)
        assertEquals("Game.exe", confirmed.executable)
        assertEquals("-windowed", confirmed.launchArgs)
    }

    @Test
    fun missingSpaceAndCancellationDoNotCreateAReadyInstall() {
        val root = File("build/install-bridge-space").apply { deleteRecursively(); mkdirs() }
        val folder = File(root, "full").apply { mkdirs() }
        zip(folder, "game.zip", "Game.exe" to byteArrayOf(0x4D, 0x5A, 0x01, 0x02, 0x03, 0x04))
        val noSpace = DownloadInstallBridge.execute(DownloadInstallBridge.plan(folder, folder, availableBytes = 1))
        assertEquals(InstallState.FAILED, noSpace.state)
        assertTrue(noSpace.message.contains("space"))
        assertFalse(File(folder, "Game.exe").exists())

        val cancelRoot = File(root, "cancel").apply { mkdirs() }
        zip(cancelRoot, "game.zip", "Game.exe" to byteArrayOf(0x4D, 0x5A))
        val cancelled = DownloadInstallBridge.execute(
            DownloadInstallBridge.plan(cancelRoot, cancelRoot, availableBytes = 10_000),
            cancelled = { true },
        )
        assertEquals(InstallState.FAILED, cancelled.state)
        assertFalse(File(cancelRoot, "Game.exe").exists())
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
