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

    fun inspect(folder: File): InstallInspection {
        if (!folder.isDirectory) {
            return inspection(InstallState.FAILED, folder, emptyList(), null, "The download folder is missing")
        }
        val executables = scanExecutables(folder)
        val saved = readMarker(folder)
        val chosen = saved?.executable?.takeIf { it in executables }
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
        if (normalized !in current.executables) {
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

    fun applyLaunchPreferences(context: Context, container: Container) {
        val folderPath = ContainerUtils.getADrivePath(container.drives) ?: return
        val folder = File(folderPath)
        val saved = readMarker(folder)
        val savedGame = saved?.executable?.takeIf { PayloadLocator.isGameExecutable(it) }
        val savedInstaller = saved?.executable?.takeIf {
            PayloadLocator.isInstaller(it) && isUserConfirmed(folder)
        }
        val savedFitGirl = saved?.executable?.takeIf { FitGirlExtractorTool.isToolName(it) }
        val savedFreeArc = saved?.executable?.takeIf { FreeArcExtractorTool.isLauncherName(it) }
        val preferred = savedGame
            ?: savedInstaller
            ?: savedFitGirl
            ?: savedFreeArc
            ?: inspect(folder).executable?.takeIf {
                PayloadLocator.isGameExecutable(it) ||
                    FitGirlExtractorTool.isToolName(it) ||
                    FreeArcExtractorTool.isLauncherName(it)
            }
        if (preferred != null && File(folder, preferred.replace('/', File.separatorChar)).isFile) {
            container.executablePath = preferred.replace('/', '\\')
            container.execArgs = when {
                savedGame != null || savedFitGirl != null || savedInstaller != null -> saved?.launchArgs.orEmpty()
                FitGirlExtractorTool.isToolName(preferred) ->
                    if (preferred.equals(FitGirlExtractorTool.BAT_NAME, ignoreCase = true)) {
                        ""
                    } else {
                        FitGirlExtractor.guestArgs(File(folder, FitGirlExtractor.STAGING))
                    }
                FreeArcExtractorTool.isLauncherName(preferred) -> ""
                else -> ""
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
