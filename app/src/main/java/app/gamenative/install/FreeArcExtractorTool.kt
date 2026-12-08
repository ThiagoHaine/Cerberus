package app.gamenative.install

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Guest files for the FreeArc pipeline. They live under [FreeArcExtractor.WORK],
 * never as `arc-unpack.exe` in the pack root, so the FitGirl session does not claim them.
 */
object FreeArcExtractorTool {
    const val BAT_NAME = "cerberus-freearc.bat"
    const val LOG_NAME = "cerberus-freearc.log"
    const val INNOEXTRACT_VERSION = "1.9"
    private const val ASSET_DIR = "freearc"

    private val pinned = mapOf(
        "dispack070.exe" to "af952c41c864670e12970fb0ffa7290fcd3f1c55ab9564a44314689138fe5fd3",
        "delta.exe" to "acb7698a2d7e222b76a1b6de30634dee982a28c5e399d23faf28d12b30fec8d3",
        "innoextract.exe" to "946bd06d8b3722a791fea4d84f496139eef6faef61640924cb72f5f1998a68e1",
    )

    fun isLauncherName(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return path.replace('\\', '/').substringAfterLast('/').equals(BAT_NAME, ignoreCase = true)
    }

    fun pathAllowed(path: String): Boolean {
        if (path.any { it.code !in 32..126 }) return false
        return path.none { it in "&|<>^%!" }
    }

    fun volumeNameAllowed(name: String): Boolean {
        if (!name.endsWith(".bin", ignoreCase = true)) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return name.none { it == '"' || it == '%' || it == '&' }
    }

    /**
     * Copies pinned decoders and innoextract into [work]. arc-unpack comes from the
     * already shipped asset, verified by its own SHA-256.
     */
    fun placeTools(context: Context, work: File): String? {
        if (!work.mkdirs() && !work.isDirectory) return "The work directory cannot be created"
        val arc = FitGirlExtractorTool.ensure(context) ?: return "arc-unpack.exe is unavailable"
        arc.copyTo(File(work, "arc-unpack.exe"), overwrite = true)
        FitGirlExtractorTool.placeConsoleLog(context, work)
        for ((name, digest) in pinned) {
            val dest = File(work, name)
            val copied = copyAsset(context, "$ASSET_DIR/$name", dest)
            if (copied != null) return copied
            val actual = sha256(dest)
            if (!actual.equals(digest, ignoreCase = true)) {
                dest.delete()
                return "$name failed verification"
            }
        }
        return null
    }

    fun writeLauncher(
        folder: File,
        volumes: List<String>,
        workWine: String,
        outputWine: String,
        resume: Boolean = false,
    ): File {
        val bat = File(folder, BAT_NAME)
        bat.writeText(script(volumes, workWine, outputWine, resume), Charsets.US_ASCII)
        return bat
    }

    fun script(
        volumes: List<String>,
        workWine: String,
        outputWine: String,
        resume: Boolean = false,
    ): String {
        val overwrite = if (resume) " --overwrite" else ""
        val workers = ExtractionRuntime.workerLines(1)
        val extracts = volumes.mapIndexed { index, name ->
            """
            if exist "%WORK%\cancel" goto cancelled
            echo phase=extracting>> "%LOG%"
            echo volume=${index + 1}>> "%LOG%"
            echo volumes=${volumes.size}>> "%LOG%"
            echo name=$name>> "%LOG%"
            echo Extracting volume ${index + 1} of ${volumes.size}
            "%WORK%\arc-unpack.exe" list "$name"
            "%WORK%\arc-unpack.exe" extract --no-tune --jobs 1$overwrite --heavy-jobs 1 --config "%WORK%\codecs.toml" --out "$outputWine" "$name"
            set ERR=%ERRORLEVEL%
            if not %ERR%==0 goto extract_fail
            echo $name>> "%WORK%\${ExtractionRuntime.FREEARC_DONE}"
            """.trimIndent()
        }.joinToString("\r\n")
        val body = """
            @echo off
            setlocal EnableExtensions
            cd /d "%~dp0"
            set WORK=$workWine
            set LOG=%WORK%\$LOG_NAME
            echo phase=preparing> "%LOG%"
            $workers
            del /q "%WORK%\${FitGirlExtractorTool.CONSOLE_LOG_STOP}" 2>nul
            if exist "%WORK%\${FitGirlExtractorTool.CONSOLE_LOG_NAME}" start /b "" "%WORK%\${FitGirlExtractorTool.CONSOLE_LOG_NAME}" "%LOG%" "%WORK%\${FitGirlExtractorTool.CONSOLE_LOG_STOP}"
            if exist "%WORK%\cancel" goto cancelled
            "%WORK%\innoextract.exe" --list --silent "%WORK%\setup-patched.exe"
            if errorlevel 1 goto inno_fail
            echo phase=extracting_codecs>> "%LOG%"
            "%WORK%\innoextract.exe" --extract --silent --output-dir "%WORK%\inno" "%WORK%\setup-patched.exe"
            if errorlevel 1 goto inno_fail
            if not exist "%WORK%\codecs" mkdir "%WORK%\codecs"
            for /r "%WORK%\inno" %%F in (*srep*.dll) do copy /y "%%F" "%WORK%\codecs\cls-srep.dll" >nul
            for /r "%WORK%\inno" %%F in (*lolz*x64*.exe) do copy /y "%%F" "%WORK%\codecs\cls-lolz_x64.exe" >nul
            for /r "%WORK%\inno" %%F in (*xtool.exe) do copy /y "%%F" "%WORK%\codecs\XTool.exe" >nul
            for /r "%WORK%\inno" %%F in (hif2raw_dll.dll raw2hif_dll.dll preflate_dll.dll zlibwapi.dll) do copy /y "%%F" "%WORK%\codecs\" >nul
            echo phase=checking>> "%LOG%"
            $extracts
            echo phase=finishing>> "%LOG%"
            call :capture
            echo exit=0>> "%LOG%"
            echo ok> "%~dp0${ExtractCompletion.MARKER}"
            exit /b 0
            :inno_fail
            call :capture
            echo error=inno>> "%LOG%"
            echo exit=1>> "%LOG%"
            exit /b 1
            :extract_fail
            call :capture
            echo error=extract>> "%LOG%"
            echo exit=%ERR%>> "%LOG%"
            exit /b 1
            :cancelled
            call :capture
            echo error=cancelled>> "%LOG%"
            echo exit=1>> "%LOG%"
            exit /b 1
            :capture
            > "%WORK%\${FitGirlExtractorTool.CONSOLE_LOG_STOP}" echo stop
            ping -n 3 127.0.0.1 >nul
            goto :eof
        """.trimIndent()
        return body.lineSequence().joinToString("\r\n") { it.trim() }.trim() + "\r\n"
    }

    fun readLog(folder: File): String? {
        val log = File(FreeArcExtractor.sessionOf(folder) ?: return null, LOG_NAME)
        if (!log.isFile || log.length() <= 0L) return null
        return runCatching { log.readText(Charsets.ISO_8859_1) }.getOrNull()
    }

    private fun copyAsset(context: Context, asset: String, dest: File): String? {
        return try {
            context.assets.open(asset).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            null
        } catch (error: Exception) {
            dest.delete()
            error.message ?: "A required file is missing"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
