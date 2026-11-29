package app.gamenative.install

import java.io.File

enum class InstallPhase {
    DOWNLOAD_COMPLETED,
    VERIFYING,
    EXTRACTING,
    FETCHING_APPINFO,
    RESOLVING_GAME_DIRECTORY,
    NORMALIZING_INSTALLATION,
    APPLYING_PATCHES,
    RESOLVING_EXECUTABLE,
    PREPARING_RUNTIME,
    CLEANING_UP,
    READY,
    FAILED,
}

/** A instalação pode estar pronta mesmo que o jogo ainda não tenha sido testado. */
enum class CompatibilityState {
    UNTESTED,
    LAUNCH_VERIFIED,
    LAUNCH_FAILED,
}

data class InstallRecord(
    val phase: InstallPhase,
    val compatibility: CompatibilityState,
    val message: String,
    val root: String,
)

object InstallJournal {
    private const val FILE = ".cerberus-install.txt"

    fun write(folder: File, phase: InstallPhase, compatibility: CompatibilityState, message: String, root: String) {
        if (!folder.mkdirs() && !folder.isDirectory) return
        File(folder, FILE).writeText(
            "state=${installState(phase).name}\nphase=${phase.name}\ncompatibility=${compatibility.name}\nmessage=$message\nroot=$root\n",
        )
    }

    fun read(folder: File): InstallRecord? {
        val file = File(folder, FILE)
        if (!file.isFile) return null
        val values = file.readLines().mapNotNull { line ->
            val cut = line.indexOf('=')
            if (cut <= 0) null else line.substring(0, cut) to line.substring(cut + 1)
        }.toMap()
        val phase = values["phase"]?.let { runCatching { InstallPhase.valueOf(it) }.getOrNull() } ?: return null
        val compatibility = values["compatibility"]?.let { runCatching { CompatibilityState.valueOf(it) }.getOrNull() }
            ?: CompatibilityState.UNTESTED
        return InstallRecord(phase, compatibility, values["message"].orEmpty(), values["root"].orEmpty())
    }

    fun recordLaunch(folder: File, success: Boolean) {
        val current = read(folder)
        val phase = current?.phase ?: InstallPhase.READY
        write(
            folder,
            phase,
            if (success) CompatibilityState.LAUNCH_VERIFIED else CompatibilityState.LAUNCH_FAILED,
            current?.message ?: if (success) "Launch handed to the runtime" else "Launch failed",
            current?.root ?: "",
        )
    }

    private fun installState(phase: InstallPhase): InstallState = when (phase) {
        InstallPhase.READY -> InstallState.READY
        InstallPhase.FAILED -> InstallState.FAILED
        else -> InstallState.INSTALLING
    }
}
