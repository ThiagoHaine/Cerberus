package app.gamenative.download

import app.gamenative.install.CompatibilityState
import app.gamenative.install.GameInstaller
import app.gamenative.install.InstallJournal
import app.gamenative.install.InstallPhase
import app.gamenative.install.InstallState
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamAppInfoTest {
    private val celeste = """
        {"status":"success","data":{"504230":{
          "common":{"name":"Celeste","type":"Game"},
          "config":{"installdir":"Celeste","launch":{
            "0":{"executable":"Celeste.exe","type":"default","config":{"oslist":"windows"}},
            "1":{"executable":"Celeste.app/Contents/MacOS/Celeste","config":{"oslist":"macos"}},
            "2":{"executable":"./Celeste","config":{"oslist":"linux"}}
          }}
        }}}
    """.trimIndent()

    @Test
    fun parserKeepsTheWindowsLaunchAheadOfOtherSystems() {
        val info = SteamAppInfoParser.parse(celeste, 504230)
        assertEquals("Celeste", info?.name)
        assertEquals("Celeste", info?.installDir)
        assertEquals("Celeste.exe", info?.primaryWindowsLaunch()?.executable)
        assertEquals(3, info?.launches?.size)
    }

    @Test
    fun parserReadsArgumentsWorkingDirectoryAndArchitecture() {
        val body = """
            {"status":"success","data":{"10":{"common":{"name":"Open Game"},"config":{"installdir":"Open",
              "launch":{"0":{"executable":"bin/Open.exe","arguments":"-windowed","workingdir":"bin",
                "description":"Windowed","type":"default","config":{"oslist":"windows","osarch":"64"}}}}}}}
        """.trimIndent()
        val launch = SteamAppInfoParser.parse(body, 10)?.primaryWindowsLaunch()
        assertEquals("bin/Open.exe", launch?.executable)
        assertEquals("-windowed", launch?.arguments)
        assertEquals("bin", launch?.workingDirectory)
        assertEquals("64", launch?.architecture)
    }

    @Test
    fun clientIconPrefersTheSquareClientHashAndIgnoresAnythingElse() {
        val body = """
            {"status":"success","data":{"504230":{"common":{
              "clienticon":"fbcf1fbb408b277b7fa0e601a3b87d82b6b2a531",
              "icon":"04cb7aa0b497a3962e6b1655b7fd81a2cc95d18b"
            }}}}
        """.trimIndent()
        val icon = SteamAppInfoParser.clientIcon(body, 504230)
        assertEquals("fbcf1fbb408b277b7fa0e601a3b87d82b6b2a531", icon?.hash)
        assertEquals("ico", icon?.extension)
        assertEquals(
            "https://cdn.cloudflare.steamstatic.com/steamcommunity/public/images/apps/504230/fbcf1fbb408b277b7fa0e601a3b87d82b6b2a531.ico",
            icon?.url,
        )
        val community = """
            {"status":"success","data":{"10":{"common":{"icon":"04cb7aa0b497a3962e6b1655b7fd81a2cc95d18b"}}}}
        """.trimIndent()
        assertEquals("jpg", SteamAppInfoParser.clientIcon(community, 10)?.extension)
        val broken = """
            {"status":"success","data":{"10":{"common":{"clienticon":"not-a-hash","icon":"../secret"}}}}
        """.trimIndent()
        assertNull(SteamAppInfoParser.clientIcon(broken, 10))
        assertNull(SteamAppInfoParser.clientIcon("""{"status":"error"}""", 10))
    }

    @Test
    fun failedPayloadDoesNotInventALaunch() {
        assertNull(SteamAppInfoParser.parse("""{"status":"error"}""", 1))
        assertNull(SteamAppInfoParser.parse("not-json", 1))
    }

    @Test
    fun providerUsesTheCacheWhenTheFeedIsDown() = runBlocking {
        val cache = MemoryAppInfoCache()
        cache.put(SteamAppInfo(504230, "Celeste", "Celeste", emptyList()), 1, "cache")
        var calls = 0
        val provider = SteamAppInfoProvider(cache, fetch = {
            calls += 1
            throw IOException("offline")
        }, sleep = {})
        val info = provider.info(504230)
        assertEquals("Celeste", info?.name)
        assertEquals(SteamAppInfoProvider.ATTEMPTS, calls)
    }

    @Test
    fun providerStoresASuccessfulRead() = runBlocking {
        val cache = MemoryAppInfoCache()
        val provider = SteamAppInfoProvider(cache, fetch = { celeste }, clock = { 9 }, sleep = {})
        val info = provider.info(504230)
        assertEquals("Celeste.exe", info?.primaryWindowsLaunch()?.executable)
        val encoded = SteamAppInfoProvider.encode(info!!)
        val decoded = SteamAppInfoProvider.decode(504230, info.name, info.installDir, encoded)
        assertEquals("Celeste.exe", decoded.primaryWindowsLaunch()?.executable)
    }

    @Test
    fun normalizerFindsANestedInstallDirAndADeeperExecutable() {
        val root = File("build/normalize-root").apply { deleteRecursively(); mkdirs() }
        val nested = File(root, "repack/Celeste").apply { mkdirs() }
        File(nested, "Celeste.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(File(root, "soundtrack").apply { mkdirs() }, "music.txt").writeText("no")
        val info = SteamAppInfo(504230, "Celeste", "Celeste", listOf(SteamLaunchConfig("Celeste.exe", operatingSystem = "windows")))
        assertEquals(nested.absolutePath, GameInstallationNormalizer.select(root, info).absolutePath)

        val deep = File("build/normalize-deep").apply { deleteRecursively(); mkdirs() }
        val bin = File(deep, "build/bin").apply { mkdirs() }
        File(bin, "Open.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val deepInfo = SteamAppInfo(10, "Open", "Open", listOf(SteamLaunchConfig("bin/Open.exe", operatingSystem = "windows")))
        assertEquals(File(deep, "build").absolutePath, GameInstallationNormalizer.select(deep, deepInfo).absolutePath)
    }

    @Test
    fun patchConflictDoesNotChangeFilesAndAFailureRollsBack() {
        val root = File("build/patch-root").apply { deleteRecursively(); mkdirs() }
        val bin = File(root, "Bin").apply { mkdirs() }
        File(bin, "Game.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(bin, "data.bin").writeText("original")
        val patchDir = File(root, ".cerberus-patches").apply { mkdirs() }
        File(patchDir, "new.bin").writeText("patched")
        val conflict = PatchManifest("bad", listOf(PatchFile("new.bin", "Bin/data.bin", overwrite = false)))
        assertTrue(runCatching { GamePatchManager.apply(root, conflict, patchDir) }.isFailure)
        assertEquals("original", File(bin, "data.bin").readText())

        val ok = PatchManifest("good", listOf(PatchFile("new.bin", "Bin/data.bin", overwrite = true)))
        GamePatchManager.apply(root, ok, patchDir, keepBackup = true)
        assertEquals("patched", File(bin, "data.bin").readText())
        assertTrue(GamePatchManager.rollback(root, "good"))
        assertEquals("original", File(bin, "data.bin").readText())
    }

    @Test
    fun pipelineUsesAppInfoAndKeepsAConfirmedExecutableWhenOffline() = runBlocking {
        val root = File("build/pipeline-root").apply { deleteRecursively(); mkdirs() }
        val game = File(root, "Wrapped/Celeste").apply { mkdirs() }
        File(game, "Celeste.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        File(game, "setup.exe").writeBytes(byteArrayOf(0x4D, 0x5A))
        val cache = MemoryAppInfoCache()
        val provider = SteamAppInfoProvider(cache, fetch = { celeste }, sleep = {})
        val pipeline = InstallationPipeline(provider)
        val prepared = pipeline.prepare(root, 504230, gameName = "Celeste")
        assertEquals(InstallState.READY, prepared.state)
        assertEquals("Celeste.exe", prepared.executable)
        assertEquals(InstallPhase.READY, InstallJournal.read(game)?.phase)
        assertEquals(CompatibilityState.UNTESTED, InstallJournal.read(game)?.compatibility)

        GameInstaller.choose(game, "setup.exe", source = "USER", confirmed = true)
        val offline = SteamAppInfoProvider(cache, fetch = { throw IOException("offline") }, sleep = {})
        val again = InstallationPipeline(offline).prepare(root, 504230, gameName = "Celeste")
        assertEquals("setup.exe", again.executable)
        InstallJournal.recordLaunch(game, false)
        assertEquals(CompatibilityState.LAUNCH_FAILED, InstallJournal.read(game)?.compatibility)
        assertEquals(InstallPhase.READY, InstallJournal.read(game)?.phase)
        assertFalse(GameInstaller.inspect(game).state == InstallState.FAILED)
    }

    private class MemoryAppInfoCache : SteamAppInfoCache {
        private val rows = mutableMapOf<Long, SteamAppInfo>()
        override suspend fun get(appId: Long): SteamAppInfo? = rows[appId]
        override suspend fun put(info: SteamAppInfo, fetchedAt: Long, sourceUrl: String) {
            rows[info.appId] = info
        }
    }
}
