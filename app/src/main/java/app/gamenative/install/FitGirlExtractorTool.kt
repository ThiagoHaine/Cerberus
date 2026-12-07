package app.gamenative.install

import android.content.Context
import com.winlator.core.WineRegistryEditor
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
    const val OUT_NAME = "cerberus-arc-unpack.out"
    const val EXIT_NAME = "cerberus-arc-unpack.exit"
    /** Shares the console and copies its text. Redirecting arc-unpack hides the percentage bar. */
    const val CONSOLE_LOG_NAME = "cerberus-console-log.exe"
    const val CONSOLE_LOG_STOP = "cerberus-console-log.stop"
    const val CONSOLE_LOG_ASSET = "tools/$CONSOLE_LOG_NAME"
    const val CONSOLE_LOG_SHA256 = "a628f305390fb8030908dd01b2d417580d6beb41177dd081f1f4f173d86aa51b"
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
        placeConsoleLog(context, folder)
        return dest
    }

    /** Copies the console watcher next to the launcher. Null when the asset is missing or corrupt. */
    fun placeConsoleLog(context: Context, folder: File): File? {
        val dest = File(folder, CONSOLE_LOG_NAME)
        if (dest.isFile && sha256(dest).equals(CONSOLE_LOG_SHA256, ignoreCase = true)) return dest
        return try {
            context.assets.open(CONSOLE_LOG_ASSET).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            if (!sha256(dest).equals(CONSOLE_LOG_SHA256, ignoreCase = true)) {
                dest.delete()
                null
            } else {
                dest
            }
        } catch (error: Exception) {
            Timber.tag("CerberusInstall").e(error, "console log helper missing")
            dest.delete()
            null
        }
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
     * Some selective torrents never ship `inner.fgpack`; the script path then fails
     * preflight even for `--components text`. Fall back to `--no-script` with a RAM
     * cap: unrestricted magic2/lolz under Box64 can hold 5GB+ and the Wine parent
     * exits while codec children orphan. `--memory-limit` only serializes the heavy
     * decoders. Light jobs still each start a Box64 process, and Android 12+ kills
     * the whole guest once those children pass the phantom-process limit
     * (status 137, "Trimming phantom processes"). `--jobs 1` keeps one block,
     * and so one codec process, at a time. A pack that does not fit on disk fails
     * here on purpose; the launcher keeps arc-unpack's own text for the user.
     */
    fun installCommand(stagingName: String, hasFgpack: Boolean): String {
        val dest = stagingName.replace(" ", "\\ ")
        return if (hasFgpack) {
            "install --no-elevate --jobs 1 . $dest"
        } else {
            "install --no-elevate --no-script --memory-limit 2 --jobs 1 . $dest"
        }
    }

    /**
     * Character size for the Wine console so it fills the virtual desktop.
     * The prefix default face is Courier New 8×16 (`FontSize` dword `00100008`).
     * Proton's `cmd` has no `mode` command, so the size is written to `HKCU\Console`
     * before the session starts.
     */
    fun consoleFit(screenWidth: Int, screenHeight: Int): ConsoleFit {
        val cols = ((screenWidth - 24) / 8).coerceAtLeast(80)
        val lines = ((screenHeight - 56) / 16).coerceAtLeast(25)
        return ConsoleFit(cols, lines)
    }

    /** `HKCU\Console` `WindowSize`: low word columns, high word rows. */
    fun consoleWindowDword(cols: Int, lines: Int): Int = (lines shl 16) or cols

    /**
     * Makes the next console fill the virtual desktop. No-op when the prefix
     * hive is not there yet; the default 80×25 window is what shows otherwise.
     */
    fun applyConsoleSize(userReg: File, screenWidth: Int, screenHeight: Int) {
        if (!userReg.isFile || screenWidth <= 0 || screenHeight <= 0) return
        val fit = consoleFit(screenWidth, screenHeight)
        val window = consoleWindowDword(fit.cols, fit.lines)
        val buffer = consoleWindowDword(fit.cols, fit.lines.coerceAtLeast(300))
        WineRegistryEditor(userReg).use { editor ->
            editor.setDwordValue("Console", "WindowSize", window)
            editor.setDwordValue("Console", "ScreenBufferSize", buffer)
        }
    }

    data class ConsoleFit(val cols: Int, val lines: Int)

    /**
     * Batch wrapper: cwd on the pack. arc-unpack stays attached to the console so its
     * percentage bar is drawn. [CONSOLE_LOG_NAME] copies that screen into [LOG_NAME]
     * for the notice shown after the window closes. A pipe is not used: it is not a
     * console, so the bar never appears, and Wine's cmd turns `echo(` into parentheses.
     *
     * `echo exit=1>` is a handle redirect and drops the digit, so the exit line is written
     * with the redirection first. Proton cmd has no `mode`; the console size is HKCU\Console.
     */
    fun writeLauncherBat(folder: File, stagingName: String = FitGirlExtractor.STAGING): File {
        val bat = File(folder, BAT_NAME)
        val command = installCommand(stagingName, hasFgpack(folder))
        // Use relative REPACK/TARGET after cd. Wine cmd mangles "%CD%\..." when the pack
        // path has spaces/brackets, which dropped <TARGET> and made clap exit immediately.
        val body = """
            @echo off
            cd /d "%~dp0"
            if not exist "$stagingName" mkdir "$stagingName"
            del /q $LOG_NAME $CONSOLE_LOG_STOP 2>nul
            if exist $CONSOLE_LOG_NAME start /b $CONSOLE_LOG_NAME $LOG_NAME $CONSOLE_LOG_STOP
            $EXE_NAME $command
            set ERR=%ERRORLEVEL%
            >$CONSOLE_LOG_STOP echo stop
            ping -n 3 127.0.0.1 >nul
            >>$LOG_NAME echo exit=%ERR%
            if not %ERR%==0 >>$LOG_NAME echo arc-unpack failed with exit %ERR%
            if %ERR%==0 >"%~dp0${ExtractCompletion.MARKER}" echo ok
            del /q $CONSOLE_LOG_STOP 2>nul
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
        val trimmed = text.lineSequence()
            .filterNot { line -> line.trimStart().startsWith("evshim:") }
            .joinToString("\n")
            .trim()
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
