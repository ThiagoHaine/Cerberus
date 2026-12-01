package app.gamenative.utils

import android.content.Context
import app.gamenative.service.RuntimeDownloads
import app.gamenative.ui.STEAM_EMULATOR_ARCHIVE
import com.winlator.container.Container
import com.winlator.core.TarCompressorUtils
import com.winlator.core.WineRegistryEditor
import com.winlator.xenvironment.ImageFs
import java.io.File
import timber.log.Timber

/**
 * Online-Fix's in-game SteamOverlay64.dll is a loader: it reads
 * HKCU\Software\Valve\Steam\ActiveProcess and LoadLibrary's
 * GameOverlayRenderer64.dll from that Steam tree. Without those files the
 * loader shows "Failed to load steam overlay dll. Error code: 126".
 *
 * Seeds the experimental-drm Steam client bits into the container prefix when
 * the game folder already carries Online-Fix files.
 */
object OnlineFixSteamBootstrap {
    private val steamClientFiles = listOf(
        "GameOverlayRenderer.dll",
        "GameOverlayRenderer64.dll",
        "steamclient.dll",
        "steamclient64.dll",
        "steamclient_loader_x32.exe",
        "steamclient_loader_x64.exe",
    )
    private const val MARKER = ".cerberus_onlinefix_steam"

    fun isOnlineFixGame(gameDir: File?): Boolean {
        if (gameDir == null || !gameDir.isDirectory) return false
        val ini = File(gameDir, "OnlineFix.ini").isFile
        val overlay = File(gameDir, "SteamOverlay64.dll").isFile
        val fix = File(gameDir, "OnlineFix64.dll").isFile
        return ini || (overlay && fix)
    }

    fun resolveGameDir(container: Container): File? {
        val drives = Container.drivesIterator(container.drives).asSequence().associate { it[0] to File(it[1]) }
        val driveC = File(container.rootDir, ".wine/drive_c")
        val exe = ModDllOverrides.resolveExecutable(container.executablePath, drives, driveC) ?: return drives["A"]
        return exe.parentFile
    }

    fun ensure(context: Context, container: Container) {
        val gameDir = resolveGameDir(container) ?: return
        if (!isOnlineFixGame(gameDir)) return
        try {
            val steamDir = File(container.rootDir, ".wine/drive_c/Program Files (x86)/Steam")
            steamDir.mkdirs()
            val archive = File(ImageFs.find(context).filesDir, STEAM_EMULATOR_ARCHIVE)
            val overlay = File(steamDir, "GameOverlayRenderer64.dll")
            val marker = File(steamDir, MARKER)
            val needExtract = !overlay.isFile || overlay.length() < 100_000L ||
                marker.takeIf { it.isFile }?.readText() != STEAM_EMULATOR_ARCHIVE
            if (needExtract) {
                if (!archive.isFile) {
                    Timber.tag("OnlineFixSteam").e(
                        "Missing %s at %s — Online-Fix overlay 126 will persist",
                        STEAM_EMULATOR_ARCHIVE,
                        archive.absolutePath,
                    )
                    return
                }
                if (!RuntimeDownloads.isFileInstallable(context, STEAM_EMULATOR_ARCHIVE)) {
                    Timber.tag("OnlineFixSteam").e("%s is not installable", STEAM_EMULATOR_ARCHIVE)
                    return
                }
                seedSteamClientFiles(archive, steamDir)
                marker.writeText(STEAM_EMULATOR_ARCHIVE)
                Timber.tag("OnlineFixSteam").i(
                    "Seeded Steam overlay client into %s from %s",
                    steamDir.absolutePath,
                    archive.name,
                )
            }
            writeActiveProcess(container)
        } catch (e: Exception) {
            Timber.tag("OnlineFixSteam").e(e, "Failed to bootstrap Steam tree for Online-Fix")
        }
    }

    private fun seedSteamClientFiles(archive: File, steamDir: File) {
        val staging = File(steamDir.parentFile, ".cerberus-of-steam-staging")
        staging.deleteRecursively()
        staging.mkdirs()
        try {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, staging, null)
            val sourceSteam = staging.walkTopDown()
                .firstOrNull { it.isDirectory && it.name.equals("Steam", ignoreCase = true) && File(it, "GameOverlayRenderer64.dll").isFile }
                ?: staging.walkTopDown()
                    .firstOrNull { it.isFile && it.name.equals("GameOverlayRenderer64.dll", ignoreCase = true) }
                    ?.parentFile
                ?: error("GameOverlayRenderer64.dll missing from ${archive.name}")
            steamDir.mkdirs()
            File(steamDir, "extra_dlls").mkdirs()
            for (name in steamClientFiles) {
                val src = File(sourceSteam, name)
                if (src.isFile) src.copyTo(File(steamDir, name), overwrite = true)
            }
            val stub = File(sourceSteam, "extra_dlls/StubDRM64.dll").takeIf { it.isFile }
                ?: File(sourceSteam, "StubDRM64.dll").takeIf { it.isFile }
            stub?.copyTo(File(steamDir, "extra_dlls/StubDRM64.dll"), overwrite = true)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun writeActiveProcess(container: Container) {
        val userReg = File(container.rootDir, ".wine/user.reg")
        if (!userReg.isFile) return
        val steamRoot = "C:\\Program Files (x86)\\Steam"
        val active = "Software\\Valve\\Steam\\ActiveProcess"
        val steamKey = "Software\\Valve\\Steam"
        WineRegistryEditor(userReg).use { editor ->
            editor.setCreateKeyIfNotExist(true)
            editor.setStringValue(steamKey, "SteamPath", steamRoot)
            editor.setStringValue(steamKey, "SteamExe", "$steamRoot\\Steam.exe")
            editor.setDwordValue(active, "ActiveUser", 0)
            editor.setStringValue(active, "SteamClientDll", "$steamRoot\\steamclient.dll")
            editor.setStringValue(active, "SteamClientDll64", "$steamRoot\\steamclient64.dll")
            editor.setStringValue(active, "SteamPath", steamRoot)
            editor.setStringValue(active, "Universe", "Public")
        }
    }
}
