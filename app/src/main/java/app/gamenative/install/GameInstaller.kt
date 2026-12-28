package app.gamenative.install

import android.content.Context
import android.util.Log
import app.gamenative.PrefManager
import app.gamenative.library.RuntimeProfile
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import com.winlator.container.Container
import java.io.File

enum class InstallState { PENDING, INSTALLING, READY, FAILED, REMOVING, AWAITING_SESSION }

data class InstallInspection(
    val state: InstallState,
    val folder: String,
    val executable: String?,
    val executables: List<String>,
    val message: String,
    val workingDirectory: String = "",
    val launchArgs: String = "",
)

/**
 * Prepares a Windows game folder for the existing custom-game runtime.
 * Several executables stay pending until the user picks one.
 */
object GameInstaller {
    const val MARKER = ".cerberus-launch.txt"
    /** Prefill for a playable game. Unpack sessions keep their own arguments. */
    const val DEFAULT_GAME_EXEC_ARGS = "-dx11"

    fun scanExecutables(folder: File): List<String> {
        if (!folder.isDirectory) return emptyList()
        val root = folder.canonicalFile
        return root.walkTopDown()
            .onEnter { directory ->
                directory == root ||
                    (!directory.name.startsWith(".cerberus") &&
                        directory.name != FitGirlExtractor.STAGING &&
                        directory.name != FreeArcExtractor.WORK)
            }
            .filter { file ->
                if (!file.isFile || file.name.startsWith("unins", ignoreCase = true)) return@filter false
                val name = file.name.lowercase()
                name.endsWith(".exe") || name.endsWith(".msi") ||
                    FitGirlExtractorTool.isToolName(file.name) ||
                    FreeArcExtractorTool.isLauncherName(file.name)
            }
            .map { file ->
                file.canonicalFile.path.removePrefix(root.path).trimStart('\\', '/').replace('\\', '/')
            }
            .distinct()
            .sorted()
            .toList()
    }

    /**
     * A program the player pointed at, or that we can launch without treating it as
     * setup, an unpacker, or an uninstaller. Auxiliary-name heuristics do not apply:
     * those only decide the automatic guess.
     */
    fun isExplicitLaunchTarget(relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/').trim()
        if (normalized.isEmpty()) return false
        val name = normalized.substringAfterLast('/')
        if (name.startsWith("unins", ignoreCase = true)) return false
        if (PayloadLocator.isInstaller(normalized)) return false
        if (FitGirlExtractorTool.isToolName(name) || FreeArcExtractorTool.isLauncherName(name)) return false
        val lower = name.lowercase()
        return lower.endsWith(".exe") || lower.endsWith(".bat")
    }

    fun isInside(folder: File, relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/').trim().trimStart('/')
        if (normalized.isEmpty()) return false
        val parts = normalized.split('/')
        if (parts.any { it.isEmpty() || it == ".." || it == "." }) return false
        val file = File(folder, normalized.replace('/', File.separatorChar))
        if (!file.isFile) return false
        return try {
            file.canonicalFile.toPath().startsWith(folder.canonicalFile.toPath())
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Which program to launch. An executable already selected on the container wins.
     * Otherwise a single game executable wins over a confirmed installer, so a finished
     * setup does not keep the library on Install.
     */
    fun preferredExecutable(folder: File, containerExecutable: String = ""): String? {
        val explicit = containerExecutable.replace('\\', '/')
        if (isExplicitLaunchTarget(explicit) && isInside(folder, explicit)) return explicit
        val saved = readMarker(folder)
        val savedPath = saved?.executable?.replace('\\', '/')
        val savedGame = savedPath?.takeIf {
            isInside(folder, it) &&
                (PayloadLocator.isGameExecutable(it) || (isUserConfirmed(folder) && isExplicitLaunchTarget(it)))
        }
        if (savedGame != null) return savedGame
        val games = scanExecutables(folder).filter { PayloadLocator.isGameExecutable(it) }
        if (games.size == 1) return games.single()
        val savedInstaller = savedPath?.takeIf {
            PayloadLocator.isInstaller(it) && isUserConfirmed(folder) && isInside(folder, it)
        }
        if (savedInstaller != null) return savedInstaller
        val savedTool = savedPath?.takeIf {
            isInside(folder, it) &&
                (FitGirlExtractorTool.isToolName(it.substringAfterLast('/')) ||
                    FreeArcExtractorTool.isLauncherName(it))
        }
        if (savedTool != null) return savedTool
        return null
    }

    fun inspect(folder: File): InstallInspection {
        if (!folder.isDirectory) {
            return inspection(InstallState.FAILED, folder, emptyList(), null, "The download folder is missing")
        }
        val scanned = scanExecutables(folder)
        val saved = readMarker(folder)
        val savedPath = saved?.executable?.replace('\\', '/')?.takeIf { isInside(folder, it) }
        val executables = if (savedPath != null && savedPath !in scanned) scanned + savedPath else scanned
        val chosen = savedPath?.takeIf { it in executables }
        // The player (or the container screen) confirmed a real program. Trust it even when
        // the automatic filter would call the file an updater, crash helper, or similar.
        if (chosen != null && isUserConfirmed(folder) && isExplicitLaunchTarget(chosen)) {
            return inspection(
                InstallState.READY,
                folder,
                executables,
                chosen,
                "Ready",
                saved?.workingDirectory.orEmpty(),
                saved?.launchArgs.orEmpty(),
            )
        }
        val gameChoice = chosen?.takeIf { PayloadLocator.isGameExecutable(it) }
        val games = executables.filter { PayloadLocator.isGameExecutable(it) }
        val installer = executables.firstOrNull { PayloadLocator.isInstaller(it) }
        val fitGirlPack = FitGirlRepackDetector.packRoot(folder)
        val freeArcPack = if (fitGirlPack == null) FreeArcRepackDetector.packRoot(folder) else null
        val freeArcTool = executables.firstOrNull { FreeArcExtractorTool.isLauncherName(it) }
        val fitGirlTool = chosen?.takeIf { FitGirlExtractorTool.isToolName(it) }
            ?: FitGirlExtractorTool.BAT_NAME.takeIf { name ->
                executables.any { it.equals(name, ignoreCase = true) } && fitGirlPack != null
            }
            ?: FitGirlExtractorTool.EXE_NAME.takeIf { name ->
                executables.any { it.equals(name, ignoreCase = true) } && fitGirlPack != null
            }
        // FitGirl volumes still present means the game was not unpacked yet — never READY
        // on redist leftovers from a bare Inno extract of setup.exe.
        if (fitGirlPack != null && games.isEmpty()) {
            return inspection(
                InstallState.AWAITING_SESSION,
                folder,
                executables,
                fitGirlTool ?: installer,
                FitGirlExtractor.MESSAGE,
                saved?.workingDirectory.orEmpty(),
                fitGirlLaunchArgs(fitGirlTool, saved),
            )
        }
        return when {
            executables.isEmpty() -> inspection(InstallState.FAILED, folder, executables, null, "No Windows executable was found")
            gameChoice != null -> inspection(InstallState.READY, folder, executables, gameChoice, "Ready", saved?.workingDirectory.orEmpty(), saved?.launchArgs.orEmpty())
            games.isEmpty() && fitGirlTool != null -> inspection(
                InstallState.AWAITING_SESSION,
                folder,
                executables,
                fitGirlTool,
                FitGirlExtractor.MESSAGE,
                saved?.workingDirectory.orEmpty(),
                fitGirlLaunchArgs(fitGirlTool, saved),
            )
            games.isEmpty() && freeArcPack != null -> inspection(
                InstallState.AWAITING_SESSION,
                folder,
                executables,
                freeArcTool ?: installer,
                FreeArcExtractor.MESSAGE,
            )
            games.isEmpty() && installer != null -> inspection(InstallState.AWAITING_SESSION, folder, executables, installer, "Run the Windows installer")
            games.size == 1 -> inspection(InstallState.READY, folder, executables, games.single(), "Ready")
            games.size > 1 -> inspection(InstallState.PENDING, folder, executables, null, "Choose the executable")
            else -> inspection(InstallState.PENDING, folder, executables, null, "Choose the executable")
        }
    }

    private fun fitGirlLaunchArgs(tool: String?, saved: SavedLaunch?): String {
        if (tool != null && tool.equals(FitGirlExtractorTool.BAT_NAME, ignoreCase = true)) return ""
        return saved?.launchArgs?.takeIf { it.isNotBlank() }
            ?: FitGirlExtractor.guestArgs(File(".", FitGirlExtractor.STAGING))
    }

    fun choose(
        folder: File,
        executable: String,
        workingDirectory: String = "",
        launchArgs: String = "",
        source: String = "USER",
        confirmed: Boolean = true,
    ): InstallInspection {
        val current = inspect(folder)
        val normalized = executable.replace('\\', '/')
        val known = normalized in current.executables ||
            (isInside(folder, normalized) && isExplicitLaunchTarget(normalized))
        if (!known) {
            return current.copy(state = InstallState.FAILED, message = "That executable is not in the folder")
        }
        writeMarker(folder, normalized, workingDirectory, launchArgs, source, confirmed)
        return inspect(folder)
    }

    fun isUserConfirmed(folder: File): Boolean {
        val file = File(folder, MARKER)
        if (!file.isFile) return false
        return file.readLines().any { it.trim() == "confirmed=true" }
    }

    fun install(context: Context, folder: File): InstallInspection {
        val inspection = inspect(folder)
        if (inspection.state != InstallState.READY) return inspection
        val folders = PrefManager.customGameManualFolders.toMutableSet()
        folders.add(folder.absolutePath)
        PrefManager.customGameManualFolders = folders
        CustomGameScanner.invalidateCache()
        return inspection
    }

    fun uninstall(folder: File, deleteFiles: Boolean): InstallInspection {
        val folders = PrefManager.customGameManualFolders.toMutableSet()
        folders.remove(folder.absolutePath)
        PrefManager.customGameManualFolders = folders
        CustomGameScanner.invalidateCache()
        if (deleteFiles) folder.deleteRecursively()
        return inspection(InstallState.REMOVING, folder, emptyList(), null, if (deleteFiles) "Files deleted" else "Removed from the library")
    }

    /**
     * After the guest closes, or when the container executable changes, decide whether
     * the folder is actually playable. A container path that points at a program in the
     * folder becomes the library executable. One detected game executable does too.
     */
    fun settleAfterGuest(
        context: Context,
        folder: File,
        officialExecutable: String? = null,
    ): InstallInspection {
        if (!folder.isDirectory) {
            return inspection(InstallState.FAILED, folder, emptyList(), null, "The download folder is missing")
        }
        if (ExtractCompletion.readOverride(folder) == ExtractCompletion.AWAITING) {
            return ExtractCompletion.apply(folder, null)
                ?: inspection(InstallState.AWAITING_SESSION, folder, emptyList(), null, "Run the Windows installer")
        }
        val finalized = when {
            FitGirlExtractor.isFitGirl(folder) ||
                File(folder, FitGirlExtractorTool.EXE_NAME).isFile ||
                FitGirlExtractor.hasStaging(folder) ->
                FitGirlExtractor.finalizeIfNeeded(folder)
            FreeArcExtractor.isSession(folder) || FreeArcRepackDetector.matches(folder) ->
                FreeArcExtractor.finalizeIfNeeded(folder)
            else -> inspect(folder)
        }
        val completed = ExtractCompletion.apply(folder, officialExecutable)
        val containerExe = peekContainerExecutable(context, folder).orEmpty().replace('\\', '/')
        val explicit = containerExe.takeIf { isExplicitLaunchTarget(it) && isInside(folder, it) }
        val settled = if (explicit != null && !explicit.equals(finalized.executable, ignoreCase = true)) {
            val chosen = choose(folder, explicit, confirmed = true, source = "USER")
            if (chosen.state == InstallState.READY) chosen else completed ?: finalized
        } else {
            completed ?: finalized
        }
        val executable = settled.executable
        if (settled.state == InstallState.READY && !executable.isNullOrBlank()) {
            runCatching { pointContainerExecutable(context, folder, executable) }
        }
        return settled
    }

    fun peekContainerExecutable(context: Context, folder: File): String? {
        val id = app.gamenative.utils.GameMetadataManager.getAppId(folder) ?: return null
        val appId = "${app.gamenative.data.GameSource.CUSTOM_GAME.name}_$id"
        if (!ContainerUtils.hasContainer(context, appId)) return null
        return ContainerUtils.getContainer(context, appId).executablePath
    }

    private fun pointContainerExecutable(context: Context, folder: File, executable: String) {
        val id = app.gamenative.utils.GameMetadataManager.getAppId(folder) ?: return
        val appId = "${app.gamenative.data.GameSource.CUSTOM_GAME.name}_$id"
        if (!ContainerUtils.hasContainer(context, appId)) return
        val container = ContainerUtils.getContainer(context, appId)
        val desired = executable.replace('/', '\\')
        if (!container.executablePath.replace('\\', '/').equals(executable.replace('\\', '/'), ignoreCase = true)) {
            container.executablePath = desired
            container.saveData()
        }
        if (!FitGirlExtractorTool.isToolName(executable) && !FreeArcExtractorTool.isLauncherName(executable)) {
            FitGirlExtractor.restoreGameRuntime(container)
            FreeArcExtractor.restoreGameRuntime(container)
        }
    }

    fun applyLaunchPreferences(context: Context, container: Container) {
        val folderPath = ContainerUtils.getADrivePath(container.drives) ?: return
        val folder = File(folderPath)
        val current = container.executablePath.replace('\\', '/')
        val preferred = preferredExecutable(folder, container.executablePath)
        if (preferred != null && isInside(folder, preferred)) {
            val keeping = preferred.equals(current, ignoreCase = true)
            if (!keeping) {
                container.executablePath = preferred.replace('/', '\\')
            }
            if (!keeping || container.execArgs.isEmpty()) {
                container.execArgs = launchArgsFor(folder, preferred)
            }
            container.saveData()
        }
        if (FitGirlExtractorTool.isToolName(preferred)) {
            FitGirlExtractor.applyInstallRuntime(context, container)
        } else if (FreeArcExtractorTool.isLauncherName(preferred)) {
            FreeArcExtractor.applyInstallRuntime(context, container)
        } else {
            FitGirlExtractor.restoreGameRuntime(container)
            FreeArcExtractor.restoreGameRuntime(container)
        }
        runCatching { RuntimeProfile.applyIfNeeded(container, folder) }
            .onFailure { Log.w("Cerberus", "Runtime profile was not applied", it) }
    }

    private fun launchArgsFor(folder: File, preferred: String): String {
        val saved = readMarker(folder)
        val savedMatches = saved?.executable?.replace('\\', '/')?.equals(preferred, ignoreCase = true) == true
        if (savedMatches && !saved?.launchArgs.isNullOrBlank()) {
            return saved!!.launchArgs
        }
        if (FitGirlExtractorTool.isToolName(preferred.substringAfterLast('/'))) {
            return if (preferred.equals(FitGirlExtractorTool.BAT_NAME, ignoreCase = true)) {
                ""
            } else {
                FitGirlExtractor.guestArgs(File(folder, FitGirlExtractor.STAGING))
            }
        }
        if (FreeArcExtractorTool.isLauncherName(preferred)) return ""
        return DEFAULT_GAME_EXEC_ARGS
    }

    private fun writeMarker(
        folder: File,
        executable: String,
        workingDirectory: String,
        launchArgs: String,
        source: String,
        confirmed: Boolean,
    ) {
        File(folder, MARKER).writeText(
            "executable=$executable\nworkdir=$workingDirectory\nargs=$launchArgs\nsource=$source\nconfirmed=$confirmed\n",
        )
    }

    private fun readMarker(folder: File): SavedLaunch? {
        val file = File(folder, MARKER)
        if (!file.isFile) return null
        val values = file.readLines().mapNotNull { line ->
            val cut = line.indexOf('=')
            if (cut <= 0) null else line.substring(0, cut) to line.substring(cut + 1)
        }.toMap()
        val executable = values["executable"]?.trim().orEmpty()
        if (executable.isEmpty()) return null
        return SavedLaunch(executable, values["workdir"].orEmpty(), values["args"].orEmpty())
    }

    private fun inspection(
        state: InstallState,
        folder: File,
        executables: List<String>,
        executable: String?,
        message: String,
        workingDirectory: String = "",
        launchArgs: String = "",
    ) = InstallInspection(state, folder.absolutePath, executable, executables, message, workingDirectory, launchArgs)

    private data class SavedLaunch(val executable: String, val workingDirectory: String, val launchArgs: String)
}
