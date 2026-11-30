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
        // splitCommand keeps the quote characters inside the argv token. Wine then
        // treats them as part of the path, and an Inno installer fails to reopen
        // its own file. Quote only when the path itself contains whitespace.
        val guestPath = if (windows.any { it.isWhitespace() }) "\"$windows\"" else windows
        return if (executablePath.endsWith(".msi", ignoreCase = true)) {
            "msiexec /i $guestPath"
        } else {
            guestPath
        }
    }
}
