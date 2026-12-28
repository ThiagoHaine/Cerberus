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
        assertEquals(
            "install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}",
            args,
        )
        assertFalse(args.contains("pause", ignoreCase = true))
        assertFalse(args.contains("A:\\ -d"))
        assertFalse(args.contains("--components"))
    }

    @Test
    fun guestArgsRunsTheInstallScriptWithoutALooseFgpack() {
        val pack = File("build/fitgirl-staging-nofg").apply { deleteRecursively(); mkdirs() }
        val staging = File(pack, FitGirlExtractor.STAGING)
        val args = FitGirlExtractor.guestArgs(staging, pack)
        assertEquals(
            "install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}",
            args,
        )
        assertFalse(args.contains("--no-script"))
    }

    @Test
    fun launcherBatUsesAbsolutePathsAndLog() {
        val pack = File("build/fitgirl-bat").apply { deleteRecursively(); mkdirs() }
        File(pack, "inner.fgpack").writeBytes(ByteArray(4))
        val bat = FitGirlExtractorTool.writeLauncherBat(pack)
        val text = bat.readText()
        assertTrue(text.contains("install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}"))
        assertFalse(text.contains("mode con"))
        assertFalse(text.contains("--no-script"))
        assertFalse(text.contains("--components"))
        assertFalse(text.contains("2>&1"))
        assertFalse(text.contains(">${FitGirlExtractorTool.OUT_NAME}"))
        assertTrue(text.contains("if exist ${FitGirlExtractorTool.CONSOLE_LOG_NAME} start /b ${FitGirlExtractorTool.CONSOLE_LOG_NAME} ${FitGirlExtractorTool.LOG_NAME} ${FitGirlExtractorTool.CONSOLE_LOG_STOP}"))
        assertTrue(text.contains("${FitGirlExtractorTool.EXE_NAME} install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}\r\n"))
        assertFalse(text.contains("echo("))
        assertFalse(text.contains("cerberus-arc-unpack-con.bat"))
        assertTrue(text.contains("echo exit=%ERR%"))
        assertTrue(text.contains("echo ok"))
        assertFalse(text.contains("%CD%"))
        assertFalse(text.contains("pause", ignoreCase = true))
        assertTrue(FitGirlExtractorTool.isToolName(FitGirlExtractorTool.BAT_NAME))
    }

    @Test
    fun launcherBatRunsTheInstallScriptWithoutFgpack() {
        val pack = File("build/fitgirl-bat-nofg").apply { deleteRecursively(); mkdirs() }
        val bat = FitGirlExtractorTool.writeLauncherBat(pack)
        val text = bat.readText()
        assertTrue(
            text.contains("install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}"),
        )
        assertFalse(text.contains("--no-script"))
        assertFalse(text.contains("cerberus-fg-held"))
        assertFalse(text.contains("CERBERUS_WROTE"))
        assertFalse(text.contains("2>&1"))
        assertTrue(text.contains("if exist ${FitGirlExtractorTool.CONSOLE_LOG_NAME} start /b ${FitGirlExtractorTool.CONSOLE_LOG_NAME} ${FitGirlExtractorTool.LOG_NAME} ${FitGirlExtractorTool.CONSOLE_LOG_STOP}"))
        assertTrue(text.contains("${FitGirlExtractorTool.EXE_NAME} install --no-elevate --memory-limit 4 --jobs 2 . ${FitGirlExtractor.stagingGuest(pack)}\r\n"))
    }

    @Test
    fun finalizeDoesNotPromoteAnotherPackStaging() {
        val root = File("build/fitgirl-cross-pack").apply { deleteRecursively(); mkdirs() }
        val games = File(root, "CustomGames").apply { mkdirs() }
        val stardew = File(games, "Stardew Valley [FitGirl Repack]").apply { mkdirs() }
        val human = File(games, "Human Fall Flat [FitGirl Repack]").apply { mkdirs() }
        writeInno(File(stardew, "setup.exe"))
        File(stardew, "fg-01.bin").writeBytes(ByteArray(16))
        writeInno(File(human, "setup.exe"))
        File(human, "fg-01.bin").writeBytes(ByteArray(16))
        val humanStaging = FitGirlExtractor.stagingDir(human).apply { mkdirs() }
        File(humanStaging, "Human.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(humanStaging, ".cerberus-fg-owner").writeText(human.canonicalFile.absolutePath)

        val stardewReady = FitGirlExtractor.finalizeIfNeeded(stardew)
        assertFalse(File(stardew, "Human.exe").isFile)
        assertTrue(stardewReady.state != InstallState.READY)
        assertTrue(File(humanStaging, "Human.exe").isFile)

        val humanReady = FitGirlExtractor.finalizeIfNeeded(human)
        assertEquals(InstallState.READY, humanReady.state)
        assertEquals("Human.exe", humanReady.executable)
        assertTrue(File(human, "Human.exe").isFile)
        assertFalse(File(stardew, "Human.exe").isFile)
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
    fun guestFailureNoticeLeadsWithTheToolError() {
        val state = """
            state=AWAITING_SESSION
            message=arc-unpack failed:
            scanning fg-01.bin
            error: not enough space on the target drive: need 47.64 GB, 37.50 GB free
            exit=1
            arc-unpack failed with exit 1
        """.trimIndent()
        val notice = DownloadInstallBridge.guestFailureNotice(state)
        assertTrue(notice!!.startsWith("arc-unpack failed:"))
        assertTrue(notice.contains("error: not enough space on the target drive: need 47.64 GB, 37.50 GB free"))
        assertTrue(notice.indexOf("error:") < notice.indexOf("scanning"))
    }

    @Test
    fun guestCloseExplainsAnUnpackThatLeftNoLog() {
        val waiting = "state=AWAITING_SESSION\nmessage=${FitGirlExtractor.MESSAGE}\n"
        val notice = DownloadInstallBridge.guestFailureNotice(waiting)
        val stopped = "The unpacker stopped before it finished. You can try again."
        assertEquals(
            stopped,
            DownloadInstallBridge.guestCloseMessage(
                "AWAITING_SESSION",
                "cerberus-arc-unpack.bat",
                notice,
                stopped,
            ),
        )
        assertEquals(
            null,
            DownloadInstallBridge.guestCloseMessage("AWAITING_SESSION", "Skul.exe", notice, stopped),
        )
        assertEquals(
            null,
            DownloadInstallBridge.guestCloseMessage("READY", "cerberus-arc-unpack.bat", notice, stopped),
        )
    }

    @Test
    fun guestFailureNoticeIgnoresAWaitingMessage() {
        val waiting = "state=AWAITING_SESSION\nmessage=${FitGirlExtractor.MESSAGE}\n"
        assertEquals(null, DownloadInstallBridge.guestFailureNotice(waiting))
        val ready = "state=READY\nmessage=arc-unpack failed:\nerror: stale\n"
        assertEquals(null, DownloadInstallBridge.guestFailureNotice(ready))
    }

    @Test
    fun consoleFitFillsADesktopAndKeepsAMinimum() {
        val desktop = FitGirlExtractorTool.consoleFit(1920, 1080)
        assertEquals(237, desktop.cols)
        assertEquals(64, desktop.lines)
        assertEquals((64 shl 16) or 237, FitGirlExtractorTool.consoleWindowDword(desktop.cols, desktop.lines))
        val tiny = FitGirlExtractorTool.consoleFit(320, 200)
        assertEquals(80, tiny.cols)
        assertEquals(25, tiny.lines)
    }

    private fun writeInno(file: File) {
        val signature = "Inno Setup Setup Data".toByteArray(Charsets.US_ASCII)
        file.writeBytes(byteArrayOf(0x4D, 0x5A) + ByteArray(64) + signature)
    }
}
