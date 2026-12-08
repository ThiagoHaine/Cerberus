package app.gamenative.install

import java.io.File

/**
 * The unpacker bat writes [MARKER] only after a successful extract.
 * That file, not the executable name heuristic, is what leaves the Install button.
 * The Steam launch name is then searched in the tree. If it is missing, the game
 * is still playable and the first launch asks which executable to use.
 */
object ExtractCompletion {
    const val MARKER = ".cerberus-extract-finished"
    const val OVERRIDE = ".cerberus-install-override"
    const val AWAITING = "AWAITING"
    const val INSTALLED = "INSTALLED"

    /** cmd: create the marker only when the extract command returned 0. */
    const val SUCCESS_MARKER_LINE = "if %ERR%==0 echo ok> \"%~dp0$MARKER\""

    fun isMarked(folder: File): Boolean = File(folder, MARKER).isFile

    /** Written by the headless launcher when arc-unpack returns 0. The bat still writes its own. */
    fun markSuccess(folder: File) {
        if (!folder.isDirectory) return
        File(folder, MARKER).writeText("ok\n")
    }

    fun wantsOfficialName(folder: File): Boolean =
        isMarked(folder) || readOverride(folder) == INSTALLED

    fun writeOverride(folder: File, value: String) {
        if (!folder.isDirectory) return
        File(folder, OVERRIDE).writeText("state=$value\n")
    }

    fun readOverride(folder: File): String? {
        val file = File(folder, OVERRIDE)
        if (!file.isFile) return null
        return file.readLines().firstNotNullOfOrNull { line ->
            val cut = line.indexOf('=')
            if (cut <= 0) null else line.substring(0, cut).trim() to line.substring(cut + 1).trim()
        }?.takeIf { it.first == "state" }?.second?.takeIf { it == AWAITING || it == INSTALLED }
    }

    /**
     * Executables the player may pick. Installers, uninstallers, redistributables
     * and the extract tools stay out. Other programs stay in, including ones the
     * automatic filter would call an updater.
     */
    fun pickerExecutables(paths: List<String>): List<String> = paths.map { it.replace('\\', '/') }.filter { path ->
        val name = path.substringAfterLast('/')
        if (!name.endsWith(".exe", ignoreCase = true)) return@filter false
        if (name.startsWith("unins", ignoreCase = true)) return@filter false
        if (PayloadLocator.isInstaller(path)) return@filter false
        if (FitGirlExtractorTool.isToolName(name) || FreeArcExtractorTool.isLauncherName(name)) return@filter false
        if (path.contains("/_redist/", ignoreCase = true) ||
            path.contains("/redist/", ignoreCase = true) ||
            path.contains("_CommonRedist", ignoreCase = true) ||
            path.startsWith("MD5/", ignoreCase = true) ||
            path.contains("/MD5/", ignoreCase = true)
        ) {
            return@filter false
        }
        true
    }

    fun matchOfficial(paths: List<String>, officialExecutable: String?): String? {
        val leaf = officialExecutable
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.trim()
            ?.trimStart('.')
            ?.takeIf { it.endsWith(".exe", ignoreCase = true) }
            ?: return null
        val normalized = paths.map { it.replace('\\', '/') }
        normalized.firstOrNull { it.equals(officialExecutable.replace('\\', '/').trimStart('.', '/', '\\'), ignoreCase = true) }
            ?.let { return it }
        return normalized.firstOrNull { it.substringAfterLast('/').equals(leaf, ignoreCase = true) }
    }

    /**
     * @return null when this folder has neither a finished extract nor a manual override.
     * A finished extract with no Steam (or single) executable is [InstallState.PENDING]:
     * the primary action is play, and the first launch opens the picker.
     */
    fun apply(folder: File, officialExecutable: String?): InstallInspection? {
        if (!folder.isDirectory) return null
        if (readOverride(folder) == AWAITING) {
            val current = GameInstaller.inspect(folder)
            return current.copy(
                state = InstallState.AWAITING_SESSION,
                message = "Run the Windows installer",
            )
        }
        val forced = readOverride(folder) == INSTALLED
        if (!isMarked(folder) && !forced) return null
        val current = GameInstaller.inspect(folder)
        // A program the player or the container already confirmed stays, even when
        // the Steam name points somewhere else or is missing.
        if (current.state == InstallState.READY &&
            !current.executable.isNullOrBlank() &&
            GameInstaller.isExplicitLaunchTarget(current.executable) &&
            GameInstaller.isUserConfirmed(folder)
        ) {
            return current
        }
        val choices = pickerExecutables(current.executables)
        val official = matchOfficial(choices, officialExecutable)
        if (official != null) {
            return GameInstaller.choose(folder, official, source = "STEAM_APPINFO", confirmed = true)
        }
        if (choices.size == 1 && officialExecutable.isNullOrBlank()) {
            return GameInstaller.choose(folder, choices.single(), source = "USER", confirmed = true)
        }
        return current.copy(
            state = InstallState.PENDING,
            executable = null,
            message = "Choose the executable",
        )
    }
}
