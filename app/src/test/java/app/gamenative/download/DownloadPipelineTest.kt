package app.gamenative.download

import app.gamenative.install.ArchiveExtractor
import app.gamenative.install.InstallState
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPipelineTest {
    @Test
    fun onlyMagnetsAndTorrentDocumentsAreAccepted() {
        assertTrue(DownloadProtocol.isBitTorrent("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"))
        assertTrue(DownloadProtocol.isBitTorrent("https://example.test/game.torrent"))
        assertTrue(DownloadProtocol.isBitTorrent("/storage/game.torrent"))
        assertFalse(DownloadProtocol.isBitTorrent("https://example.test/game.zip"))
        assertFalse(DownloadProtocol.isBitTorrent("https://mega.nz/file/abc"))
        assertFalse(DownloadProtocol.isBitTorrent("https://gofile.io/d/abc"))
        assertFalse(DownloadProtocol.isMagnet("https://example.test/game.torrent"))
    }

    @Test
    fun classifiesPortableArchivesInstallersImagesAndMixtures() {
        val portable = DownloadMetadataAnalyzer.analyze(
            listOf(
                file(0, "Game/Game.exe", 10),
                file(1, "Game/UnityPlayer.dll", 10),
                file(2, "Game/Game_Data/resources.assets", 10),
                file(3, "Game/_CommonRedist/vcredist.exe", 4),
            ),
        )
        assertEquals(InstallationStrategy.DIRECT, portable.strategy)
        assertTrue(portable.evidence.contains("unity"))
        assertTrue(portable.warnings.contains(DownloadMetadataAnalyzer.WARNING_REDIST))

        val zip = DownloadMetadataAnalyzer.analyze(listOf(file(0, "Game.zip", 25)))
        assertEquals(InstallationStrategy.NATIVE_ARCHIVE, zip.strategy)
        assertTrue(zip.recommendedFreeBytes >= 50)

        val parts = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "Game.part1.rar", 10), file(1, "Game.part2.rar", 10)),
        )
        assertEquals(InstallationStrategy.NATIVE_ARCHIVE, parts.strategy)
        assertEquals(1, parts.groups.size)
        assertTrue(parts.groups.single().complete)

        val seven = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "Game.7z.001", 10), file(1, "Game.7z.002", 10)),
        )
        assertEquals("7z", seven.groups.single().format)

        val splitZip = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "Game.zip", 10), file(1, "Game.z01", 10)),
        )
        assertEquals(listOf(0, 1), splitZip.groups.single().indexes)

        val installer = DownloadMetadataAnalyzer.analyze(listOf(file(0, "setup.exe", 20), file(1, "data.bin", 20)))
        assertEquals(InstallationStrategy.WINDOWS_INSTALLER, installer.strategy)
        assertTrue(installer.warnings.contains(DownloadMetadataAnalyzer.WARNING_WINDOWS))

        val fitGirl = DownloadMetadataAnalyzer.analyze(
            listOf(
                file(0, "setup.exe", 20),
                file(1, "fg-01.bin", 200),
                file(2, "fg-02.bin", 200),
                file(3, "MD5/fitgirl-bins.md5", 1),
            ),
        )
        assertEquals(InstallationStrategy.NATIVE_INSTALLER, fitGirl.strategy)
        assertTrue(fitGirl.evidence.contains("fitgirl-repack"))
        assertTrue(fitGirl.warnings.contains(DownloadMetadataAnalyzer.WARNING_ARCHIVE))
        assertFalse(fitGirl.warnings.contains(DownloadMetadataAnalyzer.WARNING_WINDOWS))
        assertEquals("FitGirl", fitGirl.formatLabel)

        // Redist .exe/.dll noise must not steal FitGirl into UNKNOWN/DIRECT.
        val fitGirlNoisy = DownloadMetadataAnalyzer.analyze(
            listOf(
                file(0, "Game [FitGirl Repack]/setup.exe", 20),
                file(1, "Game [FitGirl Repack]/fg-01.bin", 200),
                file(2, "Game [FitGirl Repack]/_CommonRedist/VC_redist.x64.exe", 10),
                file(3, "Game [FitGirl Repack]/_CommonRedist/d3dcompiler_47.dll", 10),
                file(4, "Game [FitGirl Repack]/optional/extra.zip", 80),
            ),
        )
        assertEquals(InstallationStrategy.NATIVE_INSTALLER, fitGirlNoisy.strategy)
        assertTrue(fitGirlNoisy.evidence.contains("fitgirl-repack"))

        val fitGirlNoHyphen = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "setup.exe", 20), file(1, "fg01.bin", 200)),
        )
        assertEquals(InstallationStrategy.NATIVE_INSTALLER, fitGirlNoHyphen.strategy)

        val iso = DownloadMetadataAnalyzer.analyze(listOf(file(0, "Game.iso", 100)))
        assertEquals(InstallationStrategy.DISK_IMAGE, iso.strategy)

        val mixed = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "Game.exe", 10), file(1, "Game.dll", 10), file(2, "Game.zip", 80)),
        )
        assertEquals(InstallationStrategy.UNKNOWN, mixed.strategy)

        val unknown = DownloadMetadataAnalyzer.analyze(listOf(file(0, "readme.txt", 1)))
        assertEquals(InstallationStrategy.UNKNOWN, unknown.strategy)

        val partial = DownloadMetadataAnalyzer.analyze(
            listOf(file(0, "Game.part1.rar", 10), file(1, "Game.part2.rar", 10)),
            selected = setOf(0),
        )
        assertTrue(partial.warnings.contains(DownloadMetadataAnalyzer.WARNING_PARTIAL))
    }

    @Test
    fun resolverPrefersOfficialUnityAndShippingBuildsOverTools() {
        val paths = listOf(
            "setup.exe",
            "bin/Redist/vcredist.exe",
            "Game/Binaries/Win64/Game-Win64-Shipping.exe",
            "Game/Game.exe",
        )
        val ranked = GameExecutableResolver.rank("Game", paths, officialPath = "Game/Game.exe")
        assertEquals("Game/Game.exe", ranked.first().relativePath)
        val shipping = GameExecutableResolver.rank("Something Else", paths)
        assertEquals("Game/Binaries/Win64/Game-Win64-Shipping.exe", shipping.first().relativePath)
        assertTrue(shipping.last().relativePath.endsWith("vcredist.exe") || shipping.last().relativePath.endsWith("setup.exe"))
        assertNull(
            GameExecutableResolver.select(
                "Stardew Valley",
                listOf("setup.exe", "MD5/QuickSFV.EXE"),
                officialPath = "Stardew Valley.exe",
            ),
        )
        assertEquals(
            "MinaTheHollower.exe",
            GameExecutableResolver.select(
                "Mina the Hollower",
                listOf("MinaTheHollower.exe", "handler.exe"),
            )?.relativePath,
        )
    }

    @Test
    fun launchCacheRoundTripsAndStaysEmptyWithoutASource() {
        val dir = File("build/launch-cache").apply { deleteRecursively(); mkdirs() }
        val provider = GameLaunchMetadataProvider(dir)
        assertNull(provider.cached(570))
        provider.remember(
            570,
            listOf(LaunchOption("Bin/Game.exe", "Bin", "-windowed", "windows")),
            origin = "test",
            fetchedAt = 10,
        )
        val cached = provider.cached(570)
        assertEquals("Bin/Game.exe", cached?.options?.single()?.executable)
        assertEquals("test", cached?.origin)
    }

    @Test
    fun passwordBitAndHostilePathsDoNotExtract() {
        val root = File("build/native-archive").apply { deleteRecursively(); mkdirs() }
        val zip = File(root, "locked.zip")
        ZipOutputStream(zip.outputStream()).use { output ->
            output.putNextEntry(ZipEntry("Game.exe"))
            output.write(byteArrayOf(0x4D, 0x5A))
            output.closeEntry()
        }
        val bytes = zip.readBytes()
        bytes[6] = (bytes[6].toInt() or 1).toByte()
        zip.writeBytes(bytes)
        val locked = ArchiveExtractor.extract(zip, File(root, "out-locked"), availableBytes = 10_000)
        assertEquals(InstallState.FAILED, locked.state)
        assertEquals(app.gamenative.install.DownloadInstallBridge.PASSWORD_REQUIRED, locked.message)
        val attempted = ArchiveExtractor.extract(
            zip,
            File(root, "out-password"),
            availableBytes = 10_000,
            password = "secret",
        )
        assertEquals(InstallState.FAILED, attempted.state)
        assertFalse(File(root, "out-password").listFiles().orEmpty().any { it.name == "Game.exe" })

        val hostile = File(root, "bad.zip")
        ZipOutputStream(hostile.outputStream()).use { output ->
            output.putNextEntry(ZipEntry("../outside.exe"))
            output.write(byteArrayOf(0x4D, 0x5A))
            output.closeEntry()
        }
        val blocked = ArchiveExtractor.extract(hostile, File(root, "out-bad"), availableBytes = 10_000)
        assertEquals(InstallState.FAILED, blocked.state)
        assertFalse(File(root, "outside.exe").exists())
    }

    private fun file(index: Int, path: String, bytes: Long) = ContentFile(index, path, bytes)
}
