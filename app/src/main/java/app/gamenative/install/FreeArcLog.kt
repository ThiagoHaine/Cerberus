package app.gamenative.install

/**
 * Reads the guest log. File counts are checked when both the list and the extract
 * lines are present. A missing CRC is reported and does not count as cryptographic
 * verification.
 */
object FreeArcLog {
    data class Result(
        val finished: Boolean,
        val exitCode: Int?,
        val cancelled: Boolean,
        val innoFailed: Boolean,
        val extractFailed: Boolean,
        val countMismatch: List<String>,
        val crcUnverified: Boolean,
    )

    fun parse(text: String, volumes: List<String>): Result {
        val exit = Regex("(?m)^exit=(\\d+)\\s*$").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val cancelled = text.contains("error=cancelled")
        val innoFailed = text.contains("error=inno")
        val extractFailed = text.contains("error=extract")
        val crcUnverified = text.contains("not CRC-checked")
        val mismatches = volumes.mapNotNull { volume ->
            val listed = count(text, Regex("(?i)" + Regex.escape(volume) + "[^\\n]*?(\\d+) files \\+"))
            val extracted = count(text, Regex("(?i)" + Regex.escape(volume) + " #\\d+:\\s+(\\d+) files"))
            if (listed != null && extracted != null && listed != extracted) volume else null
        }
        return Result(
            finished = exit != null,
            exitCode = exit,
            cancelled = cancelled,
            innoFailed = innoFailed,
            extractFailed = extractFailed || mismatches.isNotEmpty(),
            countMismatch = mismatches,
            crcUnverified = crcUnverified,
        )
    }

    private fun count(text: String, pattern: Regex): Int? =
        pattern.find(text)?.groupValues?.get(1)?.toIntOrNull()
}
