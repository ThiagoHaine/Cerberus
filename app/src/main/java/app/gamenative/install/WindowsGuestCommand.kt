package app.gamenative.install

/**
 * Argument passed to winhandler for a file on the A: drive.
 * An MSI is not a PE executable. Wine starts it through msiexec.
 */
object WindowsGuestCommand {
    fun argument(executablePath: String): String {
        val normalized = executablePath.replace('/', '\\')
        val windows = if (Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(executablePath)) {
            normalized
        } else {
            "A:\\$normalized"
        }
        // splitCommand keeps quote characters inside the argv token, so Wine looks
        // for a file whose name includes the quotes. A space is escaped with a
        // backslash, which splitCommand turns back into a single argument.
        val guestPath = windows.replace(" ", "\\ ")
        return if (executablePath.endsWith(".msi", ignoreCase = true)) {
            "msiexec /i $guestPath"
        } else {
            guestPath
        }
    }

    /**
     * Program for `wine explorer /desktop`. Spaces are escaped so splitCommand
     * keeps one argument and does not leave quote characters in the filename.
     */
    fun desktopProgram(executableRelative: String): String {
        val relative = executableRelative.replace('/', '\\').trim('\\')
        return "A:\\$relative".replace(" ", "\\ ")
    }
}
