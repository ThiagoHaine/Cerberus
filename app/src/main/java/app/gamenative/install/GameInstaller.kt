package app.gamenative.install

import android.content.Context
import app.gamenative.PrefManager
import app.gamenative.utils.CustomGameScanner
import java.io.File

enum class InstallState { PENDING, INSTALLING, READY, FAILED, REMOVING }

data class InstallInspection(
    val state: InstallState,
    val folder: String,
    val executable: String?,
    val message: String,
)

/**
 * Turns a finished download folder into a custom game the existing runtime can launch.
 * Wine, Proton and the container stay in the GameNative path.
 */
object GameInstaller {
    fun inspect(folder: File): InstallInspection {
        if (!folder.isDirectory) {
            return InstallInspection(InstallState.FAILED, folder.absolutePath, null, "The download folder is missing")
        }
        val executable = CustomGameScanner.findUniqueExeRelativeToFolder(folder)
        return if (executable.isNullOrBlank()) {
            InstallInspection(InstallState.FAILED, folder.absolutePath, null, "The folder needs exactly one Windows executable")
        } else {
            InstallInspection(InstallState.READY, folder.absolutePath, executable, "Ready")
        }
    }

    fun install(context: Context, folder: File): InstallInspection {
        val inspection = inspect(folder)
        if (inspection.state != InstallState.READY) return inspection
        val normalized = folder.absolutePath
        val folders = PrefManager.customGameManualFolders.toMutableSet()
        folders.add(normalized)
        PrefManager.customGameManualFolders = folders
        CustomGameScanner.invalidateCache()
        return inspection
    }

    fun uninstall(context: Context, folder: File): InstallInspection {
        val folders = PrefManager.customGameManualFolders.toMutableSet()
        folders.remove(folder.absolutePath)
        PrefManager.customGameManualFolders = folders
        CustomGameScanner.invalidateCache()
        return InstallInspection(InstallState.REMOVING, folder.absolutePath, null, "Removed from the library")
    }
}
