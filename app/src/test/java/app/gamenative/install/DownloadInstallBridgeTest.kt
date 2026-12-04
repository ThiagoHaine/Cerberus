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
        assertTrue(File(cancelRoot, "game.zip").isFile)
    }

    @Test
    fun nestedArchiveAndASingleFileAreInstalledFromTheRecordedDirectory() {
        val root = File("build/install-bridge-nested").apply { deleteRecursively(); mkdirs() }
        val save = File(root, "faa61fb3").apply { mkdirs() }
        File(save, "resume.data").writeText("engine")
        val nested = File(save, "Terraria Jogo").apply { mkdirs() }
        zip(nested, "Terraria.v1.4.5.3.zip", "bin/Game.exe" to byteArrayOf(0x4D, 0x5A))
        val extracted = DownloadInstallBridge.execute(
            DownloadInstallBridge.plan(save, save, availableBytes = 10_000),
            removeArchives = false,
        )
        assertEquals(InstallState.READY, extracted.state)
        assertEquals("bin/Game.exe", extracted.executable)
        assertTrue(File(nested, "Terraria.v1.4.5.3.zip").isFile)
        assertTrue(File(save, "resume.data").isFile)

        val loose = File(root, "loose.zip")
        zip(root, "loose.zip", "Solo.exe" to byteArrayOf(0x4D, 0x5A))
        val fromFile = DownloadInstallBridge.plan(loose, root, availableBytes = 10_000)
        assertEquals(PayloadKind.ARCHIVE, fromFile.kind)
        assertEquals(loose.absolutePath, fromFile.archives.single().absolutePath)

        val missing = DownloadInstallBridge.plan(File(root, "absent"), root, availableBytes = 10_000)
        assertEquals("The download folder is missing", missing.failure)
        val empty = File(root, "empty").apply { mkdirs() }
        File(empty, "resume.data").writeText("engine")
        val noPayload = DownloadInstallBridge.execute(DownloadInstallBridge.plan(empty, empty, availableBytes = 10_000))
        assertEquals(InstallState.FAILED, noPayload.state)
        assertFalse(noPayload.message.contains("missing"))
    }

    @Test
    fun installerToolsDoNotBecomeTheGameAndMsiUsesMsiexec() {
        val root = File("build/install-bridge-installer").apply { deleteRecursively(); mkdirs() }
        val folder = File(root, "Stardew Valley [FitGirl Repack]").apply { mkdirs() }
        File(folder, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(folder, "MD5").apply { mkdirs() }, "QuickSFV.EXE").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(folder, "_Redist").apply { mkdirs() }, "dxwebsetup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val waiting = DownloadInstallBridge.execute(DownloadInstallBridge.plan(folder, folder, availableBytes = 10_000))
        assertEquals(InstallState.AWAITING_SESSION, waiting.state)
        assertEquals("setup.exe", waiting.executable)
        assertEquals(InstallState.AWAITING_SESSION, GameInstaller.inspect(folder).state)
        assertFalse(PayloadLocator.isGameExecutable("_Redist/dxwebsetup.exe"))

        val msiFolder = File(root, "msi").apply { mkdirs() }
        File(msiFolder, "Game Setup.msi").writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte()))
        val msi = DownloadInstallBridge.plan(msiFolder, msiFolder, availableBytes = 10_000)
        assertEquals(PayloadKind.WINDOWS_INSTALLER, msi.kind)
        assertEquals("msiexec /i A:\\Game\\ Setup.msi", WindowsGuestCommand.argument("Game Setup.msi"))
        assertEquals("A:\\Stardew\\ Valley.exe", WindowsGuestCommand.desktopProgram("Stardew Valley.exe"))
        assertEquals("A:\\setup.exe", WindowsGuestCommand.argument("setup.exe"))
        assertEquals(
            "A:\\setup_undertale_1.08_(18328).exe",
            WindowsGuestCommand.argument("setup_undertale_1.08_(18328).exe"),
        )

        val fitGirl = File(root, "fitgirl").apply { mkdirs() }
        val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
        File(fitGirl, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A) + ByteArray(64) + signature)
        File(fitGirl, "fg-01.bin").writeBytes(byteArrayOf(1))
        assertTrue(FitGirlRepackDetector.matches(fitGirl))
        val traditional = DownloadInstallBridge.beginWindowsInstaller(fitGirl)
        assertEquals(InstallState.INSTALLING, traditional.state)
        assertEquals("setup.exe", traditional.executable)
        assertTrue(GameInstaller.isUserConfirmed(fitGirl))
        val marker = File(fitGirl, GameInstaller.MARKER).readText()
        assertTrue(marker.contains("executable=setup.exe"))
        assertTrue(marker.contains("confirmed=true"))

        val parts = File(root, "parts").apply { mkdirs() }
        File(parts, "game.7z.001").writeBytes(byteArrayOf(1))
        File(parts, "game.7z.002").writeBytes(byteArrayOf(2))
        File(parts, "resume.data").writeText("engine")
        val multipart = DownloadInstallBridge.plan(parts, parts, availableBytes = 10_000)
        assertEquals(PayloadKind.ARCHIVE, multipart.kind)
        assertEquals(listOf("game.7z.001"), multipart.archives.map { it.name })

        val gog = File(root, "gog").apply { mkdirs() }
        File(gog, "setup_brotato.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(gog, "DLC").apply { mkdirs() }, "setup_brotato_dlc.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        zip(File(gog, "Bonus").apply { mkdirs() }, "Soundtrack.zip", "Soundtrack/" to ByteArray(0), "Soundtrack/Theme.mp3" to byteArrayOf(1, 2, 3))
        val besideInstaller = DownloadInstallBridge.plan(gog, gog, availableBytes = 10_000)
        assertEquals(PayloadKind.WINDOWS_INSTALLER, besideInstaller.kind)
        assertTrue(besideInstaller.archives.isEmpty())
        val waitingForSetup = DownloadInstallBridge.execute(besideInstaller)
        assertEquals(InstallState.AWAITING_SESSION, waitingForSetup.state)
        assertTrue(File(gog, "Bonus/Soundtrack.zip").isFile)
        assertFalse(File(gog, "Soundtrack/Theme.mp3").exists())

        val packedWithSetup = File(root, "zip-and-setup").apply { mkdirs() }
        File(packedWithSetup, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        zip(packedWithSetup, "game.zip", "bin/Game.exe" to byteArrayOf(0x4D, 0x5A))
        val stillArchive = DownloadInstallBridge.plan(packedWithSetup, packedWithSetup, availableBytes = 10_000)
        assertEquals(PayloadKind.ARCHIVE, stillArchive.kind)
        assertEquals(listOf("game.zip"), stillArchive.archives.map { it.name })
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
