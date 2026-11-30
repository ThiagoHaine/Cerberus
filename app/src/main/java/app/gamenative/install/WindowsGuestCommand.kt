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
        val quoted = "\"$windows\""
        return if (executablePath.endsWith(".msi", ignoreCase = true)) {
            "msiexec /i $quoted"
        } else {
            quoted
        }
    }
}
