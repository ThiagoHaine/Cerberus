package app.gamenative.install

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import timber.log.Timber

/**
 * Ships [JoeyKhd/arc-unpacker](https://github.com/JoeyKhd/arc-unpacker) v1.0.14
 * (MIT OR Apache-2.0). The PE is copied from APK assets into app storage and
 * verified by SHA-256 before use.
 *
 * Replaces `fitgirl-extractor`: arc-unpack runs the repack's own install script
 * (FreeArc + post-install steps) under Wine without the interactive ISDone UI.
 *
 * Launch goes through [BAT_NAME] so Wine gets a stable cwd and absolute paths
 * (same pattern as the Skul spike). Stdout/stderr land in [LOG_NAME].
 */
object FitGirlExtractorTool {
    const val VERSION = "1.0.14"
    const val EXE_NAME = "arc-unpack.exe"
    const val BAT_NAME = "cerberus-arc-unpack.bat"
    const val LOG_NAME = "cerberus-arc-unpack.log"
    const val ASSET_PATH = "tools/$EXE_NAME"
    const val SHA256 = "a7c5ba06d2a852473559cfac3f614ae28d7ea3ebec0cbc3c1e869d14a4555f7b"
    private const val TOOLS_DIR = "tools"
    /** Leftover from the previous FitGirl helper; deleted on cleanup. */
    const val LEGACY_EXE_NAME = "fitgirl-extractor.exe"

    fun isToolName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        return name.equals(EXE_NAME, ignoreCase = true) ||
            name.equals(BAT_NAME, ignoreCase = true) ||
            name.equals(LEGACY_EXE_NAME, ignoreCase = true)
    }

    fun cachedFile(context: Context): File = File(File(context.filesDir, TOOLS_DIR), EXE_NAME)

    /**
     * @return the verified exe in app storage, or null when the asset is missing or corrupt.
     */
    fun ensure(context: Context): File? {
        val target = cachedFile(context)
        if (target.isFile && target.length() > 0L && sha256(target).equals(SHA256, ignoreCase = true)) {
            return target
        }
        target.parentFile?.mkdirs()
        return try {
            context.assets.open(ASSET_PATH).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            val digest = sha256(target)
            if (!digest.equals(SHA256, ignoreCase = true)) {
                Timber.tag("CerberusInstall").e(
                    "arc-unpack sha mismatch expected=%s got=%s",
                    SHA256,
                    digest,
                )
                target.delete()
                null
            } else {
                Timber.tag("CerberusInstall").i(
                    "arc-unpack ready version=%s bytes=%d",
                    VERSION,
                    target.length(),
                )
                target
            }
        } catch (error: Exception) {
            Timber.tag("CerberusInstall").e(error, "arc-unpack asset missing")
            target.delete()
            null
        }
    }

    fun placeInFolder(context: Context, folder: File): File? {
        val source = ensure(context) ?: return null
        val dest = File(folder, EXE_NAME)
        if (!(dest.isFile && dest.length() == source.length() && sha256(dest).equals(SHA256, ignoreCase = true))) {
            source.copyTo(dest, overwrite = true)
        }
        if (!dest.isFile) return null
        writeLauncherBat(folder)
        return dest
    }

    /** True when the repack folder already has FitGirl's `inner.fgpack` (or `.fgpack.x5`). */
    fun hasFgpack(folder: File): Boolean =
        folder.listFiles()?.any { file ->
            file.isFile && file.name.contains(".fgpack", ignoreCase = true)
        } == true

    /**
     * Guest argv for `arc-unpack.exe`.
     *
     * Packs with `*.fgpack` use the full install script (FreeArc + post-install).
     * Some selective torrents (Cuphead) never ship `inner.fgpack`; the script path
     * then fails preflight even for `--components text`. Fall back to `--no-script`
     * with a RAM cap: unrestricted magic2/lolz under Box64 can hold 5GB+ and the
     * Wine parent exits while codec children orphan.
     */
    fun installCommand(stagingName: String, hasFgpack: Boolean): String {
        val dest = stagingName.replace(" ", "\\ ")
        return if (hasFgpack) {
            "install --no-elevate . $dest"
        } else {
            "install --no-elevate --no-script --memory-limit 2 . $dest"
        }
    }

    /**
     * Character size for the Wine console so it fills the virtual desktop.
     * Wine's default Courier cell is about 8×12, and the title bar sits inside the desktop.
     * [writeLauncherBat] retries a smaller size when `mode` rejects this one.
     */
    fun consoleFit(screenWidth: Int, screenHeight: Int): ConsoleFit {
        val cols = ((screenWidth - 24) / 8).coerceAtLeast(80)
        val lines = ((screenHeight - 56) / 12).coerceAtLeast(25)
        return ConsoleFit(cols, lines)
    }

    data class ConsoleFit(val cols: Int, val lines: Int)

    /**
     * Batch wrapper: cwd on the pack. Stdout/stderr stay on the Wine console so arc-unpack's
     * live percent UI is visible (redirecting to [LOG_NAME] left a blank cmd window). Exit
     * code is still written to [LOG_NAME] for [readLogTail] / failure messages.
     *
     * When [CERBERUS_CON_COLS] / [CERBERUS_CON_LINES] are set, the console is resized to the
     * virtual desktop before arc-unpack. A rejected `mode` leaves the default window.
     */
    fun writeLauncherBat(folder: File, stagingName: String = FitGirlExtractor.STAGING): File {
        val bat = File(folder, BAT_NAME)
        val command = installCommand(stagingName, hasFgpack(folder))
        // Use relative REPACK/TARGET after cd. Wine cmd mangles "%CD%\..." when the pack
        // path has spaces/brackets, which dropped <TARGET> and made clap exit immediately.
        val body = """
            @echo off
            if not defined CERBERUS_CON_COLS goto cerberus_unpack
            if not defined CERBERUS_CON_LINES goto cerberus_unpack
            mode con cols=%CERBERUS_CON_COLS% lines=%CERBERUS_CON_LINES% >nul
            if not errorlevel 1 goto cerberus_unpack
            set /a CERBERUS_CON_COLS=%CERBERUS_CON_COLS% * 3 / 4
            set /a CERBERUS_CON_LINES=%CERBERUS_CON_LINES% * 3 / 4
            mode con cols=%CERBERUS_CON_COLS% lines=%CERBERUS_CON_LINES% >nul
            if not errorlevel 1 goto cerberus_unpack
            set /a CERBERUS_CON_COLS=%CERBERUS_CON_COLS% * 3 / 4
            set /a CERBERUS_CON_LINES=%CERBERUS_CON_LINES% * 3 / 4
            mode con cols=%CERBERUS_CON_COLS% lines=%CERBERUS_CON_LINES% >nul
            :cerberus_unpack
            cd /d "%~dp0"
            if not exist "$stagingName" mkdir "$stagingName"
            $EXE_NAME $command
            set ERR=%ERRORLEVEL%
            echo exit=%ERR%> $LOG_NAME
            if not %ERR%==0 echo arc-unpack failed with exit %ERR%>> $LOG_NAME
            if %ERR%==0 echo ok> "%~dp0${ExtractCompletion.MARKER}"
            exit /b %ERR%
        """.trimIndent().replace("\n", "\r\n") + "\r\n"
        bat.writeText(body, Charsets.US_ASCII)
        return bat
    }

    fun readLogTail(folder: File, maxChars: Int = 1200): String? {
        val log = File(folder, LOG_NAME)
        if (!log.isFile || log.length() <= 0L) return null
        val text = runCatching { log.readText(Charsets.UTF_8) }.getOrNull()
            ?: runCatching { log.readText(Charsets.ISO_8859_1) }.getOrNull()
            ?: return null
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.length <= maxChars) trimmed else trimmed.takeLast(maxChars)
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}
